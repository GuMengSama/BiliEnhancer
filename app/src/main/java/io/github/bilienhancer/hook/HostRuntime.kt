package io.github.bilienhancer.hook

import android.util.Log
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.SponsorSkip
import io.github.libxposed.api.XposedModule
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

class HostRuntime(
    private val module: XposedModule,
    private val processName: String,
    private val hostApk: String,
    private val hostVersionCode: Long?,
    private val classLoader: ClassLoader,
) {
    private val log = AndroidLogger(module)
    private val config = Config(Features.all)
    private val router = Router(Features.all, config, log, hostVersionCode)
    private val remoteConfig = RemoteConfig(module, config, log, ::onRemoteChange)
    private val sender = ReportSender(log, ReportSender.Companion::currentApplication)
    private val dump = if (BuildConfig.DEBUG) ReplyDump { ReportSender.currentApplication()?.cacheDir } else null
    private val moduleApp = ModuleApp(log)
    private val inApp = InAppSettings(
        module, log, Features.all, config, remoteConfig::string,
        ConfigWriter.forHost(log, ProviderChannel(ReportSender.Companion::currentApplication)), moduleApp,
    )
    private val points: List<HookPoint> =
        listOf(MossAdapter(module, router, log, dump), RestAdapter(module, router, log), KxAdapter(module, router, log)) +
            router.methodTargets.map { MethodPoint(it, module, router, log) } +
            SettingsEntry(module, log, inApp, moduleApp) { remoteConfig.connected }.points
    private val worker: ScheduledExecutorService by lazy {
        Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "BiliEnhancer-report").apply { isDaemon = true } }
    }
    private val scanner = HookScanner(
        points = points,
        classLoader = classLoader,
        hostApk = hostApk,
        simulatedRename = ::simulatedRename,
        locationsText = { remoteConfig.string(Contract.KEY_LOCATIONS) },
        send = ::report,
        onWorker = { delayMs, task -> worker.schedule(task, delayMs, TimeUnit.MILLISECONDS) },
    )

    fun start() {
        step("banner") {
            log.info(
                "start process=$processName framework=${module.frameworkName} ${module.frameworkVersion} " +
                    "build=${BuildConfig.BUILD_TYPE} host=${hostVersionCode ?: "unknown"}",
            )
            if (hostVersionCode == null) log.warn("host versionCode unknown, every rule applies")
        }
        if (BuildConfig.EMPTY) return
        step("config") {
            remoteConfig.start()
            log.info("config source=${config.source}")
        }
        step("sponsor players") {
            SponsorSkip.players = SponsorPlayers(
                classLoader, log,
                live = { router.live(Features.SPONSOR_SKIP) },
                fail = { router.fail(Features.SPONSOR_SKIP, it) },
            )
        }
        step("hook points") { scanner.start(remoteConfig.string(Contract.KEY_REPORT_REQUEST)) }
    }

    /** Nothing a part does may stop the next part or reach the host. */
    private fun step(name: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            Log.e(AndroidLogger.TAG, "$name failed", t)
        }
    }

    private fun onRemoteChange() {
        scanner.onChange(remoteConfig.string(Contract.KEY_REPORT_REQUEST))
    }

    private fun simulatedRename(): Set<String> =
        if (BuildConfig.DEBUG) remoteConfig.strings(Contract.KEY_SIMULATE_RENAME) else emptySet()

    private fun report(answers: String?) {
        try {
            sender.send(diagnostics(answers))
        } catch (t: Throwable) {
            log.warn("report: could not build it", t)
        }
    }

    private fun diagnostics(answers: String?) = Diagnostics(
        process = processName,
        host = sender.hostVersion(),
        apk = hostApk,
        config = config.source,
        answers = answers,
        points = points.map { it.report() },
        features = router.featureStatuses(points.associate { it.id to it.status }),
    )
}
