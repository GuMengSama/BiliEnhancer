package io.github.bilienhancer.core

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Locale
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

/** What one contributor says about a segment that somebody sent in. */
sealed interface Vote {
    data object Up : Vote
    data object Down : Vote
    data object Undo : Vote

    /** The segment is right, but belongs to the category [key]. */
    data class Move(val key: String) : Vote
}

/** What became of something we sent to the servers. The details never hold the private ID. */
sealed interface Sent {
    data object Accepted : Sent

    /** A server answered no, with the HTTP status [code]. */
    data class Refused(val code: Int, val detail: String) : Sent

    /** No server answered, so it may not have arrived. */
    data class Unanswered(val detail: String) : Sent

    /** For the log, which gets no details: they can name the video. */
    val outcome: String get() = when (this) {
        Accepted -> "accepted"
        is Refused -> "refused with $code"
        is Unanswered -> "unanswered"
    }

    /** What went wrong, for the person. Null when nothing did. */
    val problem: String? get() = when (this) {
        Accepted -> null
        is Refused -> "服务器没有收下（$code）" + detail.explained()
        is Unanswered -> "服务器没有回应" + detail.explained()
    }

    private fun String.explained() = if (isBlank()) "" else "：$this"
}

/** What the database tells everyone about a contributor. */
class Contributor(
    val name: String, val segments: Int, val views: Long, val savedMinutes: Double,
    val isVip: Boolean, val warnings: Int, val warning: String, val isBanned: Boolean,
) {
    /** A few lines of text about them. */
    fun describe(): String = listOfNotNull(
        name.ifBlank { "还没有用户名" },
        "提交过 $segments 个片段，别人跳过它们 $views 次，一共省下 ${"%.1f".format(Locale.ROOT, savedMinutes)} 分钟",
        "VIP 用户".takeIf { isVip },
        "收到 $warnings 次警告：$warning".takeIf { warnings > 0 },
        "这个账号被封禁了".takeIf { isBanned },
    ).joinToString("\n")

    companion object {
        internal val FIELDS = listOf("userName", "segmentCount", "viewCount", "minutesSaved", "vip", "warnings", "warningReason", "banned")

        /** The database gives the public ID as the name of someone who has not chosen one. */
        internal fun parse(json: JSONObject, publicId: String) = Contributor(
            name = json.optString("userName").takeIf { it != publicId }.orEmpty(),
            segments = json.optInt("segmentCount"),
            views = json.optLong("viewCount"),
            savedMinutes = json.optDouble("minutesSaved", 0.0),
            isVip = json.optBoolean("vip"),
            warnings = json.optInt("warnings"),
            warning = json.optString("warningReason"),
            isBanned = json.optBoolean("banned"),
        )
    }
}

/**
 * Pure-JVM SponsorBlock API client shared across host and module-app processes.
 *
 * - Reads (`contributor`): follow [ServerRotation] with exponential backoff, preferring the last write primary so
 *   username updates appear immediately.
 * - Writes (`reportViewed`, `submit`, `vote`, `rename`): only ever go to [trustedWriteServers]. A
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

    /** Counts one more skip of the segment [uuid]. Returns whether a server took it. */
    fun reportViewed(uuid: String): Boolean =
        uuid.isNotBlank() && post("viewedVideoSponsorTime?" + query("UUID" to uuid)) == Sent.Accepted

    /** Sends in [segments] of page [cid] of [bvid], which lasts [lengthSec], 0 when unknown. */
    fun submit(bvid: String, cid: Long, lengthSec: Double, segments: List<NewSegment>, privateId: String): Sent {
        val marks = segments.map { new ->
            JSONObject(mapOf("segment" to JSONArray(listOf(new.startSec, new.endSec)), "category" to new.category, "actionType" to new.actionType))
        }
        val submission = JSONObject()
            .put("videoID", bvid).put("cid", "$cid").put("videoDuration", lengthSec)
            .put("userID", privateId).put("userAgent", userAgent)
            .put("segments", JSONArray(marks))
        return post("skipSegments", submission.toString(), privateId)
    }

    fun vote(uuid: String, vote: Vote, privateId: String): Sent {
        val choice = when (vote) {
            Vote.Up -> "type" to "1"
            Vote.Down -> "type" to "0"
            Vote.Undo -> "type" to "20"
            is Vote.Move -> "category" to vote.key
        }
        return post("voteOnSponsorTime?" + query("UUID" to uuid, "userID" to privateId, choice), privateId = privateId)
    }

    /** Gives the contributor the public [name]. */
    fun rename(name: String, privateId: String): Sent =
        post("setUsername?" + query("userID" to privateId, "username" to name), privateId = privateId)

    /** Looks up a contributor by public ID. Asks the server that last took a write first, so a new name shows at once. */
    fun contributor(publicId: String): Result<Contributor> {
        val path = "userInfo?" + query("publicUserID" to publicId, "values" to JSONArray(Contributor.FIELDS).toString())
        var lastError: Throwable = IOException("没有一台服务器回应")
        for (address in userInfoOrder(clock())) {
            try {
                val reply = transport.execute("GET", "$address/api/$path", null, userAgent, DEFAULT_TIMEOUT_MS)
                if (reply.code >= 500) throw IOException("HTTP ${reply.code}")
                // Not JSON although it says 200, as from the login page of a public Wi-Fi: that is no answer either.
                val found = if (reply.isSuccessful) Result.success(Contributor.parse(JSONObject(reply.body), publicId)) else Result.failure(IOException(detail(reply)))
                rotation.worked(address, prefer = false)
                return found
            } catch (e: Exception) {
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

    private fun post(path: String, body: String? = null, privateId: String = ""): Sent {
        fun safe(text: String) = redact(text, privateId).take(MAX_DETAIL)
        val reply = runCatching { write(path, body).getOrThrow() }
            .getOrElse { return Sent.Unanswered(safe(it.message ?: it.javaClass.simpleName)) }
        return if (reply.isSuccessful) Sent.Accepted else Sent.Refused(reply.code, safe(reply.body.trim()))
    }

    private fun write(path: String, body: String?): Result<HttpReply> {
        val now = clock()
        val ordered = writeCandidates(now)
        var lastError: Throwable = IOException("没有一台能写入")
        for (address in ordered) {
            if (address !in trustedWriteServers) continue
            val probe = resolveRole(address, now)
            if (probe == ProbeResult.SKIP_CONNECT_FAILED) continue
            if (probe == ProbeResult.MIRROR || probe == ProbeResult.READ_ONLY) continue
            if (probe == ProbeResult.UNKNOWN && address != primaryHint) continue
            try {
                val reply = transport.execute("POST", "$address/api/$path", body, userAgent, DEFAULT_TIMEOUT_MS)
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
        val role = if (reply.isSuccessful) roleIn(reply.body) else NodeRole.UNKNOWN
        val ttl = when (role) {
            NodeRole.PRIMARY, NodeRole.MIRROR -> MIRROR_TTL_MS
            NodeRole.READ_ONLY, NodeRole.UNKNOWN -> TRANSIENT_TTL_MS
        }
        ProbeFetch.Ready(role, ttl)
    } catch (e: IOException) {
        rotation.failed(address, clock())
        ProbeFetch.Failed(isProbePreSend(e))
    } catch (_: Exception) {
        ProbeFetch.Failed(preSend = false)
    }

    private fun roleIn(body: String): NodeRole {
        val json = runCatching { JSONObject(body) }.getOrNull()
        return when (json?.optString("role")) {
            "primary" -> if (json.optBoolean("readOnly")) NodeRole.READ_ONLY else NodeRole.PRIMARY
            "mirror" -> NodeRole.MIRROR
            else -> NodeRole.UNKNOWN
        }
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

    private fun detail(reply: HttpReply): String = redactCredentials(reply.body.trim()).take(MAX_DETAIL).ifEmpty { "HTTP ${reply.code}" }

    private fun query(vararg parts: Pair<String, String>): String =
        parts.joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }

    companion object {
        const val MIRROR_TTL_MS = 6 * 60 * 60_000L
        const val TRANSIENT_TTL_MS = 5 * 60_000L
        const val PROBE_TIMEOUT_MS = 4_000
        const val DEFAULT_TIMEOUT_MS = 10_000
        const val READ_ONLY_MIRROR = "read_only_mirror"
        const val DEFAULT_USER_AGENT = "BiliEnhancer"
        private const val MAX_DETAIL = 300

        private val USER_ID_QUERY = Regex("(?<![A-Za-z])userID=[^&\\s\"'<>]+")
        private val USER_ID_JSON = Regex("(?<![A-Za-z])\"userID\"\\s*:\\s*\"[^\"]*\"")
        private val PRIVATE_USER_ID = Regex("(?<![A-Za-z])privateUserId[=:][^&\\s\"'<>]+")
        private val PRIVATE_USER_ID_JSON = Regex("(?<![A-Za-z])\"privateUserId\"\\s*:\\s*\"[^\"]*\"")

        /** [text] without credentials, and without [privateId] wherever it turns up. */
        fun redact(text: String, privateId: String): String =
            redactCredentials(text).let { if (privateId.isEmpty()) it else it.replace(privateId, "***") }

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
