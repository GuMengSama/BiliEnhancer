package io.github.bilienhancer.hook

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import io.github.bilienhancer.core.ExitReason
import io.github.bilienhancer.core.ExitRecord
import io.github.bilienhancer.core.RunExit

/** Why the system says this app's processes ended. Reads the category only, never the trace that comes with it. */
internal object ExitHistory {
    private const val MAX_RECORDS = 32

    /** How [past] ended, which nothing followed until [now]. */
    fun of(past: FaultFile.Past, records: Records, now: Long): RunExit = when (records) {
        is Records.None -> RunExit.Unknown(records.why)
        is Records.Read -> {
            val pid = past.pid
            val started = past.report.started
            if (pid == null || started == null) RunExit.Unknown(RunExit.Why.NONE) else RunExit.match(past.report.process, pid, started, past.next ?: now, records.records)
        }
    }

    sealed interface Records {
        class Read(val records: List<ExitRecord>) : Records

        class None(val why: RunExit.Why) : Records
    }

    fun read(context: Context?): Records {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return Records.None(RunExit.Why.UNSUPPORTED)
        return try {
            val manager = context?.getSystemService(ActivityManager::class.java) ?: return Records.None(RunExit.Why.UNREADABLE)
            Records.Read(manager.getHistoricalProcessExitReasons(null, 0, MAX_RECORDS).map { ExitRecord(it.processName, it.pid, it.timestamp, reasonOf(it.reason)) })
        } catch (_: Throwable) {
            Records.None(RunExit.Why.UNREADABLE)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    internal fun reasonOf(reason: Int): ExitReason = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> ExitReason.CRASH
        ApplicationExitInfo.REASON_CRASH_NATIVE -> ExitReason.CRASH_NATIVE
        ApplicationExitInfo.REASON_ANR -> ExitReason.ANR
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> ExitReason.INITIALIZATION_FAILURE
        ApplicationExitInfo.REASON_LOW_MEMORY -> ExitReason.LOW_MEMORY
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> ExitReason.EXCESSIVE_RESOURCE_USAGE
        ApplicationExitInfo.REASON_USER_REQUESTED -> ExitReason.USER_REQUESTED
        ApplicationExitInfo.REASON_USER_STOPPED -> ExitReason.USER_STOPPED
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> ExitReason.PERMISSION_CHANGE
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> ExitReason.DEPENDENCY_DIED
        ApplicationExitInfo.REASON_EXIT_SELF -> ExitReason.EXIT_SELF
        ApplicationExitInfo.REASON_SIGNALED -> ExitReason.SIGNALED
        // The newer reasons are named by number, as an older system may not have them.
        14 -> ExitReason.FREEZER
        15 -> ExitReason.PACKAGE_STATE_CHANGE
        16 -> ExitReason.PACKAGE_UPDATED
        ApplicationExitInfo.REASON_OTHER -> ExitReason.OTHER
        else -> ExitReason.UNKNOWN
    }
}
