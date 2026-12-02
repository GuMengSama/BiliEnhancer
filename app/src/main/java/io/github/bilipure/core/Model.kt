package io.github.bilipure.core

import org.json.JSONObject

enum class Category { AD, BLOAT, POPUP, MISC }

/** The generic response entry points and the per-method hooks. [id] is the stable name used in logs and diagnostics. */
enum class AdapterKind(val id: String) {
    MOSS("moss"),
    REST("rest"),
    KX("kotlinx"),
    METHOD("method"),
}

/** One host method. [className] is the binary name (`Outer$Inner` for nested), [params] the parameter types' names, primitives as `"int"`. */
data class MethodRef(val className: String, val name: String, val params: List<String> = emptyList())

/** What a hooked method was called with. [returnType] lets a rule build a value of the host's own type. */
class Call(val args: List<Any?>, val returnType: Class<*>)

sealed interface Outcome {
    /** Let the host method run. */
    data object Proceed : Outcome

    /** Answer the call with [value] and skip the host method. */
    data class Return(val value: Any?) : Outcome
}

sealed interface Rule {
    val kind: AdapterKind

    /** What the `hit` log line calls this rule's route. */
    val route: String

    /** [rpc] is `"bilibili.app.dynamic.v2.Dynamic/DynAll"`. [edit] rewrites the protobuf wire bytes of the reply. */
    data class Moss(val rpc: String, val edit: (ByteArray) -> ByteArray) : Rule {
        override val kind get() = AdapterKind.MOSS
        override val route get() = rpc
    }

    /** [path] is the URL's encoded path, such as `"/x/v2/splash/list"`. [edit] maps the parsed body. */
    data class Rest(val path: String, val edit: (Any) -> Any) : Rule {
        override val kind get() = AdapterKind.REST
        override val route get() = path
    }

    /**
     * [serialName] is a kotlinx serial name, such as `"kntr.srcs.app.splash.model.SplashListResponse"`. It matches the
     * decoded type itself or one field of it, an envelope's `data`. [edit] changes that object in place, on the JSON
     * text before kotlinx decodes it.
     */
    data class Kx(val serialName: String, val edit: (JSONObject) -> Unit) : Rule {
        override val kind get() = AdapterKind.KX
        override val route get() = serialName
    }

    /** One host method. [decide] lets the call run or answers it. */
    data class Method(val target: MethodRef, val decide: (Call) -> Outcome) : Rule {
        override val kind get() = AdapterKind.METHOD
        override val route get() = "${target.className}.${target.name}"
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

sealed interface HookStatus {
    data object Off : HookStatus
    data class Active(val hits: Int) : HookStatus
    data class Missing(val what: String) : HookStatus
    data class Failed(val error: String) : HookStatus
}

sealed interface AdapterStatus {
    data object Installed : AdapterStatus
    data class Missing(val what: String) : AdapterStatus
    data class Failed(val error: String) : AdapterStatus
}

/** Pure code logs through this so JVM tests stay free of Android. */
interface Logger {
    fun info(message: String)
    fun warn(message: String, error: Throwable? = null)
    fun error(message: String, error: Throwable? = null)
}
