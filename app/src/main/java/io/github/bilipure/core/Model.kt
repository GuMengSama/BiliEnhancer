package io.github.bilipure.core

import org.json.JSONObject

enum class Category { AD, BLOAT, POPUP, MISC }

/** [id] is the stable name used in logs and diagnostics. */
enum class AdapterKind(val id: String) {
    MOSS("moss"),
    REST("rest"),
    KX("kotlinx"),
    METHOD("method"),
}

/** One host method. [className] is the binary name (`Outer$Inner` for nested), [params] the parameter types' names, primitives as `"int"`. */
data class MethodRef(val className: String, val name: String, val params: List<String> = emptyList()) {
    /** Id of the hook point on this method: `className.name(params)`, the params comma separated, no spaces. */
    val id: String get() = "$className.$name(${params.joinToString(",")})"
}

class Call(val args: List<Any?>, val returnType: Class<*>)

sealed interface Outcome {
    data object Proceed : Outcome

    /** Answer the call with [value] and skip the host method. */
    data class Return(val value: Any?) : Outcome
}

sealed interface Rule {
    val kind: AdapterKind

    val route: String

    /** Id of the hook point the rule runs on: [AdapterKind.id] for the data kinds, the target's [MethodRef.id] for a method. */
    val point: String

    /** [rpc] is `"bilibili.app.dynamic.v2.Dynamic/DynAll"`. [edit] rewrites the protobuf wire bytes of the reply. */
    data class Moss(val rpc: String, val edit: (ByteArray) -> ByteArray) : Rule {
        override val kind get() = AdapterKind.MOSS
        override val route get() = rpc
        override val point get() = kind.id
    }

    /** [path] is the URL's encoded path, such as `"/x/v2/splash/list"`. [edit] maps the parsed body. */
    data class Rest(val path: String, val edit: (Any) -> Any) : Rule {
        override val kind get() = AdapterKind.REST
        override val route get() = path
        override val point get() = kind.id
    }

    /**
     * [serialName] is a kotlinx serial name, such as `"kntr.srcs.app.splash.model.SplashListResponse"`. It matches the
     * decoded type itself or one field of it, an envelope's `data`. [edit] changes that object in place, on the JSON
     * text before kotlinx decodes it.
     */
    data class Kx(val serialName: String, val edit: (JSONObject) -> Unit) : Rule {
        override val kind get() = AdapterKind.KX
        override val route get() = serialName
        override val point get() = kind.id
    }

    data class Method(val target: MethodRef, val decide: (Call) -> Outcome) : Rule {
        override val kind get() = AdapterKind.METHOD
        override val route get() = "${target.className}.${target.name}"
        override val point get() = target.id
    }
}

class Feature(
    val key: String,
    val title: String,
    val summary: String,
    val category: Category,
    val defaultOn: Boolean,
    val rules: List<Rule> = emptyList(),
)

/** How far one hook point got in this host process. Locating comes before installing. */
sealed interface PointStatus {
    /** Not looked for yet. */
    data object Pending : PointStatus

    /** The target is not in this host build, or could not be told apart from its neighbours. */
    data class NotFound(val reason: String) : PointStatus

    /** The target was located and the framework refused the hook. */
    data class InstallFailed(val reason: String) : PointStatus

    data object Installed : PointStatus
}

sealed interface HookStatus {
    data object Off : HookStatus
    data class Active(val hits: Int) : HookStatus

    /** The feature is enabled and these hook point ids of it are not [PointStatus.Installed]. */
    data class Unhooked(val points: List<String>) : HookStatus

    /** A rule of the feature threw. */
    data class Failed(val error: String) : HookStatus
}

/** Pure code logs through this so JVM tests stay free of Android. */
interface Logger {
    fun info(message: String)
    fun warn(message: String, error: Throwable? = null)
    fun error(message: String, error: Throwable? = null)
}
