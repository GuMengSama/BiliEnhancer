package io.github.bilienhancer.core

import org.json.JSONObject

/** [title] heads the top-level group of categories on every settings index page. */
enum class CategoryGroup(val title: String) {
    GENERAL("通用"),
    PAGE("按页面"),
}

/** [title] heads the category's sub-page and index row, [summary] lists its highlights, and [group] places it on the index page. */
enum class Category(val title: String, val summary: String, val group: CategoryGroup) {
    STARTUP("启动与更新", "开屏广告 · 青少年提醒 · 检查更新", CategoryGroup.GENERAL),
    PRIVACY("隐私保护", "剪贴板 · 搜索 · 分享 · 应用列表 · 广告 · 推送 · 权限与行为统计 · 崩溃报告", CategoryGroup.GENERAL),
    APPEARANCE("外观", "悬浮底栏 · 视频卡片", CategoryGroup.GENERAL),
    DEBUG("调试", "网络路由日志", CategoryGroup.GENERAL),
    HOME("首页", "推荐流 · 热门 · 弹窗 · 游戏中心 · 底栏入口", CategoryGroup.PAGE),
    SEARCH("搜索", "搜索结果广告", CategoryGroup.PAGE),
    PLAYER("视频播放", "画质与码率 · 倍速 · 恰饭 · 相关推荐过滤 · 下载与数据 · 后台、小窗、投屏与番剧缓存 · 完整数字", CategoryGroup.PAGE),
    REGION("番剧解锁", "解析服务器 · 账号密钥 · CDN", CategoryGroup.PAGE),
    STORY("竖屏播放", "竖屏视频广告 · 直播与带货过滤", CategoryGroup.PAGE),
    LIVE("直播", "关注卡片 · 双击暂停", CategoryGroup.PAGE),
    COMMENTS("评论区", "评论广告 · 等级过滤 · 用户名与关键词屏蔽 · 动图", CategoryGroup.PAGE),
    DYNAMIC("动态", "动态广告 · 话题与商品卡", CategoryGroup.PAGE),
    MINE("我的", "自定义 · 工具栏 · 会员卡 · 服务菜单", CategoryGroup.PAGE),
}

/** A titled card on the sub-page of [category], in display order. A category short enough for one card has none. */
enum class Topic(val title: String, val category: Category) {
    PRIVACY_AD("广告追踪", Category.PRIVACY),
    PRIVACY_SHARE("剪贴板与分享", Category.PRIVACY),
    PRIVACY_STATISTICS("统计与推送", Category.PRIVACY),
    PRIVACY_LOG("日志与崩溃报告", Category.PRIVACY),
    HOME_ENTRY("弹窗与入口", Category.HOME),
    HOME_FEED("推荐与热门", Category.HOME),
    PLAYER_PROMOTION("推广与弹窗", Category.PLAYER),
    PLAYER_RELATE("相关推荐", Category.PLAYER),
    PLAYER_SEGMENT("片段跳过", Category.PLAYER),
    PLAYER_QUALITY("画质与网络", Category.PLAYER),
    PLAYER_SPEED("倍速", Category.PLAYER),
    PLAYER_BACKGROUND("后台、小窗与投屏", Category.PLAYER),
    PLAYER_DOWNLOAD("下载与缓存", Category.PLAYER),
    PLAYER_NUMBER("信息显示", Category.PLAYER),
    REGION_SERVER("解析服务器", Category.REGION),
    REGION_CDN("CDN", Category.REGION),
}

/** [id] is the stable name used in logs and diagnostics. */
enum class AdapterKind(val id: String) {
    MOSS("moss"),
    REST("rest"),
    KX("kotlinx"),
    METHOD("method"),
}

/**
 * One host method. [className] is the binary name (`Outer$Inner` for nested), [params] the parameter types' names, primitives as `"int"`.
 * With [returns], the return type's name, a method that returns something else is not taken for it. That catches an R8 name which
 * another version of Bilibili gives to another method, so that the fingerprint gets its turn. [holds] does the same for a lambda,
 * whose methods all look alike: its class has a field of that type.
 */
data class MethodRef(
    val className: String,
    val name: String,
    val params: List<String> = emptyList(),
    val returns: String? = null,
    val holds: String? = null,
) {
    val id: String get() = "$className.$name(${params.joinToString(",")})"

    val isConstructor: Boolean get() = name == "<init>"
}

/**
 * One call to a hooked method. [params] are its parameter types, which a [Outcome.Rewrite] has to fit. [loader] is the
 * class loader that found the method, for a rule that builds host objects. [owner] declares the method, for a rule
 * that finds a host class next to it without its R8 name. [receiver] is the object the method runs on, null for a
 * static method. A constructor's [returnType] is `void`.
 */
class Call(
    val args: List<Any?>,
    val returnType: Class<*>,
    val params: List<Class<*>> = emptyList(),
    val loader: ClassLoader = Call::class.java.classLoader!!,
    val owner: Class<*> = Any::class.java,
    val receiver: Any? = null,
)

sealed interface Outcome {
    data object Proceed : Outcome

    /** Answer the call with [value] and skip the host method. A constructor cannot be answered. */
    data class Return(val value: Any?) : Outcome

    /** Run the host method with [args] instead: one per parameter, each of its type. */
    data class Rewrite(val args: List<Any?>) : Outcome

    /** The rule acted beside the call, which runs unchanged. It counts as a hit, and later rules still decide. */
    data object Watched : Outcome

    /** Run the host method unchanged, then [action], unless the method threw. */
    data class After(val action: () -> Unit) : Outcome

    data class Transform(val result: (Any?) -> Any?) : Outcome
}

/** Host versionCodes a rule applies to, from [since] up to but not including [until]. Null leaves that end open. */
data class Versions(val since: Long? = null, val until: Long? = null) {
    init {
        require(since == null || until == null || since < until) { "empty range" }
    }

    operator fun contains(code: Long): Boolean = (since == null || code >= since) && (until == null || code < until)

    companion object {
        val ALL = Versions()
    }
}

/**
 * What [Rule.Moss.prepare] returns. [request] goes to the next rule's prepare, and is sent after the last. [edit], when
 * set, replaces the rule's own edit for this call's reply. [recover] gets the code Bilibili refused the call with and
 * may answer in its place: the reply it returns goes through every rule's edit, and null leaves the refusal alone. Its
 * [Send] asks Bilibili the same call again.
 */
class Exchange(
    val request: ByteArray,
    val edit: ((ByteArray) -> ByteArray)? = null,
    val recover: ((code: Int, send: Send) -> ByteArray?)? = null,
)

/** Sends another request in place of a refused one and blocks for Bilibili's reply, null when that fails too. No rule sees either. */
typealias Send = (request: ByteArray) -> ByteArray?

sealed interface Rule {
    val kind: AdapterKind

    val route: String

    val point: String

    /** The feature keeps its promise without this rule, so a missing point of it does not make the feature Unhooked. */
    val optional: Boolean

    val versions: Versions

    /** Another feature, by key, that must be on too for the rule to run. */
    val needs: String? get() = null

    /**
     * [rpc] is `"bilibili.app.dynamic.v2.Dynamic/DynAll"`. [edit] rewrites the protobuf wire bytes of the reply. A rule
     * whose [prepare] returns null sits out that call.
     */
    data class Moss(
        val rpc: String,
        override val optional: Boolean = false,
        override val versions: Versions = Versions.ALL,
        override val needs: String? = null,
        val prepare: ((ByteArray) -> Exchange?)? = null,
        val edit: (ByteArray) -> ByteArray,
    ) : Rule {
        override val kind get() = AdapterKind.MOSS
        override val route get() = rpc
        override val point get() = kind.id
    }

    /** [path] is the URL's encoded path, such as `"/x/v2/splash/list"`. [edit] maps the parsed body. */
    data class Rest(val path: String, override val optional: Boolean = false, override val versions: Versions = Versions.ALL, val edit: (Any) -> Any) : Rule {
        override val kind get() = AdapterKind.REST
        override val route get() = path
        override val point get() = kind.id
    }

    /**
     * [serialName] is a kotlinx serial name, such as `"kntr.srcs.app.splash.model.SplashListResponse"`. It matches the
     * decoded type itself or one field of it, an envelope's `data`. [edit] changes that object in place, on the JSON
     * text before kotlinx decodes it.
     */
    data class Kx(val serialName: String, override val optional: Boolean = false, override val versions: Versions = Versions.ALL, val edit: (JSONObject) -> Unit) : Rule {
        override val kind get() = AdapterKind.KX
        override val route get() = serialName
        override val point get() = kind.id
    }

    /** [found] gets the host's method once it is located, for a feature that calls it. */
    data class Method(
        val target: MethodRef,
        override val optional: Boolean = false,
        override val versions: Versions = Versions.ALL,
        override val needs: String? = null,
        val found: ((java.lang.reflect.Method) -> Unit)? = null,
        val decide: (Call) -> Outcome,
    ) : Rule {
        override val kind get() = AdapterKind.METHOD
        override val route get() = "${target.className}.${target.name}"
        override val point get() = target.id
    }
}

/** What gets one row under a feature's switch. [key] names the row. */
sealed interface FeatureItem {
    val key: String
    val title: String
}

/** A setting that tunes its feature, saved under [key]. The host's [Config] keeps its value current. */
sealed interface Setting : FeatureItem

/** Tests the connection to the parse servers when tapped. Nothing is saved under [key]. */
class ServerCheckItem(override val key: String, override val title: String) : FeatureItem

/** Tests how fast each of [CDN_NODES] is when tapped, and lets the person pick one from the results. Nothing is saved under [key]. */
class CdnTestItem(override val key: String, override val title: String, val summary: String) : FeatureItem

/**
 * One of the whole numbers [values], which tunes its feature, saved under [key]. The host's [Config] keeps [value] current.
 * [needs] gives the server a value does nothing without.
 */
class IntSetting(
    override val key: String,
    override val title: String,
    values: IntProgression,
    val default: Int,
    val needs: (Int) -> TextSetting? = { null },
    val label: (Int) -> String,
) : Setting {
    val values: List<Int> = values.toList()

    /** What a [stored] number counts as: one that is no longer offered, as the default. */
    fun accept(stored: Int): Int = if (stored in values) stored else default

    init {
        require(default in values) { "default $default outside $values" }
    }

    @Volatile var value: Int = default
        internal set
}

/**
 * Entries typed one per line. The prefs keep the text as typed; [value] holds its trimmed, non-blank, distinct lines
 * in order. [invalid] says whether a trimmed, non-blank line is malformed, for the editor to point at.
 */
class LinesSetting(override val key: String, override val title: String, val hint: String, val invalid: (String) -> Boolean = { false }) : Setting {
    @Volatile var value: List<String> = emptyList()
        internal set

    /** The 1-based numbers of the lines of [text], blank ones counted, that [invalid] rejects. */
    fun invalidLines(text: String): List<Int> =
        text.lines().mapIndexedNotNull { i, line -> (i + 1).takeIf { line.trim().let { it.isNotEmpty() && invalid(it) } } }

    /** Whether the editor turns [entry] away when it is added: a regex that does not compile. */
    fun rejects(entry: String): Boolean = invalid(entry.trim())

    companion object {
        fun parse(text: String?): List<String> = text.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        /**
         * [entries] with [typed], trimmed, at the end. The same list when it is blank or already there in any case:
         * matching ignores case, so a second spelling would block nothing more.
         */
        fun added(entries: List<String>, typed: String): List<String> {
            val entry = typed.trim()
            return if (entry.isEmpty() || contains(entries, entry)) entries else entries + entry
        }

        /** Whether [entry] is in [entries], ignoring case. */
        fun contains(entries: List<String>, entry: String): Boolean = entries.any { it.equals(entry, ignoreCase = true) }

        /** The stored text of [entries], one per line. */
        fun text(entries: List<String>): String = entries.joinToString("\n")
    }
}

/**
 * One line of text. [normalize] gives the form to store, null refuses. With [presets], each a text to store and its label, the
 * person picks one of those or types another.
 */
class TextSetting(
    override val key: String,
    override val title: String,
    val hint: String,
    val normalize: (String) -> String?,
    val presets: List<ChoiceOption> = emptyList(),
    val input: Input = Input.ADDRESS,
) : Setting {
    enum class Input { ADDRESS, RANGE, NUMBER }

    /** Empty when unset. */
    @Volatile var value: String = ""
        internal set

    /** What to store for [typed]: empty for blank, which clears, and null when refused. */
    fun accept(typed: String): String? = if (typed.isBlank()) "" else normalize(typed)
}

/** One selectable option of a setting. */
data class ChoiceOption(val key: String, val label: String)

/** A multi-select setting backed by comma-separated option keys under [key]. */
class MultiChoiceSetting(
    override val key: String,
    override val title: String,
    val options: List<ChoiceOption>,
) : Setting {
    init {
        require(options.isNotEmpty()) { "options must not be empty" }
        require(options.all { it.key.isNotBlank() && ',' !in it.key }) { "option keys must be non-blank and must not contain ','" }
        require(options.map { it.key }.toSet().size == options.size) { "option keys must be unique" }
    }

    @Volatile var value: Set<String> = emptySet()
        internal set

    fun parse(text: String?): Set<String> {
        if (text.isNullOrBlank()) return LinkedHashSet()
        val raw = text.split(',').mapTo(HashSet()) { it.trim() }
        return options.mapNotNullTo(LinkedHashSet()) { option -> option.key.takeIf { it in raw } }
    }

    fun encode(selected: Set<String>): String =
        options.mapNotNull { option -> option.key.takeIf { it in selected } }.joinToString(",")
}

/**
 * One mode out of [modes] per entry of [items], backed by `item=mode,item=mode` under [key]. [defaults] gives the mode
 * of each item that is not stored or is stored with an unknown one. By convention the last of [modes] switches an item off.
 */
class ModesSetting(
    override val key: String,
    override val title: String,
    val items: List<ChoiceOption>,
    val modes: List<ChoiceOption>,
    val defaults: Map<String, String>,
) : Setting {
    init {
        require(items.isNotEmpty() && modes.isNotEmpty()) { "items and modes must not be empty" }
        require((items + modes).all { it.key.isNotBlank() && ',' !in it.key && '=' !in it.key }) { "keys must be non-blank and must not contain ',' or '='" }
        require(items.map { it.key }.toSet().size == items.size && modes.map { it.key }.toSet().size == modes.size) { "keys must be unique" }
        require(items.all { defaults[it.key] in modes.map { mode -> mode.key } }) { "defaults must give every item a mode" }
    }

    @Volatile var value: Map<String, String> = defaults
        internal set

    /** Every item with a mode, in item order. */
    fun parse(text: String?): Map<String, String> {
        val stored = stored(text)
        return items.associate { item -> item.key to (stored[item.key] ?: defaults.getValue(item.key)) }
    }

    /** Only the items [text] gives a known mode. */
    fun stored(text: String?): Map<String, String> =
        text.orEmpty().split(',').mapNotNull { pair ->
            pair.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() }
        }.toMap().filter { (item, mode) -> isMode(mode) && items.any { it.key == item } }

    fun encode(chosen: Map<String, String>): String =
        items.joinToString(",") { item -> "${item.key}=${chosen[item.key]?.takeIf(::isMode) ?: defaults.getValue(item.key)}" }

    private fun isMode(key: String) = modes.any { it.key == key }
}

/** A boolean sub-setting that tunes its feature, saved under [key]. The host's [Config] keeps [value] current. */
class BoolSetting(
    override val key: String,
    override val title: String,
    val summary: String? = null,
    val default: Boolean = false,
) : Setting {
    @Volatile var value: Boolean = default
        internal set
}

/**
 * A visual configuration entry backed by a raw string under [key].
 * [summary] turns the stored string into a short label; the UI opens a dedicated visual editor for it.
 */
class VisualSetting(
    override val key: String,
    override val title: String,
    val summary: (String) -> String,
) : Setting {
    @Volatile var value: String = ""
        internal set
}

/** A contributor account setting backed by the private user ID string under [key]. */
class AccountSetting(
    override val key: String,
    override val title: String,
    val summary: String,
) : Setting {
    @Volatile var value: String = ""
        internal set
}

class Feature(
    val key: String,
    val title: String,
    /** Only what the title leaves out, such as a side effect or what keeps working; null when the title says it all. */
    val summary: String? = null,
    val category: Category,
    val defaultOn: Boolean = false,
    val rules: List<Rule> = emptyList(),
    val setting: Setting? = null,
    val extraSettings: List<FeatureItem> = emptyList(),
    /** Active with no switch: whatever the stored flag says, the feature is on, and its [setting] decides what it does. */
    val alwaysOn: Boolean = false,
    /** The [Contract.SUPPORTED_SUBPROCESSES] its rules also run in. */
    val subprocesses: Set<String> = emptySet(),
    /** Bilibili reads it only while starting, so a change shows from its next cold start. Settings pages say so. */
    val needsRestart: Boolean = false,
    /** What its rules count through [Blocked]; null for a feature that changes how something works instead of removing it. */
    val tally: Tally? = null,
    /** The card its rows are on, null in a category without topics. */
    val topic: Topic? = null,
    /** More settings, on the cards of other topics than [topic]. */
    val topicSettings: Map<Topic, List<FeatureItem>> = emptyMap(),
) {
    /** What gets a row under the switch, in display order. */
    val items: List<FeatureItem> get() = listOfNotNull(setting) + extraSettings

    /** Every [Setting] owned by this feature, in display order. */
    val allSettings: List<Setting>
        get() = (items + topicSettings.values.flatten()).filterIsInstance<Setting>()
}

enum class Locator { NAME, FINGERPRINT }

sealed interface PointStatus {
    data object Pending : PointStatus

    /** [scanned] says that a finished fingerprint scan did not help either. */
    data class NotFound(val reason: String, val scanned: Boolean = false) : PointStatus

    data class InstallFailed(val reason: String, val by: Locator) : PointStatus

    data class Installed(val by: Locator) : PointStatus
}

val PointStatus.isInstalled: Boolean get() = this is PointStatus.Installed

sealed interface HookStatus {
    data object Off : HookStatus
    /** [blocked] is what the feature has counted through [Blocked] since it was installed, restarts included. */
    data class Active(val blocked: Long) : HookStatus

    data class Unhooked(val points: List<String>) : HookStatus

    data class Failed(val error: String) : HookStatus

    /** Switched on, but none of its rules applies to this Bilibili version. */
    data object NotApplicable : HookStatus
}

/** Pure code logs through this so JVM tests stay free of Android. */
interface Logger {
    fun info(message: String)
    fun warn(message: String, error: Throwable? = null)
    fun error(message: String, error: Throwable? = null)
}
