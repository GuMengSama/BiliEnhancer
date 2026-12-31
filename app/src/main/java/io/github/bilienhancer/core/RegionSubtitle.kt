package io.github.bilienhancer.core

import org.json.JSONObject

private object SubtitleView {
    /** `SubtitleViewReq`. */
    const val OID = 2
    const val PREFERRED_LANGUAGE = 9

    /** `SubtitleViewReply`. */
    const val SUBTITLE = 1

    /** `VideoSubtitle`. */
    const val SUBTITLES = 3

    /** `SubtitleItem`. */
    const val LAN_DOC = 4
    const val SUBTITLE_URL = 5

    /** `SubtitleItem.role`. The player turns on the first item with [ROLE_MAIN]. */
    const val ROLE = 11
    const val ROLE_MAIN = 1L
}

private val SUBTITLE_FIELDS = listOf(
    JsonField(1, "id", JsonKind.Varint),
    JsonField(2, "id"),
    JsonField(3, "key"),
)

/** The `SubtitleView` edit that adds a parse server's subtitles to an episode it plays, when the reply has none. */
internal object RegionSubtitle {
    private const val PATH = "/intl/gateway/v2/app/subtitle"
    private const val TIMEOUT_MS = 4_000L
    private const val MACHINE = "（机翻）"

    fun prepare(request: ByteArray): Exchange? {
        val client = RegionUnlock.servers ?: return null
        val asked = ProtoMessage.parse(request)
        val unlocked = RegionUnlock.unlocked(asked.varint(SubtitleView.OID) ?: return null) ?: return null
        val server = RegionUnlock.configured()[unlocked.region] ?: return null
        val call = RegionCall(
            unlocked.region,
            server,
            PATH,
            mapOf("ep_id" to unlocked.episodeId.toString(), "s_locale" to "zh_SG") + RegionUnlock.clientParams(unlocked.region),
        )
        val preferred = asked.string(SubtitleView.PREFERRED_LANGUAGE)
        fun fetch(): ByteArray? = subtitles(client.ask(listOf(call), TIMEOUT_MS) { _, reply -> subtitles(reply, preferred) != null }[unlocked.region], preferred)
        return Exchange(request, edit = { if (hasSubtitles(it)) it else fetch() ?: it }, recover = { _, _ -> fetch() })
    }

    private fun hasSubtitles(reply: ByteArray): Boolean =
        ProtoMessage.parse(reply).message(SubtitleView.SUBTITLE)?.has(SubtitleView.SUBTITLES) == true

    /** A `SubtitleViewReply` with the subtitles of [reply], or null when it has none. */
    private fun subtitles(reply: RegionReply?, preferred: String?): ByteArray? {
        val data = (reply as? RegionReply.Ok)?.body?.optJSONObject("data") ?: return null
        val found = data.optJSONArray("subtitles").objects().filter { it.text("key") != null && it.text("url") != null }
        val shown = listOf(preferred, data.text("suggest_key")).firstNotNullOfOrNull { key -> found.find { it.text("key") == key } }
            ?: found.firstOrNull() ?: return null
        val list = ProtoMessage.build { list ->
            list.addMessage(SubtitleView.SUBTITLES, item(shown) { it.setVarint(SubtitleView.ROLE, SubtitleView.ROLE_MAIN) })
            for (other in found - shown) list.addMessage(SubtitleView.SUBTITLES, item(other))
        }
        return ProtoMessage.build { it.addMessage(SubtitleView.SUBTITLE, list) }
    }

    private fun JSONObject.text(key: String): String? = (opt(key) as? String)?.ifEmpty { null }

    /**
     * The app signs each URL whose first `sign` has no value. That adds the account's key, whoever the URL belongs to, and
     * encodes the `=` in the token of an Akamai URL, which Akamai then refuses. So ours comes first, and no fragment before it.
     */
    private fun asSigned(url: String): String {
        val parts = url.substringBefore('#').split('?', limit = 2)
        return (listOf("${parts[0]}?sign=0") + parts.drop(1)).joinToString("&")
    }

    private fun item(json: JSONObject, role: (ProtoMessage) -> Unit = {}): ByteArray = ProtoMessage.build {
        it.writeJson(json, SUBTITLE_FIELDS)
        it.setString(SubtitleView.SUBTITLE_URL, asSigned(json.getString("url")))
        it.setString(SubtitleView.LAN_DOC, (json.text("title") ?: json.text("key")) + if (json.optBoolean("is_machine")) MACHINE else "")
        role(it)
    }
}
