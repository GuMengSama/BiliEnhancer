package io.github.bilienhancer.core

/**
 * Takes what identifies a person out of text before it goes into a log or a report, which gets shared in public. Only
 * for messages: a versionCode or a time in a field of its own would not survive [LONG_NUMBER].
 */
object Redact {
    private const val MAX_LENGTH = 300
    private const val GONE = "***"

    /** Shorter ones are blanked only as whole words, or they would blank unrelated text. */
    private const val MIN_SECRET = 4

    private val QUERY = Regex("(?<=[A-Za-z0-9/])\\?[^\\s\"'<>]+")
    /** The value of these has spaces and signs of its own, so all that follows on the line goes. */
    private val HEADER = Regex("(?i)\\b((?:proxy-)?authorization|(?:set-)?cookie)(\"?\\s*[=:]\\s*\"?)[^\\r\\n\"]+")
    private val SCHEME = Regex("(?i)\\b(bearer|basic|digest)\\s+[\\w.~+/=-]{6,}")
    private val JWT = Regex("\\beyJ[\\w-]+\\.[\\w-]+(?:\\.[\\w-]*)?")
    private val KEYED = Regex(
        "(?i)\\b(access_key|access_token|refresh_token|appkey|api[_-]?key|x-api-key|sessdata|bili_jct|csrf|buvid\\w*|dedeuserid\\w*|mid|uid|sign|secret|token|password|passwd)(\"?\\s*[=:]\\s*\"?)[^&\\s\"',;}]+",
    )
    private val VIDEO = Regex("\\b(?:BV[0-9A-Za-z]{10}|av\\d+)\\b")
    private val APP_DIR = Regex("/data/app/\\S+/")
    private val PRIVATE_DIR = Regex("/(data/(?:user|user_de|data|media)|storage|sdcard)/[^\\s\"'<>]+")
    private val ADDRESS = Regex("(?i)\\b([a-z][a-z0-9+.-]*://)([^\\s/\"'<>?#]+)([^\\s\"'<>?#]*)")
    private val HOST = Regex("(?i)(\\bhost\\s+\"?)([\\w-]+(?:\\.[\\w-]+)+)")
    private val IP = Regex("(?<![\\d.])\\d{1,3}(?:\\.\\d{1,3}){3}(?::\\d+)?(?![\\d.])")
    private val EMAIL = Regex("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+")

    /** Everyone's requests go to these, so naming one says nothing about the person. */
    private val PUBLIC_HOSTS = listOf("bilibili.com", "bilivideo.com", "hdslb.com", "biliapi.net", "github.com") +
        SponsorBlock.SERVERS.map { it.substringAfter("://") }

    /** org.json quotes the whole value it could not read. */
    private val JSON_VALUE = Regex("Value .+? (?=(?:at \\S+ )?of type )", RegexOption.DOT_MATCHES_ALL)
    private val CREDENTIAL_WORDS = listOf("authorization", "bearer", "basic", "digest", "cookie", "token", "secret", "passw", "sessdata", "eyJ", "key:", "csrf", "bili_jct", "buvid", "dedeuserid")

    /** A class, a method with its types, or a key: what the module names things by. */
    private val NAME = Regex("[\\w.:$<>-]+(?:\\([\\w.$,\\[\\] ]*\\))?")
    private val LONG_NUMBER = Regex("\\d{9,}")

    /** The part of a path that names one video, person or file rather than an interface. */
    private val PATH_ID = Regex("(?<=/)(?=[^/]*\\d{4})[^/]+|(?<=/)[\\w-]{24,}[^/]*")

    /** Any address, with or without a scheme, once [text] went over it. A class name has none of these endings. */
    private val WHOLE_ADDRESS = Regex("(?i)\\b(?:[a-z][a-z0-9+.-]*://)?([\\w-]+(?:\\.[\\w-]+)*\\.(?:com|net|org|tv|cn|top|xyz|io))(?::\\d+)?/[^\\s\"'<>]*|\\b[a-z][a-z0-9+.-]*://[^\\s\"'<>]*")

    /** What the function [text] leaves of [text], cut to the length of a message. */
    fun message(text: String, secrets: Collection<String> = emptyList()): String = text(text, secrets).take(MAX_LENGTH)

    /** [text] without addresses' queries, credentials, private addresses, video and account ids and paths, nor any of [secrets]. */
    fun text(text: String, secrets: Collection<String> = emptyList()): String {
        var out = text
        for (secret in secrets.filter { it.isNotBlank() }.sortedByDescending { it.length }) out = without(out, secret)
        out = JSON_VALUE.replace(out, "Value $GONE ")
        out = SponsorApi.redactCredentials(out)
        out = HEADER.replace(out) { it.groupValues[1] + it.groupValues[2] + GONE }
        out = SCHEME.replace(out) { it.groupValues[1] + " " + GONE }
        out = JWT.replace(out, GONE)
        out = QUERY.replace(out, "?$GONE")
        out = KEYED.replace(out) { it.groupValues[1] + it.groupValues[2] + GONE }
        out = ADDRESS.replace(out) { if (isPublic(it.groupValues[2])) it.groupValues[1] + it.groupValues[2] + PATH_ID.replace(it.groupValues[3], GONE) else it.groupValues[1] + GONE }
        out = HOST.replace(out) { if (isPublic(it.groupValues[2])) it.value else it.groupValues[1] + GONE }
        out = EMAIL.replace(out, GONE)
        out = VIDEO.replace(out, GONE)
        out = APP_DIR.replace(out, "/data/app/$GONE/")
        out = PRIVATE_DIR.replace(out) { "/${it.groupValues[1]}/$GONE" }
        out = IP.replace(out, GONE)
        out = LONG_NUMBER.replace(out, GONE)
        return out
    }

    /** What a [message] may say outside this device: of an address no more than which public server it is. */
    fun shared(text: String): String = WHOLE_ADDRESS.replace(message(text)) { match -> match.groupValues[1].takeIf { it.isNotEmpty() && isPublic(it) }?.let { "$it/$GONE" } ?: GONE }

    /** The id of a hook point, a feature or a process, whole as others refer to it by that. Anything else is a [shared] text. */
    fun name(id: String): String = if (NAME.matches(id)) text(id) else shared(id)

    /**
     * False when [text] has none of the characters that everything [text] takes out has, which spares the many install lines
     * of a cold start the patterns.
     */
    fun mayIdentify(text: String): Boolean {
        if ("BV" in text || CREDENTIAL_WORDS.any { text.contains(it, ignoreCase = true) }) return true
        var digits = 0
        for (c in text) {
            if (c in '0'..'9') {
                if (++digits >= 4) return true
            } else {
                digits = 0
                if (c == '/' || c == '=' || c == '?' || c == '"' || c == '@' || c == '{') return true
            }
        }
        return false
    }

    private fun without(text: String, secret: String): String = when {
        secret.length >= MIN_SECRET || secret.any { it.code > 127 } -> text.replace(secret, GONE, ignoreCase = true)
        else -> Regex("(?<![\\p{L}\\p{N}_])${Regex.escape(secret)}(?![\\p{L}\\p{N}_])", RegexOption.IGNORE_CASE).replace(text, GONE)
    }

    private fun isPublic(authority: String): Boolean {
        val host = authority.substringBefore(':').lowercase()
        return '@' !in authority && PUBLIC_HOSTS.any { host == it || host.endsWith(".$it") }
    }
}

/** What the person typed into this setting that an error message could repeat. */
internal fun Setting.secrets(): List<String> = when (this) {
    is TextSetting -> if (shareable(value)) emptyList() else listOf(value, value.substringAfter("://").substringBefore('/').substringBefore(':'))
    is LinesSetting -> value
    is AccountSetting -> listOf(value)
    is VisualSetting, is IntSetting, is BoolSetting, is MultiChoiceSetting, is ModesSetting -> emptyList()
}

/** Whether [text] says nothing about the person: a number, a range or one of the presets. An address may be their own server. */
private fun TextSetting.shareable(text: String): Boolean =
    text.isEmpty() || input != TextSetting.Input.ADDRESS || presets.any { it.key == text }

/** What a shared report says of this setting under [flags]: its value, or for anything typed in only that it is set. */
fun Setting.shared(flags: FlagSource): String = when (this) {
    is IntSetting -> accept(flags.getInt(key, default)).toString()
    is BoolSetting -> flags.getBoolean(key, default).toString()
    is MultiChoiceSetting -> encode(parse(flags.getString(key, null)))
    is ModesSetting -> encode(parse(flags.getString(key, null)))
    is TextSetting -> accept(flags.getString(key, null).orEmpty()).orEmpty().let { if (shareable(it)) it else SET }
    is LinesSetting -> LinesSetting.parse(flags.getString(key, null)).size.let { if (it == 0) "" else "$it lines" }
    is VisualSetting, is AccountSetting -> if (flags.getString(key, null).isNullOrBlank()) "" else SET
}

private const val SET = "set"

private val DEFAULTS = FlagSource { _, default -> default }

/**
 * Whether the person uses this feature, which is [on]. One that is always on counts once a setting of it is changed: it does
 * nothing the person asked for before that.
 */
fun Feature.inUse(on: Boolean, flags: FlagSource): Boolean =
    if (alwaysOn) allSettings.any { it.shared(flags) != it.shared(DEFAULTS) } else on
