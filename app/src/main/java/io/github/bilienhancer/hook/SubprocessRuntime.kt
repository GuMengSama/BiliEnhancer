package io.github.bilienhancer.hook

import android.util.Log
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.core.BlockCounts
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Router
import io.github.libxposed.api.XposedModule
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * One of Bilibili's [Contract.SUBPROCESSES], [process]. Only the method rules of features that name it in
 * [io.github.bilienhancer.core.Feature.subprocesses] hook it. The main process reports diagnostics; this one only logs.
 */
class SubprocessRuntime(
    private val module: XposedModule,
    private val process: String,
    hostApk: String,
    hostVersionCode: Long?,
    classLoader: ClassLoader,
    dataDir: String,
) {
    private val log = AndroidLogger(module)
    private val features = Features.all.filter { process in it.subprocesses }
    private val config = Config(features)
    private val counts = BlockCounts()
    private val router = Router(features, config, log, hostVersionCode, counts)
    private val worker by lazy {
        Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "BiliEnhancer-counts").apply { isDaemon = true } }
    }
    private val blockFile = BlockFile(File(dataDir, BlockFile.DIR), process, counts, log) { delayMs, task ->
        worker.schedule(task, delayMs, TimeUnit.MILLISECONDS)
    }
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
            blockFile.start()
            remoteConfig.start()
            scanner.start(null)
            log.info("start process=$process points=${points.size} config=${config.source}")
        } catch (t: Throwable) {
            Log.e(AndroidLogger.TAG, "$process start failed", t)
        }
    }
}
