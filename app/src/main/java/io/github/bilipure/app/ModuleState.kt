package io.github.bilipure.app

import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.PointStatus

sealed interface ModuleState {
    data object Inactive : ModuleState

    data object Waiting : ModuleState

    data class Working(val points: Int) : ModuleState

    data class Degraded(val missing: Int, val points: Int) : ModuleState

    companion object {
        fun of(link: Link, diagnostics: Diagnostics?): ModuleState {
            if (link !is Link.Connected) return Inactive
            if (diagnostics == null) return Waiting
            val missing = diagnostics.points.count { it.status != PointStatus.Installed }
            return if (missing == 0) Working(diagnostics.points.size) else Degraded(missing, diagnostics.points.size)
        }
    }
}
