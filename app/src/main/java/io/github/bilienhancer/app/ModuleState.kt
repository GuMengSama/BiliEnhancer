package io.github.bilienhancer.app

import io.github.bilienhancer.core.Broken
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.broken

/** What the status card tells the user, judged by features: a hook point no enabled feature needs does not count. */
sealed interface ModuleState {
    data object Inactive : ModuleState

    data object Waiting : ModuleState

    data object Working : ModuleState

    /** The last report found nothing broken, but Bilibili did not answer when asked again. */
    data object Unconfirmed : ModuleState

    /** The module, or a part of it, threw while Bilibili started. */
    data object StartFailed : ModuleState

    /** [broken] follows the order of the feature table. */
    data class Degraded(val broken: List<Broken>) : ModuleState

    companion object {
        fun of(link: Link, diagnostics: Diagnostics?, rescan: Rescan): ModuleState {
            if (link !is Link.Connected) return Inactive
            if (diagnostics == null) return Waiting
            val broken = diagnostics.broken()
            return when {
                broken.isNotEmpty() -> Degraded(broken)
                diagnostics.failedStarts.isNotEmpty() -> StartFailed
                rescan is Rescan.NoAnswer -> Unconfirmed
                else -> Working
            }
        }
    }
}
