package io.github.bilipure.app

import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.Location
import io.github.bilipure.core.Locations
import io.github.bilipure.core.PointStatus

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
            val kept = stored?.takeIf { it.apk == apk && it.moduleApk == moduleApk }?.points.orEmpty()
            val wanted = report.points.filter { it.status is PointStatus.NotFound && it.id in fingerprinted && it.id !in kept }.mapTo(LinkedHashSet()) { it.id }
            return if (wanted.isEmpty()) null else LocationPlan(apk, moduleApk, kept, wanted)
        }
    }
}
