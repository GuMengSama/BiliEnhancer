package io.github.bilienhancer.app

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.annotation.WorkerThread
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.EventCode
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import top.nkbe.npatch.remote.NPatchRemoteClient

data class FrameworkInfo(val name: String, val version: String, val api: Int)

/**
 * The module app's link to the framework's remote preferences. LSPosed and Vector hand the service to the
 * module app by themselves. When none arrives (NPatch local mode), the binder comes from NPatch Manager through
 * NPatch-Remote-API and goes into [XposedServiceHelper], after which both paths look the same.
 */
object ConfigChannel : XposedServiceHelper.OnServiceListener {
    private const val FALLBACK_DELAY_MS = 1500L

    @Volatile private var service: XposedService? = null
    private val registered = AtomicBoolean()
    private val connecting = AtomicBoolean()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun start(context: Context) {
        val app = context.applicationContext
        if (registered.compareAndSet(false, true)) XposedServiceHelper.registerListener(this)
        main.postDelayed({ if (service == null) connectNPatch(app) }, FALLBACK_DELAY_MS)
    }

    /** [listener] runs on the main thread whenever the connection comes or goes. */
    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    val connected: Boolean get() = service != null

    fun frameworkInfo(): FrameworkInfo? {
        val s = service ?: return null
        return try {
            FrameworkInfo(s.frameworkName, s.frameworkVersion, s.apiVersion)
        } catch (t: Throwable) {
            AppLog.warn("framework info unavailable", t, EventCode.LINK_FAILED)
            null
        }
    }

    @WorkerThread
    fun awaitPrefs(context: Context, timeoutMs: Long): SharedPreferences? {
        start(context)
        val up = CountDownLatch(1)
        val onChange = { if (connected) up.countDown() }
        addListener(onChange)
        try {
            if (!connected) up.await(timeoutMs, TimeUnit.MILLISECONDS)
        } finally {
            removeListener(onChange)
        }
        return prefs()
    }

    /** The shared settings, or null when there is no framework or it refuses. */
    fun prefs(): SharedPreferences? {
        val s = service ?: return null
        return try {
            s.getRemotePreferences(Contract.PREFS_GROUP)
        } catch (t: Throwable) {
            AppLog.warn("remote preferences unavailable", t, EventCode.LINK_FAILED)
            null
        }
    }

    override fun onServiceBind(service: XposedService) {
        this.service = service
        notifyListeners()
    }

    override fun onServiceDied(service: XposedService) {
        if (this.service === service) this.service = null
        notifyListeners()
    }

    private fun notifyListeners() {
        main.post { listeners.forEach { it() } }
    }

    private fun connectNPatch(context: Context) {
        if (!connecting.compareAndSet(false, true)) return
        Thread({
            try {
                if (!NPatchRemoteClient.isAvailable(context)) {
                    connecting.set(false)
                    return@Thread
                }
                NPatchRemoteClient.connectAsync(context)
                    .thenAccept { client ->
                        try {
                            val binder = client.service.asBinder()
                            if (binder.isBinderAlive) feedBinder(binder)
                        } finally {
                            connecting.set(false)
                        }
                    }
                    .exceptionally { error ->
                        AppLog.warn("NPatch remote connect failed", error, EventCode.LINK_FAILED)
                        connecting.set(false)
                        null
                    }
            } catch (t: Throwable) {
                AppLog.warn("NPatch remote connect failed", t, EventCode.LINK_FAILED)
                connecting.set(false)
            }
        }, "BiliEnhancer-npatch").apply { isDaemon = true }.start()
    }

    /** `onBinderReceived` is package-private. It is what the framework's provider calls on LSPosed and Vector. */
    private fun feedBinder(binder: IBinder) {
        try {
            val method = XposedServiceHelper::class.java.getDeclaredMethod("onBinderReceived", IBinder::class.java)
            method.isAccessible = true
            method.invoke(null, binder)
        } catch (t: Throwable) {
            AppLog.warn("could not hand the NPatch binder to XposedServiceHelper", t, EventCode.LINK_FAILED)
        }
    }
}
