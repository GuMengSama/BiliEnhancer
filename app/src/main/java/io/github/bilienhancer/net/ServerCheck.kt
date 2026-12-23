package io.github.bilienhancer.net

import io.github.bilienhancer.core.Region
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException
import kotlin.concurrent.thread

/** Finds out which parse servers answer at all, with a bare GET of each one's root. */
object ServerCheck {
    private const val LIMIT_MS = 5_000L

    /** One line per entry of [servers], for the person. Blocks for [limitMs] at most. */
    fun run(servers: Map<Region, String>, limitMs: Long = LIMIT_MS): String {
        if (servers.isEmpty()) return "未设置解析服务器"
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(limitMs)
        val probes = servers.values.distinct().associateWith { server ->
            FutureTask { probe(server, limitMs.toInt()) }.also { thread(isDaemon = true, name = "BiliEnhancer-check") { it.run() } }
        }
        val results = probes.mapValues { (_, probe) -> result(probe, deadline) }
        return servers.entries.joinToString("\n") { (region, server) -> "${region.label}：${results[server]}" }
    }

    private fun probe(server: String, limitMs: Int): String {
        val connection = URL("$server/").openConnection() as HttpURLConnection
        try {
            StrictTls.protect(connection)
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = limitMs
            connection.readTimeout = limitMs
            connection.setRequestProperty("User-Agent", "BiliEnhancer")
            val start = System.nanoTime()
            val status = connection.responseCode
            val took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
            return "可访问，$took 毫秒" + if (status >= 500) "（服务器出错，HTTP $status）" else ""
        } finally {
            connection.disconnect()
        }
    }

    /** The socket timeouts cover one step each, and none covers DNS, so [deadline] is what holds the limit. */
    private fun result(probe: FutureTask<String>, deadline: Long): String =
        try {
            probe.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
        } catch (_: TimeoutException) {
            "无法访问，请求超时"
        } catch (e: ExecutionException) {
            "无法访问，" + when (e.cause) {
                is SocketTimeoutException -> "请求超时"
                is UnknownHostException -> "无法解析域名"
                is SSLException -> "TLS 握手失败"
                is IOException -> "连接失败"
                else -> "请求异常"
            }
        }
}
