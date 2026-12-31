package io.github.bilienhancer.hook

import android.app.Activity
import android.app.ActivityManager
import android.app.Instrumentation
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
    /** The other processes that were there when this one started. */
    @Volatile private var before = emptySet<Int>()

    /** Call it as soon as this process starts, off the main thread. The system hides from an app when its processes started. */
    fun noteOthers() {
        before = others().toSet()
    }

    /** Opens Bilibili's first page in a new task and ends every process, so the system starts a new one for it. When the start throws, nothing ends. */
    fun restart() {
        val app = checkNotNull(context()) { "the host has no application yet" }
        val launcher = checkNotNull(app.packageManager.getLaunchIntentForPackage(Contract.HOST_PACKAGE)?.component) { "no launcher activity" }
        app.startActivity(Intent.makeRestartActivityTask(launcher))
        others().forEach(kill)
        kill(Process.myPid())
    }

    /**
     * Hands every start of the first page that carries a request of the module app to [answer]. The request comes with the start
     * because that reaches a frozen process too, and one whose framework no longer passes on changes of the settings.
     */
    fun watch(xposed: XposedInterface, answer: (request: Long) -> Unit) {
        xposed.hook(Instrumentation::class.java.getMethod("callActivityOnCreate", Activity::class.java, Bundle::class.java)).intercept { chain ->
            try {
                // Reading the extras of another page could break them, see dropSearchedWord.
                val intent = (chain.getArg(0) as Activity).intent?.takeIf { it.action == Intent.ACTION_MAIN }
                intent?.getLongExtra(Contract.EXTRA_RESTART_REQUEST, 0)?.takeIf { it > 0 }?.let(answer)
            } catch (t: Throwable) {
                log.warn("restart: could not read a start", t)
            }
            chain.proceed()
        }
    }

    /** Ends what has run since before [request], which is in milliseconds since boot. This process may be a new one, next to old others. */
    fun answer(request: Long) {
        val old = ownStart() < request
        log.info("restart requested, running since before=$old")
        if (old) return restart()
        others().filter { it in before }.forEach(kill)
    }

    private fun others(): List<Int> =
        systemContext().getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty()
            .filter { it.uid == Process.myUid() && it.pid != Process.myPid() }
            .map { it.pid }

    /** There before the application is. */
    private fun systemContext(): Context {
        val threads = Class.forName("android.app.ActivityThread")
        return threads.getMethod("getSystemContext").invoke(threads.getMethod("currentActivityThread").invoke(null)) as Context
    }
}
