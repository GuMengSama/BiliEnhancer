package io.github.bilienhancer.hook

import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.core.BlockCounts
import io.github.bilienhancer.core.BranchLog
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.EventLog
import io.github.bilienhancer.core.EventSource
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Ids
import io.github.bilienhancer.core.NEURON_EVENT_CTOR
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.Rule
import io.github.bilienhancer.core.STORED_EVENT_CTOR
import io.github.bilienhancer.core.Thrown
import io.github.bilienhancer.core.Trail
import io.github.libxposed.api.XposedModule
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Web, download and widgets use their declared rules. Download fetches the streams of offline videos itself, so it also has the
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
    private val run: String = Ids.next(),
) {
    private val log = AndroidLogger(module)
    private val push = process == Contract.PUSH_PROCESS
    private val features = Features.all.filter { feature ->
        process in feature.subprocesses || (push && feature.rules.any { it is Rule.Method && it.target == STORED_EVENT_CTOR })
    }
    private val config = Config(features).also { log.redact = it::redactLine }
    private val started = processStarted()
    private val events = EventLog(::age, config::redact)
    private val branches = BranchLog(::age) { record.counted() }
    private val counts = BlockCounts()
    private val router = Router(features, config, log, hostVersionCode, counts, events)
    private val worker by lazy {
        Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "BiliEnhancer-counts").apply { isDaemon = true } }
    }
    private val blockFile = BlockFile(File(dataDir, BlockFile.DIR), process, counts, log, saved = { record.counted() }) { delayMs, task ->
        worker.schedule(task, delayMs, TimeUnit.MILLISECONDS)
    }
    private val points = router.methodTargets.filter { target ->
        !push || target == STORED_EVENT_CTOR || (target != NEURON_EVENT_CTOR && features.any { feature ->
            process in feature.subprocesses && feature.rules.any { it is Rule.Method && it.target == target }
        })
    }.map { MethodPoint(it, module, router, log) } +
        if (process == Contract.DOWNLOAD_PROCESS) listOf(MossAdapter(module, router, log), KxAdapter(module, router, log)) else emptyList()
    private val faultFile = FaultFile(File(dataDir, BlockFile.DIR), process, log)
    private val snapshots = Snapshots(run)
    private val record: RunRecord = RunRecord(faultFile, log, ::later) { diagnostics() }
    private val remoteConfig: RemoteConfig = RemoteConfig(module, config, log, events) {
        scanner.onChange(null)
        // The main process is about to answer the same request, and reads this.
        record.changed(urgent = sinceStart() > HookScanner.STARTUP_DELAY_MS)
    }
    @Volatile private var starts = emptyList<Thrown>()
    @Volatile private var lastStep: String? = null
    private val scanner: HookScanner = HookScanner(
        points = points,
        classLoader = classLoader,
        hostApk = hostApk,
        simulatedRename = ::emptySet,
        locationsText = { remoteConfig.string(Contract.KEY_LOCATIONS) },
        send = { record.changed(urgent = true) },
        snapshot = {},
        onWorker = { delayMs, task -> worker.schedule(task, delayMs, TimeUnit.MILLISECONDS) },
        wanted = router::wantedPoints,
    )

    fun start() {
        if (BuildConfig.EMPTY) return
        try {
            for (point in points) point.sink = events
            later(0) {
                faultFile.rotate(started)
                record.saveStart(startRecord(process, config.source, started, snapshots.next(), lastStep))
            }
            Trail.recorder = branches
            events.onChange = { urgent -> record.changed(urgent) }
            blockFile.start()
            remoteConfig.start()
            watchCrashPrivacy(config, classLoader, log)
            if (process == Contract.DOWNLOAD_PROCESS) startRegionUnlock(classLoader, hostVersionCode) { router.live(Features.REGION_UNLOCK) }
            router.onFail = { record.changed(urgent = true) }
            scanner.start(null)
            lastStep = Diagnostics.READY
            record.changed()
            log.info("start process=$process points=${points.size} config=${config.source}")
        } catch (t: Throwable) {
            log.error("$process start failed", t)
            starts = listOf(Thrown.start("", t, config::redact))
            events.emit(EventCode.START_STEP_FAILED, EventSource(), t)
            record.changed(urgent = true)
        }
    }

    private fun later(delayMs: Long, task: () -> Unit) {
        worker.schedule({
            try {
                task()
            } catch (t: Throwable) {
                log.warn("a background task failed", t)
            }
        }, delayMs, TimeUnit.MILLISECONDS)
    }

    private fun diagnostics(): Diagnostics {
        val faults = faultsIn(process, router, features, points.map { it.report() }, starts)
        return Diagnostics(
            process, host = null, apk = null, config = config.source, answers = null, points = faults.points, features = faults.features, started = started,
            module = RUNNING_MODULE, rules = faults.rules, thrown = faults.thrown, origin = snapshots.next(), revision = config.revision, step = lastStep, events = events.records(),
            branches = branches.branches(), moments = branches.moments(), omitted = events.omitted(),
        )
    }
}
