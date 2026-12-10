package io.github.bilienhancer.app

import io.github.bilienhancer.core.Broken
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.broken

/** What the status card tells the user, judged by features: a hook point no enabled feature needs does not count. */
sealed interface ModuleState {
    data object Inactive : ModuleState

    data object Waiting : ModuleState

    data object Working : ModuleState

    /** [broken] follows the order of the feature table. */
    data class Degraded(val broken: List<Broken>) : ModuleState

    companion object {
        fun of(link: Link, diagnostics: Diagnostics?): ModuleState {
            if (link !is Link.Connected) return Inactive
            if (diagnostics == null) return Waiting
            val broken = diagnostics.broken()
            return if (broken.isEmpty()) Working else Degraded(broken)
        }
    }
}
