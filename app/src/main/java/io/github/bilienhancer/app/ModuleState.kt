package io.github.bilienhancer.app

import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.PointStatus

/** What the status card tells the user, judged by features: a hook point no enabled feature needs does not count. */
sealed interface ModuleState {
    data object Inactive : ModuleState

    data object Waiting : ModuleState

    data object Working : ModuleState

    /** [broken] is in [Features.all] order. */
    data class Degraded(val broken: List<Broken>) : ModuleState

    companion object {
        fun of(link: Link, diagnostics: Diagnostics?): ModuleState {
            if (link !is Link.Connected) return Inactive
            if (diagnostics == null) return Waiting
            val broken = broken(diagnostics)
            return if (broken.isEmpty()) Working else Degraded(broken)
        }

        fun broken(diagnostics: Diagnostics): List<Broken> {
            val statuses = diagnostics.features.associate { it.key to it.status }
            val points = diagnostics.points.associateBy { it.id }
            return Features.all.mapNotNull { feature ->
                when (val status = statuses[feature.key]) {
                    is HookStatus.Unhooked ->
                        Broken(feature, Cause.Unhooked(status.points.map { points[it] ?: PointReport(it, PointStatus.Pending, 0) }))
                    is HookStatus.Failed -> Broken(feature, Cause.Error(status.error))
                    HookStatus.Off, HookStatus.NotApplicable, is HookStatus.Active, null -> null
                }
            }
        }
    }
}

/** An enabled feature that does not work in this Bilibili. */
data class Broken(val feature: Feature, val cause: Cause)

sealed interface Cause {
    /** The hook points the feature needs that are not installed, as the same report has them. */
    data class Unhooked(val points: List<PointReport>) : Cause

    /** A rule threw; the host turned the feature off until Bilibili restarts. */
    data class Error(val message: String) : Cause
}
