package io.github.bilienhancer.core

import org.json.JSONObject

/** [title] heads the category's group and [summary] describes its scope in every settings page. */
enum class Category(val title: String, val summary: String) {
    AD("广告", "开屏 · 推荐流 · 视频页 · 评论 · 恰饭跳过"),
    BLOAT("臃肿组件", "首页右上角游戏中心入口"),
    POPUP("弹窗", "青少年模式 · 首页运营弹窗"),
    MISC("杂项", "评论过滤 · 后台听 · 小窗 · 更新与调试"),
}

/** [id] is the stable name used in logs and diagnostics. */
enum class AdapterKind(val id: String) {
    MOSS("moss"),
    REST("rest"),
    KX("kotlinx"),
    METHOD("method"),
}

/** One host method. [className] is the binary name (`Outer$Inner` for nested), [params] the parameter types' names, primitives as `"int"`. */
data class MethodRef(val className: String, val name: String, val params: List<String> = emptyList()) {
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

sealed interface Rule {
    val kind: AdapterKind

    val route: String

    val point: String

    /** The feature keeps its promise without this rule, so a missing point of it does not make the feature Unhooked. */
    val optional: Boolean

    val versions: Versions

    /** [rpc] is `"bilibili.app.dynamic.v2.Dynamic/DynAll"`. [edit] rewrites the protobuf wire bytes of the reply. */
    data class Moss(val rpc: String, override val optional: Boolean = false, override val versions: Versions = Versions.ALL, val edit: (ByteArray) -> ByteArray) : Rule {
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

    data class Method(val target: MethodRef, override val optional: Boolean = false, override val versions: Versions = Versions.ALL, val decide: (Call) -> Outcome) : Rule {
        override val kind get() = AdapterKind.METHOD
        override val route get() = "${target.className}.${target.name}"
        override val point get() = target.id
    }
}

/** A setting that tunes its feature, saved under [key]. The host's [Config] keeps its value current. */
sealed interface Setting {
    val key: String
    val title: String
}

/** A whole number in [values] that tunes its feature, saved under [key]. The host's [Config] keeps [value] current. */
class IntSetting(override val key: String, override val title: String, val values: IntRange, val default: Int, val label: (Int) -> String) : Setting {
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

    companion object {
        fun parse(text: String?): List<String> = text.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
}

class Feature(
    val key: String,
    val title: String,
    val summary: String,
    val category: Category,
    val defaultOn: Boolean = false,
    val rules: List<Rule> = emptyList(),
    val setting: Setting? = null,
)

enum class Locator { NAME, FINGERPRINT }

sealed interface PointStatus {
    data object Pending : PointStatus

    data class NotFound(val reason: String) : PointStatus

    data class InstallFailed(val reason: String, val by: Locator) : PointStatus

    data class Installed(val by: Locator) : PointStatus
}

val PointStatus.isInstalled: Boolean get() = this is PointStatus.Installed

sealed interface HookStatus {
    data object Off : HookStatus
    data class Active(val hits: Int) : HookStatus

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
