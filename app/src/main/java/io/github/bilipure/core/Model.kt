package io.github.bilipure.core

enum class Category { AD, BLOAT, POPUP, MISC }

/** The three generic response entry points. [id] is the stable name used in logs and diagnostics. */
enum class AdapterKind(val id: String) {
    MOSS("moss"),
    REST("rest"),
    KX("kotlinx"),
}

sealed interface Rule {
    val kind: AdapterKind

    /** [rpc] is `"bilibili.app.dynamic.v2.Dynamic/DynAll"`. [edit] rewrites the protobuf wire bytes of the reply. */
    data class Moss(val rpc: String, val edit: (ByteArray) -> ByteArray) : Rule {
        override val kind get() = AdapterKind.MOSS
    }

    /** [path] is the URL's encoded path, such as `"/x/v2/splash/list"`. [edit] maps the parsed body. */
    data class Rest(val path: String, val edit: (Any) -> Any) : Rule {
        override val kind get() = AdapterKind.REST
    }

    /** [serialName] is a kotlinx serial name, such as `"kntr.srcs.app.splash.model.SplashListResponse"`. */
    data class Kx(val serialName: String, val edit: (Any) -> Any) : Rule {
        override val kind get() = AdapterKind.KX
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
