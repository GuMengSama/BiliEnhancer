package io.github.bilienhancer.core

import org.json.JSONObject

private const val SHARE_TRACK_HELPER = "com.bilibili.lib.sharewrapper.report.ShareTrackHelper"

/** `SocializeMedia`'s third-party channels: copy, the system share sheet and other apps. Bilibili's own dynamic, IM and live are left out. */
private val THIRD_PARTY = setOf(
    "COPY", "GENERIC", "SINA", "WEIXIN", "WEIXIN_MONMENT", "QQ", "QZONE", "HUAWEI",
    "FACEBOOK", "LINE", "WHATSAPP", "TWITTER", "MESSENGER", "MARK_POINT",
)

/**
 * Query keys that only say who shared, from where and when. The app appends `share_session_id`
 * (`ThirdPartyExtraBuilder.targetUrl`) and `share_medium`, `share_source`, `bbid` (`ShareTrack.appendTrackParams`);
 * `unique_k` is the share id `ClipboardChecker` reads back. The rest come with links the share API returns.
 */
private val TRACKING_KEYS = setOf(
    "share_session_id", "share_medium", "share_source", "share_plat", "share_tag", "share_from",
    "bbid", "unique_k", "vd_source",
)

/** Share timestamps. Dropped only beside a [TRACKING_KEYS] key, since a bare `ts` may mean something else. */
private val SHARE_TIME_KEYS = setOf("ts", "timestamp")

/** A link carrying one of these is signed over its query, so removing any key would break it. */
private val SIGNATURE_KEYS = setOf("sign", "w_rid", "wts", "signature", "auth_key")

/** Bilibili hosts, the b23.tv and bili2233.cn short-link families included. */
private val BILI_DOMAINS = listOf("bilibili.com", "b23.tv", "bili2233.cn", "bili22.cn", "bili23.cn", "bili33.cn")

private val URL_IN_TEXT = Regex("""https?://[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]+""", RegexOption.IGNORE_CASE)

/** ASCII punctuation that ends a sentence around a link, not the link. */
private const val TRAILING_PUNCTUATION = ".,;:!?)]'"

/** The `ThirdPartyExtraBuilder` bundle keys that carry the link: the target URL and the text, which often ends with it. */
private val BUNDLE_TEXT_KEYS = listOf("params_target_url", "params_content")

private fun isBiliHost(authority: String): Boolean {
    val host = authority.substringAfterLast('@').substringBefore(':').lowercase()
    return BILI_DOMAINS.any { host == it || host.endsWith(".$it") }
}

/**
 * [url] without the share-tracking query keys when it is an unsigned Bilibili link. Everything else stays byte for
 * byte: the path, the other keys in order with their encoding, and the fragment, so `p`, `t`, `start_progress`,
 * `comment_root_id` and `#reply…` keep working. A short link keeps its code: what it expands to is decided by the
 * server, and finding out would take a request.
 */
internal fun cleanShareUrl(url: String): String {
    val scheme = url.indexOf("://")
    if (scheme < 0) return url
    val fragmentAt = url.indexOf('#').let { if (it < 0) url.length else it }
    val queryAt = url.indexOf('?').takeIf { it in 0 until fragmentAt } ?: return url
    val authorityEnd = url.indexOfAny(charArrayOf('/', '?', '#'), scheme + 3).let { if (it < 0) url.length else it }
    if (!isBiliHost(url.substring(scheme + 3, authorityEnd))) return url
    val pairs = url.substring(queryAt + 1, fragmentAt).split('&')
    val keys = pairs.map { it.substringBefore('=').lowercase() }
    if (keys.any { it in SIGNATURE_KEYS }) return url
    val tracked = keys.any { it in TRACKING_KEYS }
    if (!tracked) return url
    val kept = pairs.filterIndexed { i, pair -> pair.isNotEmpty() && keys[i] !in TRACKING_KEYS && keys[i] !in SHARE_TIME_KEYS }
    val query = if (kept.isEmpty()) "" else kept.joinToString("&", prefix = "?")
    return url.substring(0, queryAt) + query + url.substring(fragmentAt)
}

/** [text] with every Bilibili link in it passed through [cleanShareUrl]. A link alone is text too. */
internal fun cleanShareText(text: String): String = URL_IN_TEXT.replace(text) { match ->
    val link = match.value.trimEnd { it in TRAILING_PUNCTUATION }
    cleanShareUrl(link) + match.value.substring(link.length)
}

/** Cleans [BUNDLE_TEXT_KEYS] of an `android.os.Bundle` in place. True when one changed. */
internal fun cleanShareBundle(bundle: Any): Boolean {
    val get = bundle.javaClass.getMethod("getString", String::class.java)
    val put = bundle.javaClass.getMethod("putString", String::class.java, String::class.java)
    var changed = false
    for (key in BUNDLE_TEXT_KEYS) {
        val text = get.invoke(bundle, key) as? String ?: continue
        val clean = cleanShareText(text)
        if (clean != text) {
            put.invoke(bundle, key, clean)
            changed = true
        }
    }
    return changed
}

/** Cleans the `link` and `content` of a `/x/share/click` reply in place. */
internal fun cleanShareClickJson(result: JSONObject) {
    var changed = false
    for (key in listOf("link", "content")) {
        val text = result.opt(key) as? String ?: continue
        val clean = cleanShareText(text)
        if (clean != text) {
            result.put(key, clean)
            changed = true
        }
    }
    if (changed) Blocked.add(1)
}

internal object SharePrivacy {
    /** `ShareTrackHelper.appendTrackParams(String, Bundle)`: the legacy share runs it on the bundle just before `action://share/shareto`. */
    val appendUri = MethodRef("com.bilibili.lib.sharewrapper.basic.ThirdPartyExtraBuilder", "appendUri", listOf("java.lang.String", "java.lang.String"))
    val bundleTrack = MethodRef(SHARE_TRACK_HELPER, "appendTrackParams", listOf("java.lang.String", "android.os.Bundle"))

    /** `ShareTrackHelper.appendTrackParams(String, String)`: callers that build their own share text, the KMP copy among them. */
    val linkTrack = MethodRef(SHARE_TRACK_HELPER, "appendTrackParams", listOf("java.lang.String", "java.lang.String"))

    /**
     * The KMP share's copy action: the one method that puts a share's text on the clipboard. The static `a(String)` of `vt30`
     * in 9.23 and `sg30` in 9.24; since 9.25 (`dc40`) a suspend member, `a(String, ContinuationImpl)`. The text comes first in both.
     */
    val kmpCopy = MethodRef("vt30", "a", listOf("java.lang.String"))

    /** The KMP share's `/x/share/click` reply, decoded by kotlinx. */
    const val KMP_CLICK_RESULT = "kntr.common.share.core.model.ShareClickResult"
}

/**
 * Links shared to other apps or copied lose [TRACKING_KEYS]. The legacy share cleans its bundle where the tracker
 * would have appended `share_medium`, `share_source`, `bbid` and `ts`, and skips the tracker; that bundle already
 * carries the server's link and `share_session_id`. The KMP share cleans the server's reply and its copied text.
 * Sharing inside Bilibili, the share report and the system clipboard outside sharing are left alone.
 */
internal val sharePrivacy = Feature(
    key = Features.SHARE_PRIVACY,
    tally = Tally.BLOCKS,
    title = "净化分享链接",
    summary = "保留分 P、时间和评论定位",
    category = Category.PRIVACY,
    topic = Topic.PRIVACY_SHARE,
    rules = listOf(
        // Prevent the builder from decoding an already encoded or signed query while adding the session.
        Rule.Method(SharePrivacy.appendUri, optional = true) { call ->
            val url = call.args[0] as? String ?: return@Method Outcome.Proceed
            if ((call.args[1] as? String)?.startsWith("share_session_id=") == true) Outcome.Return(url)
            else Outcome.Proceed
        },
        Rule.Method(SharePrivacy.bundleTrack) { call ->
            val bundle = call.args[1]
            if (call.args[0] !in THIRD_PARTY || bundle == null) return@Method Outcome.Proceed
            cleanShareBundle(bundle)
            Blocked.add(1)
            Outcome.Return(null)
        },
        Rule.Method(SharePrivacy.linkTrack, optional = true) { call ->
            val link = call.args[1] as? String ?: return@Method Outcome.Proceed
            if (call.args[0] !in THIRD_PARTY || link.isEmpty()) Outcome.Proceed
            else Outcome.Return(cleanShareUrl(link))
        },
        Rule.Method(SharePrivacy.kmpCopy, optional = true) { call ->
            val text = call.args[0] as? String ?: return@Method Outcome.Proceed
            val clean = cleanShareText(text)
            if (clean == text) return@Method Outcome.Proceed
            Blocked.add(1)
            Outcome.Rewrite(listOf(clean) + call.args.drop(1))
        },
        Rule.Kx(SharePrivacy.KMP_CLICK_RESULT, optional = true, edit = ::cleanShareClickJson),
    ),
)
