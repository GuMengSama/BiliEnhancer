package io.github.bilienhancer.core

/** An enabled feature that does not work in this Bilibili, or not in every process of it. */
data class Broken(val feature: Feature, val faults: List<Fault>)

/** [process] is null for the main process. */
data class Fault(val cause: Cause, val process: String? = null)

sealed interface Cause {
    /** The hook points the feature needs that are not installed, as the same report has them. */
    data class Unhooked(val points: List<PointReport>) : Cause

    /** A rule threw; the host turned the feature off until Bilibili restarts. */
    data class Error(val message: String) : Cause
}

/** The features that are on and do not work, in [Features.all] order. A hook point no enabled feature needs does not count. */
fun Diagnostics.broken(): List<Broken> {
    val statuses = features.associate { it.key to it.status }
    val scanned = points.filter { it.status == PointStatus.Installed(Locator.FINGERPRINT) }.mapTo(HashSet()) { it.id }
    return Features.all.mapNotNull { feature ->
        val status = statuses[feature.key]
        if (status == HookStatus.Off) return@mapNotNull null
        val own = cause(status, points)
        val others = elsewhere.mapNotNull { other ->
            val cause = cause(other.features.firstOrNull { it.key == feature.key }?.status, other.points)
            // Every process loads the same APK, so a point that is missing here is missing there too and says nothing new,
            // and one it missed before a scan that found it here ended is found when it next starts.
            cause?.takeUnless { it is Cause.Unhooked && (own is Cause.Unhooked || it.points.all { p -> (p.status as? PointStatus.NotFound)?.scanned == false && p.id in scanned }) }
                ?.let { Fault(it, other.process) }
        }
        (listOfNotNull(own?.let { Fault(it) }) + others).takeIf { it.isNotEmpty() }?.let { Broken(feature, it) }
    }
}

private fun cause(status: HookStatus?, points: List<PointReport>): Cause? = when (status) {
    is HookStatus.Unhooked -> {
        val reported = points.associateBy { it.id }
        // Only looked for once startup is over, or right after the feature was switched on.
        val waiting = status.points.isNotEmpty() && status.points.all { reported[it]?.status == PointStatus.Pending }
        if (waiting) null else Cause.Unhooked(status.points.map { reported[it] ?: PointReport(it, PointStatus.Pending, 0) })
    }
    is HookStatus.Failed -> Cause.Error(status.error)
    HookStatus.Off, HookStatus.NotApplicable, is HookStatus.Active, null -> null
}
