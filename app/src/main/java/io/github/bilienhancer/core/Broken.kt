package io.github.bilienhancer.core

/** An enabled feature that does not work in this Bilibili. */
data class Broken(val feature: Feature, val cause: Cause)

sealed interface Cause {
    /** The hook points the feature needs that are not installed, as the same report has them. */
    data class Unhooked(val points: List<PointReport>) : Cause

    /** A rule threw; the host turned the feature off until Bilibili restarts. */
    data class Error(val message: String) : Cause
}

/** The features that are on and do not work, in [Features.all] order. A hook point no enabled feature needs does not count. */
fun Diagnostics.broken(): List<Broken> {
    val statuses = features.associate { it.key to it.status }
    val pointsById = points.associateBy { it.id }
    return Features.all.mapNotNull { feature ->
        when (val status = statuses[feature.key]) {
            is HookStatus.Unhooked ->
                Broken(feature, Cause.Unhooked(status.points.map { pointsById[it] ?: PointReport(it, PointStatus.Pending, 0) }))
            is HookStatus.Failed -> Broken(feature, Cause.Error(status.error))
            HookStatus.Off, HookStatus.NotApplicable, is HookStatus.Active, null -> null
        }
    }
}
