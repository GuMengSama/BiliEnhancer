package io.github.bilienhancer.net

import io.github.bilienhancer.core.Region
import io.github.bilienhancer.core.RegionCall
import io.github.bilienhancer.core.RegionReply
import io.github.bilienhancer.core.RegionServers
import io.github.bilienhancer.core.regionCredential
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLException

/**
 * [RegionServers] over [HttpURLConnection]. Nothing here logs, since the URL may carry the credential. The first region has
 * [headStartMs] to answer before the others are asked, and a request [patienceMs] before it is sent once more. [enabled] is
 * whether the feature is on now.
 */
class RegionHttp(
    private val enabled: () -> Boolean,
    private val sign: (Map<String, String>) -> String,
    private val accessKey: () -> String?,
    private val headStartMs: Long = HEAD_START_MS,
    private val patienceMs: Long = PATIENCE_MS,
) : RegionServers {
    init {
        StrictTls.capture()
    }

    private val workers = Executors.newCachedThreadPool { task -> Thread(task, "BiliEnhancer-region").apply { isDaemon = true } }

    override fun ask(
        calls: List<RegionCall>,
        timeoutMs: Long,
        first: Region?,
        all: Boolean,
        usable: (Region, RegionReply) -> Boolean,
    ): Map<Region, RegionReply> {
        val start = System.nanoTime()
        val deadline = start + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        val answers = LinkedBlockingQueue<Pair<Region, RegionReply>>()
        val finished = AtomicBoolean()
        fun send(batch: List<RegionCall>) =
            batch.forEach { call -> workers.execute { answers.add(call.region to get(call, timeoutMs, deadline, finished) { usable(call.region, it) }) } }
        var (ahead, held) = calls.partition { it.region == first }
        if (ahead.isEmpty()) {
            ahead = held
            held = emptyList()
        }
        send(ahead)
        val replies = LinkedHashMap<Region, RegionReply>()
        try {
            while (replies.size < calls.size) {
                val until = if (held.isEmpty()) deadline else minOf(deadline, start + TimeUnit.MILLISECONDS.toNanos(headStartMs))
                val answer = answers.poll(until - System.nanoTime(), TimeUnit.NANOSECONDS)
                if (answer == null && until == deadline) break
                if (answer != null) {
                    replies[answer.first] = answer.second
                    if (!all && usable(answer.first, answer.second)) return replies
                }
                send(held)
                held = emptyList()
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            finished.set(true)
        }
        for (call in calls) replies.putIfAbsent(call.region, RegionReply.Refused(TIMED_OUT))
        return replies
    }

    /**
     * The answer to [call]. Without one for [patienceMs] it is sent once more, unless [finished]. If it was, an answer that is
     * not [usable] waits for the other. Of two such, one with a body says more than a refusal.
     */
    private fun get(call: RegionCall, timeoutMs: Long, deadline: Long, finished: AtomicBoolean, usable: (RegionReply) -> Boolean): RegionReply {
        val answers = LinkedBlockingQueue<RegionReply>()
        val until = deadline - TimeUnit.MILLISECONDS.toNanos(HANDOVER_MS)
        fun send() = workers.execute { answers.add(fetch(call, timeoutMs, deadline)) }
        fun next(): RegionReply? = answers.poll(until - System.nanoTime(), TimeUnit.NANOSECONDS)
        send()
        answers.poll(patienceMs, TimeUnit.MILLISECONDS)?.let { return it }
        val repeated = !finished.get()
        if (repeated) send()
        val answer = next() ?: return RegionReply.Refused(TIMED_OUT)
        if (!repeated || usable(answer)) return answer
        val both = listOfNotNull(answer, next())
        return both.firstOrNull(usable) ?: both.firstOrNull { it is RegionReply.Ok } ?: answer
    }

    /**
     * Whether [call] may go out as the settings are now, and the account's key with it when [keyed]. The person may change
     * them at any time after the call is made: while Bilibili answers, a server is waited for, or the query is signed.
     */
    private fun allowed(call: RegionCall, keyed: Boolean): Boolean =
        enabled() && call.region.server.value == call.server && (!keyed || regionCredential.value)

    /** Every request to a parse server is sent here. */
    private fun fetch(call: RegionCall, timeoutMs: Long, deadline: Long): RegionReply {
        var keyed = false
        val query = try {
            val all = HashMap(call.params)
            all["area"] = call.region.id
            val key = if (allowed(call, keyed = true)) accessKey() else null
            if (!key.isNullOrEmpty() && allowed(call, keyed = true)) {
                all["access_key"] = key.take(KEY_LENGTH)
                keyed = true
            }
            sign(all)
        } catch (_: Throwable) {
            return RegionReply.Refused("签名失败")
        }
        var connection: HttpURLConnection? = null
        var completed = false
        return try {
            val open = URL("${call.server}${call.path}?$query").openConnection() as HttpURLConnection
            connection = open
            StrictTls.protect(open)
            // A redirect can carry the query, and the credential in it, to a host the person never entered.
            open.instanceFollowRedirects = false
            open.connectTimeout = minOf(CONNECT_TIMEOUT_MS, timeoutMs).toInt()
            open.readTimeout = timeoutMs.toInt()
            open.setRequestProperty("User-Agent", USER_AGENT)
            // Some servers else take the key for one of the app that `mobi_app` names.
            open.setRequestProperty("platform-from-biliroaming", "android")
            if (!allowed(call, keyed)) return RegionReply.Refused(WITHDRAWN)
            open.connect()
            // Connecting may take seconds, and only what follows sends the query.
            if (!allowed(call, keyed)) return RegionReply.Refused(WITHDRAWN)
            val status = open.responseCode
            val body = (if (status < 400) open.inputStream else open.errorStream)?.use { read(it, deadline) }.orEmpty()
            completed = true
            RegionReply.of(status, body)
        } catch (_: SocketTimeoutException) {
            RegionReply.Refused(TIMED_OUT)
        } catch (_: UnknownHostException) {
            RegionReply.Refused("无法解析域名")
        } catch (_: SSLException) {
            RegionReply.Refused("TLS 握手失败")
        } catch (_: IOException) {
            RegionReply.Refused("网络错误")
        } catch (_: Throwable) {
            RegionReply.Refused("请求异常")
        } finally {
            if (!completed) connection?.disconnect()
        }
    }

    private fun read(input: InputStream, deadline: Long): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (out.size() + n > MAX_BYTES) throw IOException("reply over $MAX_BYTES bytes")
            if (System.nanoTime() > deadline) throw SocketTimeoutException()
            out.write(buffer, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private companion object {
        /** Newer accounts have a longer key. Bilibili accepts this much alone, and parse servers use no more. */
        const val KEY_LENGTH = 32
        const val HEAD_START_MS = 1_500L

        /** A server tried on 2026-12-23 answered most requests for a season within 2.4 s, and some after 20 s, at random. */
        const val PATIENCE_MS = 2_500L

        /** A refusal held back until the end reaches [ask] before that gives up and says the server did not answer. */
        const val HANDOVER_MS = 100L
        const val CONNECT_TIMEOUT_MS = 5_000L
        const val MAX_BYTES = 2 * 1024 * 1024
        const val TIMED_OUT = "请求超时"
        const val WITHDRAWN = "设置已更改"
        const val USER_AGENT = "BiliEnhancer"
    }
}
