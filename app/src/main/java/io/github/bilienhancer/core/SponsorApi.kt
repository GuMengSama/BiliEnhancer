package io.github.bilienhancer.core

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException
import org.json.JSONArray

/** Minimal HTTP response returned by [SponsorTransport]. */
data class HttpReply(val code: Int, val body: String) {
    val isSuccessful: Boolean get() = code in 200..299
}

/** Pure-JVM transport abstraction implemented outside `core/` so `core/` stays free of network I/O. */
fun interface SponsorTransport {
    @Throws(IOException::class)
    fun execute(method: String, url: String, jsonBody: String?, userAgent: String, timeoutMs: Int): HttpReply
}

/**
 * Pure-JVM SponsorBlock API client shared across host and module-app processes.
 *
 * - Reads (`fetchAllSegments`, `getUserInfo`): follow [ServerRotation] with exponential backoff; `getUserInfo` prefers
 *   the last write primary so username updates appear immediately.
 * - Writes (`reportViewed`, `submitSegments`, `vote`, `setUsername`): probe `/api/capabilities` with a short timeout,
 *   cache confirmed mirrors for 6h and transient read-only/unknown states for 5m, and fail over ONLY on pre-send
 *   connect/DNS/TLS errors or `405 read_only_mirror` (never retrying 5xx or read timeouts to avoid duplicate writes).
 */
class SponsorApi(
    private val servers: List<String> = SponsorBlock.SERVERS,
    private val primaryHint: String = SponsorBlock.PRIMARY_HINT,
    private val transport: SponsorTransport,
    private val clock: () -> Long = System::currentTimeMillis,
    private val userAgent: String = DEFAULT_USER_AGENT,
) {
    private enum class NodeRole { PRIMARY, READ_ONLY, MIRROR, UNKNOWN }
    private class CachedRole(val role: NodeRole, val expiresAt: Long)

    private val rotation = ServerRotation(servers)
    private val capabilities = ConcurrentHashMap<String, CachedRole>()
    @Volatile private var lastWritePrimary: String? = null

    /** Fetches all raw segments of [bvid] (optionally filtered by [cid]) across healthy servers. */
    fun fetchAllSegments(bvid: String, cid: String = ""): Result<List<RawSegment>> {
        val target = bvid.trim()
        if (target.isEmpty()) return Result.failure(IOException("缺少视频 BV 号"))
        var lastError: Throwable? = null
        var sawEmpty = false
        for (address in rotation.order(clock())) {
            val url = SponsorBlock.url(address, target)
            try {
                val reply = transport.execute("GET", url, null, userAgent, DEFAULT_TIMEOUT_MS)
                when {
                    reply.code == 404 || (reply.isSuccessful && reply.body.isBlank()) -> {
                        rotation.worked(address, prefer = false)
                        sawEmpty = true
                    }
                    reply.code >= 500 -> {
                        rotation.failed(address, clock())
                        lastError = IOException("HTTP ${reply.code}")
                    }
                    !reply.isSuccessful -> {
                        rotation.worked(address, prefer = false)
                        lastError = IOException(reply.body.trim().ifBlank { "HTTP ${reply.code}" })
                    }
                    else -> {
                        val parsed = SponsorBlock.parseAll(reply.body, target, cid)
                        rotation.worked(address, prefer = parsed.isNotEmpty())
                        return Result.success(parsed)
                    }
                }
            } catch (e: IOException) {
                rotation.failed(address, clock())
                lastError = e
            } catch (e: Exception) {
                rotation.failed(address, clock())
                lastError = e
            }
        }
        return if (sawEmpty) Result.success(emptyList())
        else Result.failure(lastError ?: IOException("无法连接空降助手服务器"))
    }

    /** Reports one skipped view (`POST /api/viewedVideoSponsorTime?UUID=...`) to a primary node. */
    fun reportViewed(uuid: String): Boolean {
        if (uuid.isBlank()) return false
        return write { address ->
            transport.execute("POST", "$address/api/viewedVideoSponsorTime?UUID=${encode(uuid)}", null, userAgent, DEFAULT_TIMEOUT_MS)
        }.map { it.isSuccessful }.getOrDefault(false)
    }

    /** Submits one or more segments (`POST /api/skipSegments`). */
    fun submitSegments(
        bvid: String,
        cid: String,
        userId: String,
        videoDurationSec: Double,
        segments: List<NewSegment>,
    ): WriteResult {
        val payload = SponsorContributor.buildSubmitPayload(bvid, cid, userId, userAgent, videoDurationSec, segments)
        return write { address ->
            transport.execute("POST", "$address/api/skipSegments", payload, userAgent, DEFAULT_TIMEOUT_MS)
        }.fold(
            onSuccess = { reply ->
                if (reply.isSuccessful) {
                    val uuid = runCatching { JSONArray(reply.body).optJSONObject(0)?.optString("UUID") }.getOrNull()
                    WriteResult(true, reply.code, uuid?.takeIf { it.isNotBlank() }, "提交成功")
                } else {
                    WriteResult(false, reply.code, null, reply.body.trim().take(300).ifBlank { "HTTP ${reply.code}" })
                }
            },
            onFailure = { WriteResult(false, null, null, it.message ?: it.javaClass.simpleName) },
        )
    }

    /** Votes or changes category on a segment (`POST /api/voteOnSponsorTime`). */
    fun vote(uuid: String, userId: String, type: VoteType? = null, category: String? = null): WriteResult {
        require((type == null) != (category == null)) { "vote needs either type or category" }
        val query = buildString {
            append("UUID=").append(encode(uuid))
            append("&userID=").append(encode(userId))
            if (type != null) append("&type=").append(type.code)
            if (category != null) append("&category=").append(encode(category))
        }
        return write { address ->
            transport.execute("POST", "$address/api/voteOnSponsorTime?$query", null, userAgent, DEFAULT_TIMEOUT_MS)
        }.toWriteResult(successMessage = "投票成功", duplicateMessage = "已经投过票了")
    }

    /** Updates contributor username (`POST /api/setUsername`). */
    fun setUsername(userId: String, username: String): WriteResult {
        val query = "userID=${encode(userId)}&username=${encode(username)}"
        return write { address ->
            transport.execute("POST", "$address/api/setUsername?$query", null, userAgent, DEFAULT_TIMEOUT_MS)
        }.toWriteResult(successMessage = "用户名已更新")
    }

    /** Queries contributor stats by public user ID (`GET /api/userInfo`), preferring recent write primary first. */
    fun getUserInfo(publicUserId: String): Result<SponsorUserInfo> {
        val values = JSONArray(
            listOf("userName", "segmentCount", "viewCount", "minutesSaved", "vip", "warnings", "warningReason", "banned"),
        ).toString()
        val query = "publicUserID=${encode(publicUserId)}&values=${encode(values)}"
        val order = userInfoOrder(clock())
        var lastError: Throwable = IOException("无法连接空降助手服务器")
        for (address in order) {
            try {
                val reply = transport.execute("GET", "$address/api/userInfo?$query", null, userAgent, DEFAULT_TIMEOUT_MS)
                if (reply.code >= 500) {
                    rotation.failed(address, clock())
                    lastError = IOException("HTTP ${reply.code}")
                    continue
                }
                if (!reply.isSuccessful) {
                    rotation.worked(address, prefer = false)
                    return Result.failure(IOException(reply.body.trim().ifBlank { "HTTP ${reply.code}" }))
                }
                val parsed = SponsorContributor.parseUserInfo(reply.body)
                rotation.worked(address, prefer = false)
                return Result.success(parsed)
            } catch (e: IOException) {
                rotation.failed(address, clock())
                lastError = e
            } catch (e: Exception) {
                // Malformed JSON / captive portal HTML on 200: try the next healthy node.
                rotation.failed(address, clock())
                lastError = e
            }
        }
        return Result.failure(lastError)
    }

    private fun userInfoOrder(now: Long): List<String> {
        val base = rotation.order(now)
        val preferred = lastWritePrimary ?: primaryHint
        return if (preferred in base) listOf(preferred) + base.filterNot { it == preferred } else base
    }

    private fun write(call: (address: String) -> HttpReply): Result<HttpReply> {
        val now = clock()
        val ordered = writeCandidates(now)
        var lastError: Throwable = IOException("没有可写入的空降助手主站")
        for (address in ordered) {
            val probe = resolveRole(address, now)
            if (probe == ProbeResult.SKIP_CONNECT_FAILED) continue
            if (probe == ProbeResult.MIRROR || probe == ProbeResult.READ_ONLY) continue
            if (probe == ProbeResult.UNKNOWN && address != primaryHint) continue
            try {
                val reply = call(address)
                if (reply.code == 405 && reply.body.contains(READ_ONLY_MIRROR)) {
                    val ttl = if (address == primaryHint) TRANSIENT_TTL_MS else MIRROR_TTL_MS
                    capabilities[address] = CachedRole(
                        if (address == primaryHint) NodeRole.READ_ONLY else NodeRole.MIRROR,
                        clock() + ttl,
                    )
                    continue
                }
                if (reply.code in 200..299) {
                    rotation.worked(address, prefer = false)
                    lastWritePrimary = address
                }
                // Return 2xx, 4xx, and 5xx directly without failing over to another primary, avoiding duplicate writes.
                return Result.success(reply)
            } catch (e: IOException) {
                rotation.failed(address, clock())
                if (isPreSendFailure(e)) {
                    lastError = e
                    continue
                }
                // Post-send I/O failure (e.g. read timeout): the server may have already applied the write.
                return Result.failure(e)
            }
        }
        return Result.failure(lastError)
    }

    private enum class ProbeResult { PRIMARY, READ_ONLY, MIRROR, UNKNOWN, SKIP_CONNECT_FAILED }

    private fun writeCandidates(now: Long): List<String> {
        val order = rotation.order(now)
        val primaries = ArrayList<String>()
        val unknowns = ArrayList<String>()
        for (address in order) {
            val cached = capabilities[address]?.takeIf { now < it.expiresAt }?.role
            when (cached) {
                NodeRole.PRIMARY -> primaries += address
                NodeRole.MIRROR, NodeRole.READ_ONLY -> Unit
                NodeRole.UNKNOWN, null -> unknowns += address
            }
        }
        primaries.sortByDescending { it == primaryHint }
        unknowns.sortByDescending { it == primaryHint }
        return primaries + unknowns
    }

    private fun resolveRole(address: String, now: Long): ProbeResult {
        capabilities[address]?.takeIf { now < it.expiresAt }?.let { cached ->
            return when (cached.role) {
                NodeRole.PRIMARY -> ProbeResult.PRIMARY
                NodeRole.READ_ONLY -> ProbeResult.READ_ONLY
                NodeRole.MIRROR -> ProbeResult.MIRROR
                NodeRole.UNKNOWN -> ProbeResult.UNKNOWN
            }
        }
        return try {
            val reply = transport.execute("GET", "$address/api/capabilities", null, userAgent, PROBE_TIMEOUT_MS)
            if (!reply.isSuccessful) {
                capabilities[address] = CachedRole(NodeRole.UNKNOWN, now + TRANSIENT_TTL_MS)
                return ProbeResult.UNKNOWN
            }
            when (SponsorContributor.parseCapabilityRole(reply.body)) {
                SponsorContributor.CapabilityRole.PRIMARY -> {
                    capabilities[address] = CachedRole(NodeRole.PRIMARY, now + MIRROR_TTL_MS)
                    ProbeResult.PRIMARY
                }
                SponsorContributor.CapabilityRole.READ_ONLY_PRIMARY -> {
                    capabilities[address] = CachedRole(NodeRole.READ_ONLY, now + TRANSIENT_TTL_MS)
                    ProbeResult.READ_ONLY
                }
                SponsorContributor.CapabilityRole.MIRROR -> {
                    capabilities[address] = CachedRole(NodeRole.MIRROR, now + MIRROR_TTL_MS)
                    ProbeResult.MIRROR
                }
                SponsorContributor.CapabilityRole.UNKNOWN -> {
                    capabilities[address] = CachedRole(NodeRole.UNKNOWN, now + TRANSIENT_TTL_MS)
                    ProbeResult.UNKNOWN
                }
            }
        } catch (e: IOException) {
            rotation.failed(address, clock())
            capabilities[address] = CachedRole(NodeRole.UNKNOWN, now + TRANSIENT_TTL_MS)
            if (isPreSendFailure(e)) ProbeResult.SKIP_CONNECT_FAILED else ProbeResult.UNKNOWN
        } catch (_: Exception) {
            capabilities[address] = CachedRole(NodeRole.UNKNOWN, now + TRANSIENT_TTL_MS)
            ProbeResult.UNKNOWN
        }
    }

    private fun isPreSendFailure(e: IOException): Boolean =
        e is ConnectException || e is UnknownHostException || e is NoRouteToHostException || e is SSLException

    private fun Result<HttpReply>.toWriteResult(
        successMessage: String,
        duplicateMessage: String? = null,
    ): WriteResult = fold(
        onSuccess = { reply ->
            when {
                reply.isSuccessful -> WriteResult(true, reply.code, null, successMessage)
                reply.code == 405 && duplicateMessage != null -> WriteResult(false, 405, null, duplicateMessage)
                else -> WriteResult(false, reply.code, null, reply.body.trim().take(300).ifBlank { "HTTP ${reply.code}" })
            }
        },
        onFailure = { WriteResult(false, null, null, it.message ?: it.javaClass.simpleName) },
    )

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    companion object {
        const val MIRROR_TTL_MS = 6 * 60 * 60_000L
        const val TRANSIENT_TTL_MS = 5 * 60_000L
        const val PROBE_TIMEOUT_MS = 4_000
        const val DEFAULT_TIMEOUT_MS = 10_000
        const val READ_ONLY_MIRROR = "read_only_mirror"
        const val DEFAULT_USER_AGENT = "BiliEnhancer"
    }
}
