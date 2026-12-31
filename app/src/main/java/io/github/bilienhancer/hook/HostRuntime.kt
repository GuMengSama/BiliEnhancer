package io.github.bilienhancer.hook

import android.app.Activity
import android.view.ViewGroup
import android.widget.Toast
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.core.BlockCounts
import io.github.bilienhancer.core.BranchLog
import io.github.bilienhancer.core.CardListHost
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.EventLog
import io.github.bilienhancer.core.EventSource
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Ids
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.Origin
import io.github.bilienhancer.core.Receipt
import io.github.bilienhancer.core.RecommendationHost
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.SpeedLockHost
import io.github.bilienhancer.core.SponsorSkip
import io.github.bilienhancer.core.Thrown
import io.github.bilienhancer.core.Trail
import io.github.bilienhancer.core.VideoEntriesHost
import io.github.bilienhancer.core.VideoTools
import io.github.libxposed.api.XposedModule
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val SPONSOR_SKIPPED_MS = "sponsor_skipped_ms"

/** An entry whose [open] says so when it fails, because a tap without any response looks like a missed one. */
internal fun descLinkEntry(label: String, icon: String, log: Logger, isEnabled: () -> Boolean, open: (Activity) -> Unit) =
    DescLinkEntry(label, icon, isEnabled) { activity ->
        try {
            open(activity)
        } catch (t: Throwable) {
            log.warn("video desc: failed to open $label", t)
            Toast.makeText(activity, "「$label」打开失败", Toast.LENGTH_SHORT).show()
        }
    }

/** [dataDir] is the host's data dir, where the counts are kept across restarts; null keeps them for this process only. */
class HostRuntime(
    private val module: XposedModule,
    private val processName: String,
    private val hostApk: String,
    private val hostVersionCode: Long?,
    private val classLoader: ClassLoader,
    dataDir: String? = null,
    private val run: String = Ids.next(),
) {
    private val log = AndroidLogger(module)
    private val started = processStarted()
    internal val config = Config(Features.all).also { log.redact = it::redactLine }
    private val events = EventLog(::age, config::redact)
    private val branches = BranchLog(::age) { record.counted() }
    private val counts = BlockCounts()
    internal val router = Router(Features.all, config, log, hostVersionCode, counts, events)
    private val hostRestart = HostRestart(log, ReportSender.Companion::currentApplication)
    private val remoteConfig = RemoteConfig(module, config, log, events, ::onRemoteChange)
    private val sender = ReportSender(log, ReportSender.Companion::currentApplication)
    private val dump = if (BuildConfig.DEBUG) ReplyDump { ReportSender.currentApplication()?.cacheDir } else null
    private val moduleApp = ModuleApp(log, sink = events)
    private val worker: ScheduledExecutorService by lazy {
        Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "BiliEnhancer-report").apply { isDaemon = true } }
    }
    private val blockFile = dataDir?.let {
        BlockFile(File(it, BlockFile.DIR), processName, counts, log, saved = { record.counted() }) { delayMs, task -> worker.schedule(task, delayMs, TimeUnit.MILLISECONDS) }
    }
    private val faultFile = dataDir?.let { FaultFile(File(it, BlockFile.DIR), processName, log) }
    private val failedStarts = CopyOnWriteArrayList<Thrown>()
    private val faultReportPending = AtomicBoolean()
    private val snapshots = Snapshots(run)

    /** The start step that finished last. */
    @Volatile private var lastStep: String? = null
    private val record: RunRecord = RunRecord(faultFile, log, ::later) { diagnostics(null) }
    private val restartNews = dataDir?.let { RestartNews(File(it, "${BlockFile.DIR}/started-with"), config::startedWith, log) }
    private val mineSnapshotSender = MineSnapshotSender(log, ReportSender.Companion::currentApplication) { task ->
        worker.execute { task() }
    }
    private val mineIconSender = MineIconSender(
        log,
        ReportSender.Companion::currentApplication,
        dispatch = { task -> worker.execute { task() } },
    )
    private val minePurify = MinePurifyHook(config, router, log, mineSnapshotSender, iconSender = mineIconSender)
    private val configWriter = ConfigWriter.forHost(log, ProviderChannel(ReportSender.Companion::currentApplication), events)
    private val sponsorUserIdStore = SponsorUserIdStore(configWriter, log, remoteConnected = { remoteConfig.connected })
    private val inApp = InAppSettings(
        module, log, Features.all, config, remoteConfig::string,
        configWriter, moduleApp, hostRestart::restart,
        mineEditor = minePurify,
        openSponsorAccount = { activity -> AccountWindow(activity, sponsorUserIdStore, log).show() },
    )
    private val sponsorPlayers by lazy {
        SponsorPlayers(
            classLoader, log,
            live = { router.live(Features.SPONSOR_SKIP) },
            fail = { router.fail(Features.SPONSOR_SKIP, it) },
            skipped = { distance ->
                router.count(Features.SPONSOR_SKIP)
                counts.add(SPONSOR_SKIPPED_MS, distance)
            },
        )
    }
    private val videoToolsTracker by lazy {
        VideoToolsTracker(
            classLoader = classLoader,
            log = log,
            fallbackSnapshot = { activity -> sponsorPlayers.currentSnapshot(activity) },
        )
    }
    private val videoDescLinks by lazy {
        VideoDescLinks(
            titleBadge = sponsorPlayers.titleBadge,
            log = log,
            entries = listOf(
                descLinkEntry("视频数据", "playdata-square-line@500", log, { router.live(Features.VIDEO_TOOLS) }) { activity ->
                    VideoToolsDialogs.showVideoStats(
                        activity = activity,
                        tracker = videoToolsTracker,
                        aiSummaryEnabled = VideoTools.aiSummaryEnabled,
                        log = log,
                    )
                },
                descLinkEntry("下载视频", "arrow-download-down-line@500", log, { router.live(Features.VIDEO_TOOLS) }) { activity ->
                    VideoToolsDialogs.showDownload(activity, videoToolsTracker, log)
                },
                descLinkEntry("AI 总结", "original-text-line@500", log, { router.live(Features.VIDEO_TOOLS) && VideoTools.aiSummaryEnabled }) { activity ->
                    showAiSummary(activity, videoToolsTracker, log)
                },
                descLinkEntry("空降助手", "skip-beginning-end-line@500", log, { router.live(Features.SPONSOR_SKIP) }) { activity ->
                    when (val page = sponsorPlayers.review(activity)) {
                        null -> activity.toast("先播放一个视频，再打开空降助手")
                        else -> SegmentsWindow(activity, page, counts[SPONSOR_SKIPPED_MS], sponsorUserIdStore, log).show()
                    }
                },
            ),
        )
    }
    private val settingsPoints: List<HookPoint> =
        SettingsEntry(
            module, log, inApp, moduleApp, minePurify = minePurify,
            onMainFrame = { bindFloatingBottomBar(it, router) },
        ) { remoteConfig.connected }.points
    private val ownedPointIds: Set<String> = settingsPoints.mapTo(HashSet()) { it.id }
    internal val points: List<HookPoint> =
        listOf(MossAdapter(module, router, log, dump), RestAdapter(module, router, log), KxAdapter(module, router, log)) +
            router.methodTargets.filterNot { it.id in ownedPointIds }.map { MethodPoint(it, module, router, log) } +
            settingsPoints
    private val scanner = HookScanner(
        points = points,
        classLoader = classLoader,
        hostApk = hostApk,
        simulatedRename = ::simulatedRename,
        locationsText = { remoteConfig.string(Contract.KEY_LOCATIONS) },
        send = { answers -> report(answers) },
        snapshot = ::snapshot,
        onWorker = { delayMs, task -> worker.schedule(task, delayMs, TimeUnit.MILLISECONDS) },
        wanted = { router.wantedPoints() + ownedPointIds },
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
        step("faults") {
            for (point in points) point.sink = events
            faultFile?.let {
                later(0) {
                    it.rotate(started)
                    saveStart()
                }
            }
            router.onFail = ::reportFault
            Trail.recorder = branches
            events.onChange = { urgent -> record.changed(urgent) }
        }
        step("restart") {
            later(0) { hostRestart.noteOthers() }
            hostRestart.watch(module) { request -> configWriter.afterWrites(failed = { tellRestartFailed() }) { hostRestart.answer(request) } }
        }
        step("counts") { blockFile?.start() }
        step("config") {
            minePurify.start()
            remoteConfig.start()
            watchCrashPrivacy(config, classLoader, log)
            log.info("config source=${config.source}")
        }
        step("sponsor players") {
            SponsorSkip.players = sponsorPlayers
            SpeedLockHost.tell = { text -> ReportSender.currentApplication()?.let { Toast.makeText(it, text, Toast.LENGTH_SHORT).show() } }
            config.subscribe(sponsorPlayers::refreshTitleBadges)
            VideoTools.observer = videoToolsTracker
            VideoEntriesHost.entries = videoDescLinks
        }
        step("card lists") {
            RecommendationHost.lookup = RecommendationLookups()::lookup
            CardListHost.style = { list -> styleCards(list as ViewGroup) { router.fail(Features.FLOATING_CARDS, it) } }
        }
        step("live links") { guardLiveLinks(module, log) { router.live(Features.SEARCH_INPUT_REPORT) } }
        step("region unlock") { startRegionUnlock(classLoader, hostVersionCode) { router.live(Features.REGION_UNLOCK) } }
        step("hook points") { scanner.start(remoteConfig.string(Contract.KEY_REPORT_REQUEST), remoteConfig.string(Contract.KEY_SNAPSHOT_REQUEST)) }
        // Queued behind the scanner's own report, which makes this one unnecessary.
        step("restart report") {
            later(HookScanner.STARTUP_DELAY_MS) {
                if (failedStarts.isEmpty()) lastStep = Diagnostics.READY
                record.save()
                if (restartNews?.pending() == true) report(null) else sendPast(onlyFaults = true)
            }
        }
        // Until the start is over there is only this, without the points and rules.
        later(0) { saveStart() }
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

    /** Nothing a part does may stop the next part or reach the host. */
    private fun step(name: String, block: () -> Unit) {
        try {
            block()
            lastStep = name
        } catch (t: Throwable) {
            log.error("$name failed", t)
            failedStarts.add(Thrown.start(name, t, config::redact))
            events.emit(EventCode.START_STEP_FAILED, EventSource(), t)
            reportFault()
        }
    }

    /** Keeps what threw for the next run, and reports it soon: once for all that throws until then, and not during the cold start. */
    private fun reportFault() {
        record.changed(urgent = true)
        if (!faultReportPending.compareAndSet(false, true)) return
        val delay = maxOf(FAULT_DELAY_MS, started + HookScanner.STARTUP_DELAY_MS - System.currentTimeMillis())
        worker.schedule({
            faultReportPending.set(false)
            report(null)
        }, delay, TimeUnit.MILLISECONDS)
    }

    private fun tellRestartFailed() {
        ReportSender.currentApplication()?.let { Toast.makeText(it, RESTART_FAILED, Toast.LENGTH_LONG).show() }
    }

    private fun onRemoteChange() {
        scanner.onChange(remoteConfig.string(Contract.KEY_REPORT_REQUEST), remoteConfig.string(Contract.KEY_SNAPSHOT_REQUEST))
    }

    private fun simulatedRename(): Set<String> =
        if (BuildConfig.DEBUG) remoteConfig.strings(Contract.KEY_SIMULATE_RENAME) else emptySet()

    /** Answers without a scan. The other processes save what they have when they see the same request, which takes them a moment. */
    private fun snapshot(answers: String) {
        later(if (faultFile?.hasCompany() == true) COMPANY_MS else 0) { report(answers, readOnly = true) }
    }

    private fun report(answers: String?, readOnly: Boolean = false) {
        // First how the run before ended, as whoever asked makes the log once the answer is there.
        if (answers != null) try {
            sendPast()
        } catch (t: Throwable) {
            log.warn("report: could not send the runs before", t)
        }
        try {
            val report = diagnostics(answers, readOnly)
            deliver(checkNotNull(report.origin), DiagnosticsCodec.encode(report), 1)
        } catch (t: Throwable) {
            log.warn("report: could not build it", t)
        }
        record.changed()
    }

    /** Sends the same lines again until they are stored, unless a newer report went out, and gives up after a few times. */
    private fun deliver(origin: Origin, lines: List<String>, attempt: Int) {
        if (origin.seq < newestSent) return
        newestSent = origin.seq
        when (sender.send(origin.report, lines)) {
            Receipt.STORED -> {
                if (!DiagnosticsCodec.isCut(lines, DiagnosticsCodec.STAMP)) restartNews?.told()
                sendPast()
            }
            Receipt.REJECTED -> Unit
            Receipt.MEMORY_ONLY, Receipt.UNCONFIRMED -> if (attempt < SEND_ATTEMPTS) later(RETRY_MS * attempt) { deliver(origin, lines, attempt + 1) } else {
                events.emit(EventCode.REPORT_UNDELIVERED, EventSource(), null)
            }
        }
    }

    /** Sends the runs that are over, each until it is stored. With [onlyFaults], only when something went wrong in one. */
    private fun sendPast(onlyFaults: Boolean = false) {
        val files = faultFile ?: return
        files.prune()
        val past = files.past(started).filter { it.report.origin?.report !in pastSent }
        if (past.isEmpty()) return
        val records = ExitHistory.read(ReportSender.currentApplication())
        val reports = past.map { it to it.report.copy(exit = ExitHistory.of(it, records, started)) }
        if (onlyFaults && reports.none { (_, report) -> report.hasFault }) return
        for ((file, report) in reports) {
            val receipt = sender.send(report.origin?.report, DiagnosticsCodec.encode(report), Contract.METHOD_PUBLISH_PAST)
            if (receipt != Receipt.STORED && receipt != Receipt.REJECTED) continue
            report.origin?.let { pastSent.add(it.report) }
            files.settle(file)
        }
    }

    /** A process that dies while it starts has left at least this. */
    private fun saveStart() {
        record.saveStart(startRecord(processName, config.source, started, snapshots.next(), lastStep, failedStarts.toList()))
    }

    internal fun diagnostics(answers: String?, readOnly: Boolean = false) = Diagnostics(
        process = processName,
        host = sender.hostVersion(),
        apk = hostApk,
        config = config.source,
        answers = answers,
        points = points.map { it.report() },
        features = router.featureStatuses(statuses(), blockFile?.others().orEmpty()),
        started = started,
        startedWith = config.startedWith,
        elsewhere = faultFile?.others(started).orEmpty(),
        module = RUNNING_MODULE,
        rules = router.ruleReports(statuses()),
        thrown = failedStarts + router.thrown,
        origin = snapshots.next(),
        revision = config.revision,
        step = lastStep,
        readOnly = readOnly,
        events = events.records(),
        timings = scanner.timings,
        branches = branches.branches(),
        moments = branches.moments(),
        omitted = events.omitted(),
    )

    /** Both only on the worker. */
    private var newestSent = 0L
    private val pastSent = HashSet<String>()

    private fun statuses() = points.associate { it.id to it.status }

    private companion object {
        const val FAULT_DELAY_MS = 1000L
        const val COMPANY_MS = 400L
        const val SEND_ATTEMPTS = 3
        const val RETRY_MS = 10_000L
    }
}
