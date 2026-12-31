package io.github.bilienhancer.hook

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Logger
import io.github.libxposed.api.XposedInterface

internal const val RESTART_FAILED = "重启失败，请手动重启"

/** Restarts Bilibili from the inside, as without root an app can only end its own processes. */
class HostRestart(
    private val log: Logger,
    private val context: () -> Context?,
    private val ownStart: () -> Long = Process::getStartElapsedRealtime,
    private val kill: (pid: Int) -> Unit = Process::killProcess,
) {
    /** The other processes that were there when this one started, or null while that is not known. */
    @Volatile private var before: Set<Int>? = null

    /** The pids are good for one use, as the system gives them to other processes later. Only on the main thread. */
    private var used = false

    /** Call it as soon as this process starts, off the main thread. The system hides from an app when its processes started. */
    fun noteOthers() {
        before = others().toSet()
    }

    /**
     * Opens Bilibili's first page in a new task and ends every process, so the system starts a new one for it. When the start throws, nothing ends.
     * Call it on the main thread. If that were free to pause the old page meanwhile, the system would give the new page to this process and drop both.
     */
    fun restart() {
        val app = checkNotNull(context()) { "the host has no application yet" }
        val launcher = checkNotNull(launcher(app)) { "no launcher activity" }
        // Asked for first, as nothing slow may come between the start and the kills.
        val others = others()
        app.startActivity(Intent.makeRestartActivityTask(launcher))
        others.forEach(kill)
        kill(Process.myPid())
    }

    /**
     * Hands every start of the first page that carries a request of the module app to [answer]. The request comes with the start
     * because that reaches a frozen process too, and one whose framework no longer passes on changes of the settings. The system
     * keeps the request and sends it again when it brings the page back, with the saved state or from the recent apps, which asks for nothing.
     */
    fun watch(xposed: XposedInterface, answer: (request: Long) -> Unit) {
        xposed.hook(Instrumentation::class.java.getMethod("callActivityOnCreate", Activity::class.java, Bundle::class.java)).intercept { chain ->
            try {
                val page = chain.getArg(0) as Activity
                val intent = page.intent?.takeIf { it.action == Intent.ACTION_MAIN && it.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 }
                // Reading the extras of another page could break them, see dropSearchedWord.
                if (intent != null && chain.getArg(1) == null && page.componentName == launcher(page)) {
                    intent.getLongExtra(Contract.EXTRA_RESTART_REQUEST, 0).takeIf { it > 0 }?.let(answer)
                }
            } catch (t: Throwable) {
                log.warn("restart: could not read a start", t)
            }
            chain.proceed()
        }
    }

    /** Ends what has run since before [request], which is in milliseconds since boot. This process may be a new one, next to old others. Call it as [restart]. */
    fun answer(request: Long) {
        val old = ownStart() < request
        log.info("restart requested, running since before=$old")
        if (old) return restart()
        if (used) return
        used = true
        val noted = before
        // Not known when this process has only just started, so hardly any of the others is newer, or when asking for them failed.
        others().filter { noted == null || it in noted }.forEach(kill)
    }

    private fun launcher(context: Context): ComponentName? = context.packageManager.getLaunchIntentForPackage(Contract.HOST_PACKAGE)?.component

    private fun others(): List<Int> =
        (context() ?: systemContext()).getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty()
            .filter { it.uid == Process.myUid() && it.pid != Process.myPid() }
            .map { it.pid }

    /** There before the application is. */
    @SuppressLint("PrivateApi")
    private fun systemContext(): Context {
        val threads = Class.forName("android.app.ActivityThread")
        return threads.getMethod("getSystemContext").invoke(threads.getMethod("currentActivityThread").invoke(null)) as Context
    }
}
