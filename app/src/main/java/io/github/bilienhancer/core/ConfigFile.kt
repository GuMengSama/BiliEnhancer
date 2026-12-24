package io.github.bilienhancer.core

import org.json.JSONException
import org.json.JSONObject

/**
 * What an exported file says about each setting this version knows: the [Write] to store, or null for one that was unset
 * when exported and goes back to its default. [skipped] counts the entries this version does not know or refuses.
 */
class ConfigImport internal constructor(
    private val features: List<Feature>,
    val entries: Map<String, Write?>,
    val skipped: Int,
) {
    private val defaults = defaults(features)

    /** How many settings end up with another value than [stored], the current preferences, gives them. */
    fun changes(stored: Map<String, *>): Int = entries.keys.count { before(it, stored) != after(it, stored) }

    /**
     * The parse servers that importing over [stored] would make the account key go to and that do not get it now. The file
     * may come from someone else, and that key can operate the account. Servers count even while the file leaves
     * [regionUnlock] off, because turning it on later asks nothing.
     */
    fun newCredentialServers(stored: Map<String, *>): List<String> {
        if (after(regionCredential.key, stored) != true) return emptyList()
        val servers = Region.entries.map { it.server.key }
        val unlockTurnsOn = before(Features.REGION_UNLOCK, stored) != true && after(Features.REGION_UNLOCK, stored) == true
        val current = if (before(regionCredential.key, stored) == true && !unlockTurnsOn) servers.map { before(it, stored) } else emptyList()
        return servers.map { after(it, stored) as String }.filter { it.isNotEmpty() && it !in current }.distinct()
    }

    private fun before(key: String, stored: Map<String, *>): Any? = Write.parse(features, key, stored[key])?.raw ?: defaults[key]

    private fun after(key: String, stored: Map<String, *>): Any? =
        if (key in entries) entries[key]?.raw ?: defaults[key] else before(key, stored)
}

sealed interface ConfigRead {
    data class Read(val import: ConfigImport) : ConfigRead

    data class Refused(val reason: String) : ConfigRead
}

/**
 * The file settings are exported to: JSON holding every switch and setting, null when unset. An [AccountSetting] is left
 * out both ways, because its private ID works like a password and exported files get shared.
 */
object ConfigFile {
    /** Longer files are refused unread. An export is a few kilobytes. */
    const val MAX_BYTES = 256 * 1024

    private const val FORMAT = "bilienhancer-config"
    private const val VERSION = 1

    /** [stored] is the preferences as they are, other keys included. */
    fun encode(features: List<Feature>, stored: Map<String, *>): String {
        val settings = JSONObject()
        for (key in defaults(features).keys) {
            settings.put(key, Write.parse(features, key, stored[key])?.raw ?: JSONObject.NULL)
        }
        return JSONObject().put("format", FORMAT).put("version", VERSION).put("settings", settings).toString(2)
    }

    fun decode(features: List<Feature>, text: String): ConfigRead {
        val root = try {
            JSONObject(text)
        } catch (_: JSONException) {
            return ConfigRead.Refused("不是 BiliEnhancer 配置文件")
        } catch (_: StackOverflowError) { // Android's parser has no nesting limit.
            return ConfigRead.Refused("不是 BiliEnhancer 配置文件")
        }
        val settings = root.optJSONObject("settings")
        if (root.optString("format") != FORMAT || settings == null) return ConfigRead.Refused("不是 BiliEnhancer 配置文件")
        if (root.opt("version") != VERSION) return ConfigRead.Refused("配置文件版本不受支持，请更新 BiliEnhancer")
        val known = defaults(features).keys
        val entries = LinkedHashMap<String, Write?>()
        var skipped = 0
        for (key in settings.keys()) {
            val write = Write.parse(features, key, settings.get(key))
            if (key in known && (write != null || settings.isNull(key))) entries[key] = write else skipped++
        }
        return ConfigRead.Read(ConfigImport(features, entries, skipped))
    }
}

/** Every key a file carries, with the value it has while unset. */
private fun defaults(features: List<Feature>): Map<String, Any> = buildMap {
    for (feature in features) {
        if (!feature.alwaysOn) put(feature.key, feature.defaultOn)
        feature.allSettings.forEach { putDefault(it) }
    }
    Appearance.all.forEach { putDefault(it) }
}

private fun MutableMap<String, Any>.putDefault(setting: Setting) {
    when (setting) {
        is IntSetting -> put(setting.key, setting.default)
        is BoolSetting -> put(setting.key, setting.default)
        is ModesSetting -> put(setting.key, setting.encode(setting.defaults))
        is LinesSetting, is TextSetting, is MultiChoiceSetting, is VisualSetting -> put(setting.key, "")
        is AccountSetting -> Unit
    }
}

private val Write.raw: Any
    get() = when (this) {
        is Write.Flag -> on
        is Write.Number -> value
        is Write.Text -> text
    }
