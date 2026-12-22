package io.github.bilienhancer.app

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.edit
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.Location
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.LocationsCodec
import io.github.bilienhancer.core.PointStatus
import java.io.File
import org.luckypray.dexkit.DexKitBridge

object LocationScan {
    private const val TAG = Contract.LOG_TAG
    private const val SERVICE_WAIT_MS = 5000L
    private val lock = Any()

    fun scanAndStoreBlocking(context: Context, report: Diagnostics) {
        val missing = report.points.any { it.status is PointStatus.NotFound && it.id in Fingerprints.all }
        if (report.apk == null || !missing) return
        synchronized(lock) {
            val moduleApk = context.applicationInfo.sourceDir
            val prefs = ConfigChannel.awaitPrefs(context, SERVICE_WAIT_MS)
            if (prefs == null) {
                Log.w(TAG, "locations: no framework link within $SERVICE_WAIT_MS ms, nothing to write them to")
                return
            }
            val stored = LocationsCodec.decode(prefs.getString(Contract.KEY_LOCATIONS, null))
            val plan = LocationPlan.of(report, stored, moduleApk, Fingerprints.all.keys) ?: return
            val opened = System.nanoTime()
            val host = HostApk.open(plan.apk, installedApk(context), context.cacheDir)
            if (host == null) {
                Log.w(TAG, "locations: cannot read the host APK ${plan.apk}")
                return
            }
            host.use {
                Log.i(TAG, "locations: reading ${plan.apk} from ${it.path} took ${(System.nanoTime() - opened) / 1_000_000} ms")
                store(prefs, plan.result(scanOrCrashed(context, plan, it.path)))
            }
        }
    }

    private fun store(prefs: SharedPreferences, locations: Locations) {
        try {
            prefs.edit { putString(Contract.KEY_LOCATIONS, LocationsCodec.encode(locations)) }
        } catch (t: Throwable) {
            Log.w(TAG, "locations: not stored", t)
        }
    }

    private fun scanOrCrashed(context: Context, plan: LocationPlan, hostApkPath: String): Map<String, Location> {
        val marker = ScanMarker(File(context.filesDir, "scan.marker"))
        if (marker.interrupted(plan.markerKey)) {
            marker.end()
            Log.w(TAG, "locations: the last scan of this APK never finished, not scanning it again")
            return plan.wanted.associateWith { Location.Missed("scan crashed") }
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
            Log.w(TAG, "locations: scan failed", t)
            ids.associateWith { Location.Missed("scan failed: ${t.javaClass.simpleName}: ${t.message}") }
        }
        Log.i(TAG, "locations: scanned ${ids.size} point(s) of $apk in ${(System.nanoTime() - started) / 1_000_000} ms")
        return results
    }

    private fun locate(finder: FingerprintFinder, id: String): Location {
        val started = System.nanoTime()
        val matches = try {
            finder.find(id)
        } catch (t: Throwable) {
            return Location.Missed("query failed: ${t.javaClass.simpleName}: ${t.message}")
        }
        val location = when (matches.size) {
            1 -> Location.ofDescriptor(matches.single())
            0 -> Location.Missed("0 matches")
            else -> Location.Missed("${matches.size} matches: ${matches.take(3).joinToString(", ")}")
        }
        Log.i(TAG, "locations: $id -> $location in ${(System.nanoTime() - started) / 1_000_000} ms")
        return location
    }
}
