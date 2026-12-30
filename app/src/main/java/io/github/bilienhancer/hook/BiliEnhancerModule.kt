package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Ids
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.util.concurrent.atomic.AtomicBoolean

class BiliEnhancerModule : XposedModule() {
    private var processName = ""
    private val started = AtomicBoolean()

    /** Names this start of this process in everything it reports. */
    private val run = Ids.next()

    // Held for the process lifetime: remote preferences keep their change listener weakly.
    private var runtime: HostRuntime? = null
    private var subprocessRuntime: SubprocessRuntime? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName != Contract.HOST_PACKAGE) return
        if (processName != Contract.HOST_PACKAGE && processName !in Contract.SUPPORTED_SUBPROCESSES) return
        if (!started.compareAndSet(false, true)) return
        try {
            val app = param.applicationInfo
            if (processName in Contract.SUPPORTED_SUBPROCESSES) {
                subprocessRuntime = SubprocessRuntime(this, processName, app.sourceDir, app.hostVersionCode(), param.classLoader, app.dataDir, run)
                    .also { it.start() }
            } else {
                runtime = HostRuntime(this, processName, app.sourceDir, app.hostVersionCode(), param.classLoader, app.dataDir, run).also { it.start() }
            }
        } catch (t: Throwable) {
            val log = AndroidLogger(this)
            log.error("startup failed", t)
            StartFailure.report(log, processName, run, param.applicationInfo.sourceDir, param.applicationInfo.dataDir, t)
        }
    }
}
