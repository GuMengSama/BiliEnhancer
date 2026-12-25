package io.github.bilienhancer.hook

import android.util.Log
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.core.BlockCounts
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.NEURON_EVENT_CTOR
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.Rule
import io.github.bilienhancer.core.STORED_EVENT_CTOR
import io.github.libxposed.api.XposedModule
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Web and download use their declared rules. Download fetches the streams of offline videos itself, so it also has the
 * points that edit replies. The push service only needs the alternate queue constructor
 * and push and crash hooks. The main process reports for all, and reads what broke here from the [FaultFile].
 */
class SubprocessRuntime(
    private val module: XposedModule,
    private val process: String,
    hostApk: String,
    private val hostVersionCode: Long?,
    private val classLoader: ClassLoader,
    dataDir: String,
) {
    private val log = AndroidLogger(module)
    private val push = process == Contract.PUSH_PROCESS
    private val features = Features.all.filter { feature ->
        process in feature.subprocesses || (push && feature.rules.any { it is Rule.Method && it.target == STORED_EVENT_CTOR })
    }
    private val config = Config(features)
    private val counts = BlockCounts()
    private val router = Router(features, config, log, hostVersionCode, counts)
    private val worker by lazy {
        Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "BiliEnhancer-counts").apply { isDaemon = true } }
    }
    private val blockFile = BlockFile(File(dataDir, BlockFile.DIR), process, counts, log) { delayMs, task ->
        worker.schedule(task, delayMs, TimeUnit.MILLISECONDS)
    }
    private val points = router.methodTargets.filter { target ->
        !push || target == STORED_EVENT_CTOR || (target != NEURON_EVENT_CTOR && features.any { feature ->
            process in feature.subprocesses && feature.rules.any { it is Rule.Method && it.target == target }
        })
    }.map { MethodPoint(it, module, router, log) } +
        if (process == Contract.DOWNLOAD_PROCESS) listOf(MossAdapter(module, router, log), KxAdapter(module, router, log)) else emptyList()
    private val faultFile = FaultFile(File(dataDir, BlockFile.DIR), process, log)
    private val remoteConfig: RemoteConfig = RemoteConfig(module, config, log) {
        scanner.onChange(null)
        saveFaults()
    }
    private val scanner: HookScanner = HookScanner(
        points = points,
        classLoader = classLoader,
        hostApk = hostApk,
        simulatedRename = ::emptySet,
        locationsText = { remoteConfig.string(Contract.KEY_LOCATIONS) },
        send = { saveFaults() },
        onWorker = { delayMs, task -> worker.schedule(task, delayMs, TimeUnit.MILLISECONDS) },
        wanted = router::wantedPoints,
    )

    fun start() {
        if (BuildConfig.EMPTY) return
        try {
            blockFile.start()
            remoteConfig.start()
            watchCrashPrivacy(config, classLoader, log)
            if (process == Contract.DOWNLOAD_PROCESS) startRegionUnlock(classLoader, hostVersionCode) { router.live(Features.REGION_UNLOCK) }
            router.onFail = ::saveFaults
            scanner.start(null)
            saveFaults()
            log.info("start process=$process points=${points.size} config=${config.source}")
        } catch (t: Throwable) {
            Log.e(AndroidLogger.TAG, "$process start failed", t)
        }
    }

    private fun saveFaults() {
        worker.execute { faultFile.save(faultsIn(process, router, features, points.map { it.report() })) }
    }
}
