package io.github.bilienhancer.hook

import android.util.Log
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Router
import io.github.libxposed.api.XposedModule

/**
 * Bilibili's [Contract.WEB_PROCESS] runs mini-games and shows their reward ads there. Only the method rules of features with
 * [io.github.bilienhancer.core.Feature.webProcess] hook it. The main process reports diagnostics; this one only logs.
 */
class WebRuntime(
    private val module: XposedModule,
    hostApk: String,
    hostVersionCode: Long?,
    classLoader: ClassLoader,
) {
    private val log = AndroidLogger(module)
    private val features = Features.all.filter { it.webProcess }
    private val config = Config(features)
    private val router = Router(features, config, log, hostVersionCode)
    private val points = router.methodTargets.map { MethodPoint(it, module, router, log) }
    private val remoteConfig: RemoteConfig = RemoteConfig(module, config, log) { scanner.onChange(null) }
    private val scanner: HookScanner = HookScanner(
        points = points,
        classLoader = classLoader,
        hostApk = hostApk,
        simulatedRename = ::emptySet,
        locationsText = { remoteConfig.string(Contract.KEY_LOCATIONS) },
        send = {},
        onWorker = { _, task -> task.run() },
    )

    fun start() {
        if (BuildConfig.EMPTY) return
        try {
            remoteConfig.start()
            scanner.start(null)
            log.info("start process=${Contract.WEB_PROCESS} points=${points.size} config=${config.source}")
        } catch (t: Throwable) {
            Log.e(AndroidLogger.TAG, "web process start failed", t)
        }
    }
}
