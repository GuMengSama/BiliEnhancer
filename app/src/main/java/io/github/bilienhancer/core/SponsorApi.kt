package io.github.bilienhancer.core

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import javax.net.ssl.SSLException
import org.json.JSONArray
import org.json.JSONObject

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
 * A connect/DNS/route/handshake failure that happened before any request byte was transmitted.
 * [SponsorApi] may fail a write over onto another trusted server only for this (or the raw connect exceptions a
 * unit-test transport throws). A later [SSLException] is ambiguous and is not retried.
 */
class PreSendIOException(cause: IOException) : IOException(cause.message, cause)

/**
 * Pure-JVM SponsorBlock API client shared across host and module-app processes.
 *
 * - Reads (`fetchAllSegments`, `getUserInfo`): follow [ServerRotation] with exponential backoff; `getUserInfo` prefers
 *   the last write primary so username updates appear immediately.
 * - Writes (`reportViewed`, `submitSegments`, `vote`, `setUsername`): only ever go to [trustedWriteServers]. A
 *   capabilities probe can downgrade a trusted server to read-only; it can never authorize an untrusted mirror.
 *   Fail over ONLY on [PreSendIOException] or a pre-send connect/DNS/route error, or on `405` whose JSON `error` is
 *   `read_only_mirror` (never on 5xx, read timeouts, or a post-send [SSLException]).
 */
class SponsorApi(
    private val servers: List<String> = SponsorBlock.SERVERS,
    private val primaryHint: String = SponsorBlock.PRIMARY_HINT,
    private val transport: SponsorTransport,
    private val clock: () -> Long = System::currentTimeMillis,
    private val userAgent: String = DEFAULT_USER_AGENT,
    private val trustedWriteServers: Set<String> = setOf(primaryHint),
) {
    private enum class NodeRole { PRIMARY, READ_ONLY, MIRROR, UNKNOWN }
    private class CachedRole(val role: NodeRole, val expiresAt: Long, val recordedAt: Long, val seq: Long)
    private class ProbeGate {
        val lock = ReentrantLock()
        val idle = lock.newCondition()
        var running = false
    }
    private sealed class ProbeTicket {
        class Cached(val result: ProbeResult) : ProbeTicket()
        class Leader(val startedAt: Long, val startedSeq: Long) : ProbeTicket()
    }
    private sealed class ProbeFetch {
        class Ready(val role: NodeRole, val ttlMs: Long) : ProbeFetch()
        class Failed(val preSend: Boolean) : ProbeFetch()
    }

    private val rotation = ServerRotation(servers)
    private val capabilities = ConcurrentHashMap<String, CachedRole>()
    private val probeLocks = ConcurrentHashMap<String, ProbeGate>()
    private val mutations = AtomicLong()
    @Volatile private var lastWritePrimary: String? = null

    /** Fetches all raw segments of [bvid] (optionally filtered by [cid]) across healthy servers. */
    fun fetchAllSegments(bvid: String, cid: String = ""): Result<List<RawSegment>> {
        val target = bvid.trim()
        if (target.isEmpty()) return Result.failure(IOException("缺少视频 BV 号"))
        var lastError: Throwable? = null
        for (address in rotation.order(clock()).take(MAX_SEGMENT_READ_ATTEMPTS)) {
            val url = SponsorBlock.url(address, target)
            try {
                val reply = transport.execute("GET", url, null, userAgent, DEFAULT_TIMEOUT_MS)
                when {
                    reply.code == 404 || (reply.isSuccessful && reply.body.isBlank()) -> {
                        rotation.worked(address, prefer = false)
                        return Result.success(emptyList())
                    }
                    reply.code >= 500 -> {
                        rotation.failed(address, clock())
                        lastError = IOException("HTTP ${reply.code}")
                    }
                    !reply.isSuccessful -> {
                        rotation.worked(address, prefer = false)
                        lastError = IOException(redactCredentials(reply.body.trim().ifBlank { "HTTP ${reply.code}" }))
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
        return Result.failure(lastError ?: IOException("无法连接空降助手服务器"))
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
                    WriteResult(false, reply.code, null, clipped(reply.body, reply.code))
                }
            },
            onFailure = { WriteResult(false, null, null, redactCredentials(it.message ?: it.javaClass.simpleName)) },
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
                    return Result.failure(IOException(redactCredentials(reply.body.trim().ifBlank { "HTTP ${reply.code}" })))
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
            if (address !in trustedWriteServers) continue
            val probe = resolveRole(address, now)
            if (probe == ProbeResult.SKIP_CONNECT_FAILED) continue
            if (probe == ProbeResult.MIRROR || probe == ProbeResult.READ_ONLY) continue
            if (probe == ProbeResult.UNKNOWN && address != primaryHint) continue
            try {
                val reply = call(address)
                if (reply.code == 405 && isReadOnlyMirror(reply.body)) {
                    val ttl = if (address == primaryHint) TRANSIENT_TTL_MS else MIRROR_TTL_MS
                    remember(address, if (address == primaryHint) NodeRole.READ_ONLY else NodeRole.MIRROR, ttl)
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
                if (isWriteFailover(e)) {
                    lastError = e
                    continue
                }
                // Post-send I/O failure (read timeout, SSLException after bytes left): the server may have applied it.
                return Result.failure(e)
            }
        }
        return Result.failure(lastError)
    }

    private enum class ProbeResult { PRIMARY, READ_ONLY, MIRROR, UNKNOWN, SKIP_CONNECT_FAILED }

    private fun writeCandidates(now: Long): List<String> {
        val order = rotation.order(now).filter { it in trustedWriteServers }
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
        readCached(address, now)?.let { return it }
        return when (val ticket = acquireProbe(address)) {
            is ProbeTicket.Cached -> ticket.result
            is ProbeTicket.Leader -> {
                val fetch = try {
                    fetchCapabilities(address)
                } catch (t: Throwable) {
                    publishProbe(address, ticket.startedAt, ticket.startedSeq, ProbeFetch.Failed(preSend = false))
                    throw t
                }
                publishProbe(address, ticket.startedAt, ticket.startedSeq, fetch)
            }
        }
    }

    private fun acquireProbe(address: String): ProbeTicket {
        val gate = probeLocks.computeIfAbsent(address) { ProbeGate() }
        gate.lock.lock()
        try {
            while (true) {
                readCached(address, clock())?.let { return ProbeTicket.Cached(it) }
                if (!gate.running) {
                    gate.running = true
                    return ProbeTicket.Leader(clock(), mutations.get())
                }
                try {
                    if (!gate.idle.await(PROBE_TIMEOUT_MS.toLong() * 2, TimeUnit.MILLISECONDS)) {
                        return ProbeTicket.Cached(readCached(address, clock()) ?: ProbeResult.UNKNOWN)
                    }
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return ProbeTicket.Cached(readCached(address, clock()) ?: ProbeResult.UNKNOWN)
                }
            }
        } finally {
            gate.lock.unlock()
        }
    }

    private fun fetchCapabilities(address: String): ProbeFetch = try {
        val reply = transport.execute("GET", "$address/api/capabilities", null, userAgent, PROBE_TIMEOUT_MS)
        if (!reply.isSuccessful) {
            ProbeFetch.Ready(NodeRole.UNKNOWN, TRANSIENT_TTL_MS)
        } else {
            val role = when (SponsorContributor.parseCapabilityRole(reply.body)) {
                SponsorContributor.CapabilityRole.PRIMARY -> NodeRole.PRIMARY
                SponsorContributor.CapabilityRole.READ_ONLY_PRIMARY -> NodeRole.READ_ONLY
                SponsorContributor.CapabilityRole.MIRROR -> NodeRole.MIRROR
                SponsorContributor.CapabilityRole.UNKNOWN -> NodeRole.UNKNOWN
            }
            val ttl = when (role) {
                NodeRole.PRIMARY, NodeRole.MIRROR -> MIRROR_TTL_MS
                NodeRole.READ_ONLY, NodeRole.UNKNOWN -> TRANSIENT_TTL_MS
            }
            ProbeFetch.Ready(role, ttl)
        }
    } catch (e: IOException) {
        rotation.failed(address, clock())
        ProbeFetch.Failed(isProbePreSend(e))
    } catch (_: Exception) {
        ProbeFetch.Failed(preSend = false)
    }

    private fun publishProbe(address: String, startedAt: Long, startedSeq: Long, fetch: ProbeFetch): ProbeResult {
        val gate = probeLocks.getValue(address)
        gate.lock.lock()
        try {
            val now = clock()
            val current = capabilities[address]
            val newer = current != null && now < current.expiresAt &&
                (current.seq > startedSeq || current.recordedAt > startedAt)
            if (!newer) {
                val role = when (fetch) {
                    is ProbeFetch.Ready -> fetch.role
                    is ProbeFetch.Failed -> NodeRole.UNKNOWN
                }
                val ttl = when (fetch) {
                    is ProbeFetch.Ready -> fetch.ttlMs
                    is ProbeFetch.Failed -> TRANSIENT_TTL_MS
                }
                capabilities[address] = CachedRole(role, now + ttl, now, mutations.incrementAndGet())
            }
            gate.running = false
            gate.idle.signalAll()
        } finally {
            gate.lock.unlock()
        }
        val visible = readCached(address, clock())
        if (fetch is ProbeFetch.Failed && fetch.preSend && (visible == null || visible == ProbeResult.UNKNOWN)) {
            return ProbeResult.SKIP_CONNECT_FAILED
        }
        return visible ?: ProbeResult.UNKNOWN
    }

    private fun remember(address: String, role: NodeRole, ttlMs: Long) {
        val gate = probeLocks.computeIfAbsent(address) { ProbeGate() }
        gate.lock.lock()
        try {
            val now = clock()
            capabilities[address] = CachedRole(role, now + ttlMs, now, mutations.incrementAndGet())
        } finally {
            gate.lock.unlock()
        }
    }

    private fun readCached(address: String, now: Long): ProbeResult? {
        val cached = capabilities[address]?.takeIf { now < it.expiresAt } ?: return null
        return when (cached.role) {
            NodeRole.PRIMARY -> ProbeResult.PRIMARY
            NodeRole.READ_ONLY -> ProbeResult.READ_ONLY
            NodeRole.MIRROR -> ProbeResult.MIRROR
            NodeRole.UNKNOWN -> ProbeResult.UNKNOWN
        }
    }

    /** Connect/DNS/route failures, plus [PreSendIOException]. A bare [SSLException] is not pre-send. */
    private fun isWriteFailover(e: IOException): Boolean =
        e is PreSendIOException || e is ConnectException || e is UnknownHostException || e is NoRouteToHostException

    /** Capability probes carry no private id, so a handshake failure can still skip the node. */
    private fun isProbePreSend(e: IOException): Boolean = isWriteFailover(e) || e is SSLException

    private fun isReadOnlyMirror(body: String): Boolean = try {
        JSONObject(body).optString("error") == READ_ONLY_MIRROR
    } catch (_: Exception) {
        false
    }

    private fun Result<HttpReply>.toWriteResult(
        successMessage: String,
        duplicateMessage: String? = null,
    ): WriteResult = fold(
        onSuccess = { reply ->
            when {
                reply.isSuccessful -> WriteResult(true, reply.code, null, successMessage)
                reply.code == 405 && duplicateMessage != null -> WriteResult(false, 405, null, duplicateMessage)
                else -> WriteResult(false, reply.code, null, clipped(reply.body, reply.code))
            }
        },
        onFailure = { WriteResult(false, null, null, redactCredentials(it.message ?: it.javaClass.simpleName)) },
    )

    private fun clipped(body: String, code: Int): String {
        val redacted = redactCredentials(body.trim())
        return redacted.take(300).ifBlank { "HTTP $code" }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    companion object {
        const val MIRROR_TTL_MS = 6 * 60 * 60_000L
        const val TRANSIENT_TTL_MS = 5 * 60_000L
        const val PROBE_TIMEOUT_MS = 4_000
        const val DEFAULT_TIMEOUT_MS = 10_000
        const val READ_ONLY_MIRROR = "read_only_mirror"
        private const val MAX_SEGMENT_READ_ATTEMPTS = 3
        const val DEFAULT_USER_AGENT = "BiliEnhancer"

        private val USER_ID_QUERY = Regex("(?<![A-Za-z])userID=[^&\\s\"'<>]+")
        private val USER_ID_JSON = Regex("(?<![A-Za-z])\"userID\"\\s*:\\s*\"[^\"]*\"")
        private val PRIVATE_USER_ID = Regex("(?<![A-Za-z])privateUserId[=:][^&\\s\"'<>]+")
        private val PRIVATE_USER_ID_JSON = Regex("(?<![A-Za-z])\"privateUserId\"\\s*:\\s*\"[^\"]*\"")

        /** Strips private `userID` / `privateUserId` values from a message before it is logged or shown. */
        fun redactCredentials(text: String): String {
            var out = USER_ID_QUERY.replace(text, "userID=***")
            out = USER_ID_JSON.replace(out, "\"userID\":\"***\"")
            out = PRIVATE_USER_ID.replace(out, "privateUserId=***")
            out = PRIVATE_USER_ID_JSON.replace(out, "\"privateUserId\":\"***\"")
            return out
        }
    }
}
