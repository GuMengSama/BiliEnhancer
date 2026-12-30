package io.github.bilienhancer.app

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.annotation.WorkerThread
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.Location
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.LocationsCodec
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.Thrown
import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import org.luckypray.dexkit.DexKitBridge

object LocationScan {
    private const val SERVICE_WAIT_MS = 5000L
    private val lock = ReentrantLock()

    fun scanAndStoreBlocking(context: Context, report: Diagnostics) {
        val missing = report.points.any { it.status is PointStatus.NotFound && it.id in Fingerprints.all }
        if (report.apk == null || !missing) return
        lock.withLock {
            val moduleApk = context.applicationInfo.sourceDir
            val prefs = ConfigChannel.awaitPrefs(context, SERVICE_WAIT_MS)
            if (prefs == null) {
                AppLog.warn("locations: no framework link within $SERVICE_WAIT_MS ms, nothing to write them to", code = EventCode.SCAN_NO_LINK)
                return
            }
            val stored = LocationsCodec.decode(prefs.getString(Contract.KEY_LOCATIONS, null))
            val plan = LocationPlan.of(report, stored, moduleApk, Fingerprints.all.keys) ?: return
            val opened = System.nanoTime()
            val host = HostApk.open(plan.apk, installedApk(context), context.cacheDir)
            if (host == null) {
                AppLog.warn("locations: cannot read the host APK ${plan.apk}", code = EventCode.SCAN_NO_APK)
                return
            }
            host.use {
                AppLog.info("locations: reading ${plan.apk} from ${it.path} took ${(System.nanoTime() - opened) / 1_000_000} ms")
                store(prefs, plan.result(scanOrCrashed(context, plan, it.path)))
            }
        }
    }

    /**
     * Saves [change] and forgets the answers that only say a scan broke, so the next report has those points scanned again.
     * Only a person asks for this: a scan that crashes the app every time must not run by itself again. While a scan is
     * running its answers are still to come, and nothing is forgotten.
     */
    @WorkerThread
    fun forgetFailures(prefs: SharedPreferences, change: SharedPreferences.Editor.() -> Unit): PutResult {
        if (!lock.tryLock()) return prefs.save(change)
        try {
            val stored = LocationsCodec.decode(prefs.getString(Contract.KEY_LOCATIONS, null))
            val kept = stored?.withoutFailures()
            return prefs.save {
                if (kept != null && kept != stored) putString(Contract.KEY_LOCATIONS, LocationsCodec.encode(kept))
                change()
            }
        } finally {
            lock.unlock()
        }
    }

    private fun store(prefs: SharedPreferences, locations: Locations) {
        val result = prefs.save { putString(Contract.KEY_LOCATIONS, LocationsCodec.encode(locations)) }
        if (!result.saved) AppLog.warn("locations: not stored: ${result.reason}", code = EventCode.SCAN_NOT_STORED)
    }

    private fun scanOrCrashed(context: Context, plan: LocationPlan, hostApkPath: String): Map<String, Location> {
        val marker = ScanMarker(File(context.filesDir, "scan.marker"))
        if (marker.interrupted(plan.markerKey)) {
            marker.end()
            AppLog.warn("locations: the last scan of this APK never finished, not scanning it again", code = EventCode.SCAN_INTERRUPTED)
            return plan.wanted.associateWith { Location.Missed(SCAN_CRASHED) }
        }
        marker.begin(plan.markerKey)
        try {
            return scan(hostApkPath, plan.wanted)
        } finally {
            marker.end()
        }
    }

    private fun installedApk(context: Context): String? =
        try {
            context.packageManager.getApplicationInfo(Contract.HOST_PACKAGE, 0).sourceDir
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

    private fun scan(apk: String, ids: Set<String>): Map<String, Location> {
        val started = System.nanoTime()
        val results = try {
            System.loadLibrary("dexkit")
            DexKitBridge.create(apk).use { bridge ->
                val finder = FingerprintFinder(bridge, ids.associateWith { Fingerprints.all.getValue(it) })
                ids.associateWith { id -> locate(finder, id) }
            }
        } catch (t: Throwable) {
            AppLog.warn("locations: scan failed", t, EventCode.SCAN_FAILED)
            ids.associateWith { Location.Missed("$SCAN_FAILED: ${Thrown.describe(t)}") }
        }
        AppLog.info("locations: scanned ${ids.size} point(s) of $apk in ${(System.nanoTime() - started) / 1_000_000} ms")
        AppLog.event(EventCode.SCAN_DONE)
        return results
    }

    private fun locate(finder: FingerprintFinder, id: String): Location {
        val started = System.nanoTime()
        val matches = try {
            finder.find(id)
        } catch (t: Throwable) {
            return Location.Missed("$QUERY_FAILED: ${Thrown.describe(t)}")
        }
        val location = when (matches.size) {
            1 -> Location.ofDescriptor(matches.single())
            0 -> Location.Missed("0 matches").also { AppLog.event(EventCode.SCAN_NO_MATCH, id) }
            else -> Location.Missed("${matches.size} matches: ${matches.take(3).joinToString(", ")}").also { AppLog.event(EventCode.SCAN_AMBIGUOUS, id) }
        }
        AppLog.info("locations: $id -> $location in ${(System.nanoTime() - started) / 1_000_000} ms")
        return location
    }
}
