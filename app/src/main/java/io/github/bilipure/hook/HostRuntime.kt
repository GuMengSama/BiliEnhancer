package io.github.bilipure.hook

import android.util.Log
import io.github.bilipure.BuildConfig
import io.github.bilipure.core.Config
import io.github.bilipure.core.Contract
import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.Features
import io.github.bilipure.core.Router
import io.github.libxposed.api.XposedModule
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** Everything that lives in the host process. Each hook point installs on its own and a failure stays in that point. */
class HostRuntime(
    private val module: XposedModule,
    private val processName: String,
    classLoader: ClassLoader,
) {
    private val log = AndroidLogger(module)
    private val config = Config(Features.all)
    private val router = Router(Features.all, config, log)
    private val remoteConfig = RemoteConfig(module, config, log, ::onRemoteChange)
    private val sender = ReportSender(log, ReportSender.Companion::currentApplication)
    private val points: List<HookPoint> =
        listOf(MossAdapter(module, router, log), RestAdapter(module, router, log), KxAdapter(module, router, log)) +
            router.methodTargets.map { MethodPoint(it, module, router, log) } +
            SettingsEntry(module, log).points
    private val worker: ScheduledExecutorService by lazy {
        Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "BiliPure-report").apply { isDaemon = true } }
    }
    private val scanner = HookScanner(
        points = points,
        classLoader = classLoader,
        faults = ::debugFaults,
        send = ::report,
        later = { delayMs, task -> worker.schedule(task, delayMs, TimeUnit.MILLISECONDS) },
    )

    fun start() {
        step("banner") {
            log.info("start process=$processName framework=${module.frameworkName} ${module.frameworkVersion} build=${BuildConfig.BUILD_TYPE}")
        }
        if (BuildConfig.EMPTY) return
        step("config") {
            remoteConfig.start()
            log.info("config source=${config.source}")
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
        scanner.onRequest(remoteConfig.string(Contract.KEY_REPORT_REQUEST))
    }

    private fun debugFaults(): Set<String> {
        if (!BuildConfig.DEBUG) return emptySet()
        return try {
            remoteConfig.strings(Contract.KEY_DEBUG_FAULTS)
        } catch (t: Throwable) {
            log.warn("debug faults unreadable, scanning without them", t)
            emptySet()
        }
    }

    private fun report(answers: String) {
        try {
            sender.send(diagnostics(answers))
        } catch (t: Throwable) {
            log.warn("report: could not build it", t)
        }
    }

    private fun diagnostics(answers: String) = Diagnostics(
        process = processName,
        host = sender.hostVersion(),
        config = config.source,
        answers = answers,
        points = points.map { it.report() },
        features = router.featureStatuses(points.associate { it.id to it.status }),
    )
}
