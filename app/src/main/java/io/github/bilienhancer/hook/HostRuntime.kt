package io.github.bilienhancer.hook

import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.core.BlockCounts
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.SpeedLockHost
import io.github.bilienhancer.core.SponsorSkip
import io.github.bilienhancer.core.VideoTools
import io.github.libxposed.api.XposedModule
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

private const val SPONSOR_SKIPPED_MS = "sponsor_skipped_ms"

/** [dataDir] is the host's data dir, where the counts are kept across restarts; null keeps them for this process only. */
class HostRuntime(
    private val module: XposedModule,
    private val processName: String,
    private val hostApk: String,
    private val hostVersionCode: Long?,
    private val classLoader: ClassLoader,
    dataDir: String? = null,
) {
    private val log = AndroidLogger(module)
    private val started = System.currentTimeMillis() - (SystemClock.uptimeMillis() - Process.getStartUptimeMillis())
    internal val config = Config(Features.all)
    private val counts = BlockCounts()
    internal val router = Router(Features.all, config, log, hostVersionCode, counts)
    private val remoteConfig = RemoteConfig(module, config, log, ::onRemoteChange)
    private val sender = ReportSender(log, ReportSender.Companion::currentApplication)
    private val dump = if (BuildConfig.DEBUG) ReplyDump { ReportSender.currentApplication()?.cacheDir } else null
    private val moduleApp = ModuleApp(log)
    private val worker: ScheduledExecutorService by lazy {
        Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "BiliEnhancer-report").apply { isDaemon = true } }
    }
    private val blockFile = dataDir?.let {
        BlockFile(File(it, BlockFile.DIR), processName, counts, log) { delayMs, task -> worker.schedule(task, delayMs, TimeUnit.MILLISECONDS) }
    }
    private val faultFile = dataDir?.let { FaultFile(File(it, BlockFile.DIR), processName, log) }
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
    private val configWriter = ConfigWriter.forHost(log, ProviderChannel(ReportSender.Companion::currentApplication))
    private val sponsorUserIdStore = SponsorUserIdStore(configWriter, log, remoteConnected = { remoteConfig.connected })
    private val inApp = InAppSettings(
        module, log, Features.all, config, remoteConfig::string,
        configWriter, moduleApp,
        mineEditor = minePurify,
        openSponsorAccount = { activity -> SponsorDialogs.showAccount(activity, sponsorUserIdStore, log) },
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
            xposed = module,
            titleBadge = sponsorPlayers.titleBadge,
            log = log,
            entries = listOf(
                DescLinkEntry(
                    label = "视频数据",
                    isEnabled = { router.live(Features.VIDEO_TOOLS) },
                    onClick = { activity ->
                        try {
                            VideoToolsDialogs.showVideoStats(
                                activity = activity,
                                tracker = videoToolsTracker,
                                aiSummaryEnabled = VideoTools.aiSummaryEnabled,
                                log = log,
                            )
                        } catch (t: Throwable) {
                            log.warn("video tools: failed to open stats dialog", t)
                        }
                    },
                ),
                DescLinkEntry(
                    label = "下载视频",
                    isEnabled = { router.live(Features.VIDEO_TOOLS) },
                    onClick = { activity ->
                        try {
                            VideoToolsDialogs.showDownload(activity, videoToolsTracker, log)
                        } catch (t: Throwable) {
                            log.warn("video tools: failed to open download dialog", t)
                        }
                    },
                ),
                DescLinkEntry(
                    label = "AI 总结",
                    isEnabled = { router.live(Features.VIDEO_TOOLS) && VideoTools.aiSummaryEnabled },
                    onClick = { activity ->
                        try {
                            VideoToolsDialogs.showAiSummary(activity, videoToolsTracker, log)
                        } catch (t: Throwable) {
                            log.warn("video tools: failed to open ai summary dialog", t)
                        }
                    },
                ),
                DescLinkEntry(
                    label = "空降助手",
                    isEnabled = { router.live(Features.SPONSOR_SKIP) },
                    onClick = { activity ->
                        try {
                            val snapshot = sponsorPlayers.currentSnapshot(activity)
                            SponsorDialogs.showSegmentList(
                                activity = activity,
                                snapshot = snapshot,
                                skippedMs = counts[SPONSOR_SKIPPED_MS],
                                seekTo = { page, position -> sponsorPlayers.seekTo(activity, page, position) },
                                fetchSegments = sponsorPlayers::fetchSegments,
                                livePositionFor = { page -> sponsorPlayers.livePositionFor(activity, page) },
                                userIdStore = sponsorUserIdStore,
                                onSubmitted = { sponsorPlayers.refreshPage(it.page) },
                                log = log,
                            )
                        } catch (t: Throwable) {
                            log.warn("sponsor: failed to open segment panel", t)
                        }
                    },
                ),
            ),
        )
    }
    private val settingsPoints: List<HookPoint> =
        SettingsEntry(module, log, inApp, moduleApp, minePurify = minePurify) { remoteConfig.connected }.points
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
        send = ::report,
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
            videoDescLinks.ensureInstalled()
        }
        step("region unlock") { startRegionUnlock(classLoader, hostVersionCode) { router.live(Features.REGION_UNLOCK) } }
        step("hook points") { scanner.start(remoteConfig.string(Contract.KEY_REPORT_REQUEST)) }
        // Queued behind the scanner's own report, which makes this one unnecessary.
        step("restart report") {
            worker.schedule({ if (restartNews?.pending() == true) report(null) }, HookScanner.STARTUP_DELAY_MS, TimeUnit.MILLISECONDS)
        }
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
        step("video desc links") { videoDescLinks.ensureInstalled() }
    }

    private fun simulatedRename(): Set<String> =
        if (BuildConfig.DEBUG) remoteConfig.strings(Contract.KEY_SIMULATE_RENAME) else emptySet()

    private fun report(answers: String?) {
        try {
            if (sender.send(diagnostics(answers))) restartNews?.told()
        } catch (t: Throwable) {
            log.warn("report: could not build it", t)
        }
    }

    internal fun diagnostics(answers: String?) = Diagnostics(
        process = processName,
        host = sender.hostVersion(),
        apk = hostApk,
        config = config.source,
        answers = answers,
        points = points.map { it.report() },
        features = router.featureStatuses(points.associate { it.id to it.status }, blockFile?.others().orEmpty()),
        started = started,
        startedWith = config.startedWith,
        elsewhere = faultFile?.others(started).orEmpty(),
    )
}
