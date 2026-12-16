package io.github.bilienhancer.app

import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.Location
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointStatus

class LocationPlan private constructor(
    val apk: String,
    val moduleApk: String,
    private val kept: Map<String, Location>,
    val wanted: Set<String>,
) {
    fun result(scanned: Map<String, Location>) = Locations(apk, moduleApk, kept + scanned)

    val markerKey: String get() = "$apk\n$moduleApk"

    companion object {
        fun of(report: Diagnostics, stored: Locations?, moduleApk: String, fingerprinted: Set<String>): LocationPlan? {
            val apk = report.apk ?: return null
            // A module upgrade can trigger a partial scan. Keep mappings the running host
            // just verified, or a later subprocess loses them when this scan is saved.
            val kept = when {
                stored == null || stored.apk != apk -> emptyMap()
                stored.moduleApk == moduleApk -> stored.points
                else -> report.points.filter { it.status == PointStatus.Installed(Locator.FINGERPRINT) && it.id in fingerprinted }
                    .mapNotNull { point -> (stored.points[point.id] as? Location.Found)?.let { point.id to it } }.toMap()
            }
            val wanted = report.points.filter { it.status is PointStatus.NotFound && it.id in fingerprinted && it.id !in kept }.mapTo(LinkedHashSet()) { it.id }
            return if (wanted.isEmpty()) null else LocationPlan(apk, moduleApk, kept, wanted)
        }
    }
}
