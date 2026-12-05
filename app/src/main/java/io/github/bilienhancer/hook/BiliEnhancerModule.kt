package io.github.bilienhancer.hook

import android.util.Log
import io.github.bilienhancer.core.Contract
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.util.concurrent.atomic.AtomicBoolean

class BiliEnhancerModule : XposedModule() {
    private var processName = ""
    private val started = AtomicBoolean()

    // Held for the process lifetime: remote preferences keep their change listener weakly.
    private var runtime: HostRuntime? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName != Contract.HOST_PACKAGE || processName != Contract.HOST_PACKAGE) return
        if (!started.compareAndSet(false, true)) return
        try {
            val app = param.applicationInfo
            runtime = HostRuntime(this, processName, app.sourceDir, app.hostVersionCode(), param.classLoader).also { it.start() }
        } catch (t: Throwable) {
            Log.e(AndroidLogger.TAG, "startup failed", t)
        }
    }
}
