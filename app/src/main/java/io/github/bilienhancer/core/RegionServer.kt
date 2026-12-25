package io.github.bilienhancer.core

import org.json.JSONException
import org.json.JSONObject

/** A region whose catalogue a parse server can reach. [named] finds it in a season title's 僅限 note. */
enum class Region(val id: String, val label: String, val named: Regex) {
    HK("hk", "香港/澳门", Regex("[港澳]")),
    TW("tw", "台湾", Regex("[台臺]")),
    TH("th", "东南亚", Regex("[东東]南[亚亞]")),
    CN("cn", "中国大陆", Regex("大[陆陸]"));

    val server = TextSetting("region_server_$id", "${label}解析服务器", "如 example.com，留空不使用", ::serverAddress)

    /** The host that streams from this region's server are fetched from. */
    val cdn = TextSetting("region_cdn_$id", "${label}番剧 CDN", "如 upos-sz-mirrorali.bilivideo.com，留空不指定", ::cdnHost, CDN_CHOICES)
}

private val ADDRESS = Regex("""(?:(https?)://)?([a-z0-9-]+(?:\.[a-z0-9-]+)*)(?::(\d{1,5}))?/?""", RegexOption.IGNORE_CASE)

/**
 * The `scheme://host[:port]` form of [typed], or null when it is not a bare server address. Plain `http` only reaches
 * this device or a private network, since the query may carry a login credential.
 */
fun serverAddress(typed: String): String? {
    val (scheme, name, port) = ADDRESS.matchEntire(typed.trim())?.destructured ?: return null
    if (port.isNotEmpty() && port.toInt() !in 1..65535) return null
    val host = name.lowercase()
    // A leading zero may read as octal, which would make a private-looking address a public one.
    val numbers = host.split('.').map { part -> part.toIntOrNull()?.takeIf { it.toString() == part } }
    val ipv4 = numbers.all { it != null }
    if (ipv4 && (numbers.size != 4 || numbers.any { it !in 0..255 })) return null
    if (!ipv4 && '.' !in host && host != "localhost") return null
    val protocol = scheme.lowercase().ifEmpty { "https" }
    val private = host == "localhost" || ipv4 && isPrivate(numbers[0]!!, numbers[1]!!)
    if (protocol == "http" && !private) return null
    return "$protocol://$host" + if (port.isEmpty()) "" else ":$port"
}

private fun isPrivate(first: Int, second: Int): Boolean =
    first == 10 || first == 127 || first == 172 && second in 16..31 || first == 192 && second == 168

sealed interface RegionReply {
    /** [body] is `result` when that is an object, else the whole reply. */
    data class Ok(val body: JSONObject) : RegionReply

    /**
     * [reason] is shown to the person. Our own wording never includes the URL or credential. [byServer] when the reply
     * carried an error `code`.
     */
    data class Refused(val reason: String, val byServer: Boolean = false) : RegionReply

    companion object {
        private const val MAX_REASON = 80

        /** A non-zero `code` refuses with the server's `message`, whatever the HTTP [status]. */
        fun of(status: Int, text: String): RegionReply {
            val json = try {
                JSONObject(text)
            } catch (_: JSONException) {
                null
            }
            val code = json?.optInt("code") ?: 0
            if (json != null && code != 0) {
                val message = (json.opt("message") as? String)?.replace('\n', ' ')?.trim()?.take(MAX_REASON)
                return Refused(message?.takeIf { it.isNotEmpty() } ?: "错误码 $code", byServer = true)
            }
            if (status !in 200..299) return Refused("HTTP $status")
            if (json == null) return Refused("响应无效")
            return Ok(json.optJSONObject("result") ?: json)
        }
    }
}

/** The host, and port if any, that [typed] names, in lower case. Null when it is not one. */
fun cdnHost(typed: String): String? = serverAddress(typed)?.removePrefix("https://")?.takeIf { "://" !in it }

/** One signed GET to [server]. The account's key goes along once the person allows it. */
data class RegionCall(
    val region: Region,
    val server: String,
    val path: String,
    val params: Map<String, String>,
)

interface RegionServers {
    /**
     * Blocks until a region's reply is [usable], or with [all] until every region has answered, or [timeoutMs] passed, and
     * never throws. [first], when among [calls], gets a short head start. At the timeout a region without an answer is
     * [RegionReply.Refused]. [usable] may run on any thread, and must not throw.
     */
    fun ask(
        calls: List<RegionCall>,
        timeoutMs: Long,
        first: Region? = null,
        all: Boolean = false,
        usable: (Region, RegionReply) -> Boolean = { _, reply -> reply is RegionReply.Ok },
    ): Map<Region, RegionReply>
}
