package io.github.bilienhancer.app

import android.app.ActivityManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.R
import io.github.bilienhancer.core.AccountSetting
import io.github.bilienhancer.core.AppEntry
import io.github.bilienhancer.core.Appearance
import io.github.bilienhancer.core.BoolSetting
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.IntSetting
import io.github.bilienhancer.core.LinesSetting
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.ModesSetting
import io.github.bilienhancer.core.MultiChoiceSetting
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.SettingsStyle
import io.github.bilienhancer.core.TextSetting
import io.github.bilienhancer.core.VisualSetting
import io.github.bilienhancer.core.Write
import io.github.bilienhancer.core.isInstalled
import java.util.UUID
import java.util.concurrent.Executors

class SettingsActivity : ComponentActivity() {
    private val main = Handler(Looper.getMainLooper())
    private var link by mutableStateOf(readLink())
    private var report by mutableStateOf<StoredReport?>(null)
    private var rescan by mutableStateOf<Rescan>(Rescan.Idle)
    private var entry by mutableStateOf(AppEntry.HOME)
    private var entrySeq by mutableIntStateOf(0)
    private var mineSnapshot by mutableStateOf<MineSnapshot?>(null)
    private var started = false
    private var requested = false
    private var debugCommands = emptyList<String>()

    /** The edits [link] already shows that the framework has not answered yet. */
    private var unanswered = 0

    private val logExport = LogExport(this, { link }, ::requestSnapshot) { withdraw(Contract.KEY_SNAPSHOT_REQUEST) }

    private val backup = ConfigBackup(this) {
        refreshLink()
        requestReport()
    }

    private val updates by viewModels<Updates> {
        viewModelFactory { initializer { Updates(getSharedPreferences(Updates.PREFS, MODE_PRIVATE), SessionInstaller(applicationContext)) } }
    }

    private val launcherIcon by lazy { LauncherIcon(this) }

    private val onChannelChanged = {
        refreshLink()
        runDebugCommands()
        requestIfReady()
    }
    private val onReport = {
        report = ReportStore.read(this)
        rescan = rescan.answeredBy(report)
    }
    private val onMineSnapshot = {
        mineSnapshot = MineSnapshotStore.read(this)
    }
    private val onTimeout = Runnable { rescan = rescan.timedOut() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (repeatsAnOpenPage()) return finish()
        debugCommands = debugCommandsOf(intent)
        entry = AppEntry.of(intent.getStringExtra(Contract.EXTRA_ENTRY))
        report = ReportStore.read(this)
        mineSnapshot = MineSnapshotStore.read(this)
        ConfigChannel.addListener(onChannelChanged)
        backup.restore(savedInstanceState)
        setContent {
            SettingsScreen(
                link = link,
                report = report,
                rescan = rescan,
                exporting = logExport.busy,
                backup = backup,
                updates = updates,
                entry = entry,
                entrySeq = entrySeq,
                mineSnapshot = mineSnapshot,
                onVisualSetting = ::saveVisualSetting,
                onToggle = ::saveAndRequestReport,
                onIntSetting = ::saveIntSetting,
                onLinesSetting = ::saveLinesSetting,
                onTextSetting = ::saveTextSetting,
                onMultiChoiceSetting = ::saveMultiChoiceSetting,
                onModesSetting = ::saveModesSetting,
                onBoolSetting = ::saveBoolSetting,
                onAccountSetting = ::saveAccountSetting,
                onRescan = ::rescan,
                onExportLog = logExport::start,
                onRestartHost = ::restartHost,
                iconState = launcherIcon.state,
                onHideIcon = ::hideIcon,
                onOpenHome = { startActivity(Intent(this, SettingsActivity::class.java)) },
                onSimulateRename = ::setSimulatedRename,
                onExit = ::finish,
            )
        }
    }

    /**
     * The icon and the framework managers open this activity under different names, so the system puts a second one on top
     * of an open one instead of showing that. In the task of another app this one is wanted.
     */
    private fun repeatsAnOpenPage(): Boolean {
        if (isTaskRoot || intent.action != Intent.ACTION_MAIN) return false
        val tasks = getSystemService(ActivityManager::class.java).appTasks.mapNotNull {
            try {
                it.taskInfo
            } catch (_: IllegalArgumentException) {
                null // A task that ended since it was listed.
            }
        }
        return tasks.firstOrNull { it.taskId == taskId }?.baseActivity?.packageName == packageName
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        backup.save(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        debugCommands = debugCommandsOf(intent)
        entry = AppEntry.of(intent.getStringExtra(Contract.EXTRA_ENTRY))
        entrySeq++
        runDebugCommands()
    }

    override fun onStart() {
        super.onStart()
        started = true
        ConfigChannel.start(this)
        ReportStore.addListener(onReport)
        MineSnapshotStore.addListener(onMineSnapshot)
        report = ReportStore.read(this)
        mineSnapshot = MineSnapshotStore.read(this)
        launcherIcon.refresh()
        refreshLink()
        runDebugCommands()
        requestIfReady()
    }

    override fun onStop() {
        started = false
        requested = false
        main.removeCallbacks(onTimeout)
        ReportStore.removeListener(onReport)
        MineSnapshotStore.removeListener(onMineSnapshot)
        withdraw(Contract.KEY_REPORT_REQUEST)
        rescan = Rescan.Idle
        super.onStop()
    }

    override fun onDestroy() {
        ConfigChannel.removeListener(onChannelChanged)
        logExport.stop()
        super.onDestroy()
    }

    /** Shows what is stored. An edit on its way is not stored yet, so [link] stays ahead until the last one is answered. */
    private fun refreshLink() {
        val stored = readLink()
        if (unanswered == 0 || stored is Link.Disconnected || link is Link.Disconnected) link = stored
    }

    private fun readLink(): Link {
        val info = ConfigChannel.frameworkInfo() ?: return Link.Disconnected
        val prefs = ConfigChannel.prefs() ?: return Link.Disconnected
        val simulatedRename = try {
            prefs.getStringSet(Contract.KEY_SIMULATE_RENAME, null).orEmpty().toSet()
        } catch (_: ClassCastException) {
            emptySet()
        }
        val settings = Features.all.flatMap { it.allSettings }
        val values = (settings.filterIsInstance<IntSetting>() + Appearance.all).associate { it.key to storedValue(prefs, it) }
        val bools = settings.filterIsInstance<BoolSetting>().associate { it.key to storedBool(prefs, it) }
        val texts = settings.filter {
            it is LinesSetting || it is TextSetting || it is VisualSetting || it is MultiChoiceSetting || it is ModesSetting || it is AccountSetting
        }.associate { it.key to storedText(prefs, it.key) }
        return Link.Connected(info, Features.all.associate { it.key to prefs.getBoolean(it.key, it.defaultOn) }, simulatedRename, values, texts, bools, revision = storedText(prefs, Contract.KEY_CONFIG_REVISION).ifEmpty { null })
    }

    private fun storedValue(prefs: SharedPreferences, setting: IntSetting): Int =
        try {
            setting.accept(prefs.getInt(setting.key, setting.default))
        } catch (_: ClassCastException) {
            setting.default
        }

    private fun storedBool(prefs: SharedPreferences, setting: BoolSetting): Boolean =
        try {
            prefs.getBoolean(setting.key, setting.default)
        } catch (_: ClassCastException) {
            setting.default
        }

    private fun storedText(prefs: SharedPreferences, key: String): String =
        try {
            prefs.getString(key, "").orEmpty()
        } catch (_: ClassCastException) {
            ""
        }

    private fun debugCommandsOf(intent: Intent): List<String> =
        if (BuildConfig.DEBUG) intent.getStringExtra(EXTRA_DEBUG)?.split(',').orEmpty() else emptyList()

    private fun runDebugCommands() {
        val commands = debugCommands
        if (commands.isEmpty() || link !is Link.Connected) return
        debugCommands = emptyList()
        edit(saved = { AppLog.info("debug: ${commands.joinToString(",")} done") }) {
            for (command in commands) when (command) {
                "simulate-all" -> putStringSet(Contract.KEY_SIMULATE_RENAME, Fingerprints.all.keys.toSet())
                "simulate-none" -> remove(Contract.KEY_SIMULATE_RENAME)
                "forget-locations" -> remove(Contract.KEY_LOCATIONS)
                else -> AppLog.warn("debug: unknown command $command")
            }
        }
    }

    private fun saveAndRequestReport(feature: Feature, on: Boolean) {
        val nonce = newNonce()
        val write = Write.Flag(feature.key, on)
        edit({ it.with(write) }, { if (started) awaitReport(nonce) }) {
            put(write)
            putString(Contract.KEY_REPORT_REQUEST, nonce)
        }
    }

    private fun saveIntSetting(setting: IntSetting, value: Int) {
        save(Write.Number(setting.key, value)) {
            if (setting === Appearance.SETTINGS_STYLE && SettingsStyle.of(value) == SettingsStyle.HOST && !openHostSettings()) {
                Toast.makeText(this, R.string.settings_style_host_applies, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** Swaps this page for the in-host one when Bilibili opened it and the in-host page is live. */
    private fun openHostSettings(): Boolean {
        if (entry != AppEntry.SETTINGS) return false
        if (report?.diagnostics?.points?.any { it.id == SettingsPoints.CARRIER_CREATE.id && it.status.isInstalled } != true) return false
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, SettingsPoints.HOST_SETTINGS_LINK.toUri()).setPackage(Contract.HOST_PACKAGE))
            finish()
            true
        } catch (t: Throwable) {
            AppLog.warn("could not open in-host settings", t)
            false
        }
    }

    private fun saveLinesSetting(setting: LinesSetting, text: String) {
        save(Write.Text(setting.key, text))
    }

    private fun saveTextSetting(setting: TextSetting, text: String) {
        save(Write.Text(setting.key, text))
    }

    private fun saveMultiChoiceSetting(setting: MultiChoiceSetting, text: String) {
        save(Write.Text(setting.key, text))
    }

    private fun saveModesSetting(setting: ModesSetting, text: String) {
        save(Write.Text(setting.key, text))
    }

    private fun saveBoolSetting(setting: BoolSetting, on: Boolean) {
        save(Write.Flag(setting.key, on))
    }

    private fun saveAccountSetting(setting: AccountSetting, privateId: String, onlyIfUnset: Boolean, done: (PutResult) -> Unit) =
        inBackground({ put(Features.all, setting.key, privateId, onlyIfUnset, ConfigChannel::prefs) }) { result ->
            if (!result.saved && result.kept == null) saveFailed(result, setting = !onlyIfUnset)
            refreshLink()
            done(result)
        }

    private fun saveVisualSetting(setting: VisualSetting, text: String) {
        save(Write.Text(setting.key, text))
    }

    private fun setSimulatedRename(pointId: String, on: Boolean) {
        val current = (link as? Link.Connected)?.simulatedRename.orEmpty()
        val next = if (on) current + pointId else current - pointId
        edit({ it.copy(simulatedRename = next) }) { putStringSet(Contract.KEY_SIMULATE_RENAME, next) }
    }

    private fun save(write: Write, saved: () -> Unit = {}) = edit({ it.with(write) }, saved) { put(write) }

    /**
     * Shows [shown] at once, as the next tap builds on what the page shows, and saves [change]. Then runs [saved], or says
     * why the framework refused and shows what is stored.
     */
    private fun edit(
        shown: (Link.Connected) -> Link.Connected = { it },
        saved: () -> Unit = {},
        change: SharedPreferences.Editor.() -> Unit,
    ) {
        (link as? Link.Connected)?.let { link = shown(it) }
        unanswered++
        inBackground({ store(change = change) }) { result ->
            unanswered--
            refreshLink()
            if (result.saved) saved() else saveFailed(result)
        }
    }

    private fun store(
        save: (SharedPreferences, SharedPreferences.Editor.() -> Unit) -> PutResult = SharedPreferences::save,
        change: SharedPreferences.Editor.() -> Unit,
    ): PutResult =
        ConfigChannel.prefs()?.let { save(it, change) } ?: PutResult(false, getString(R.string.framework_disconnected))

    private fun saveFailed(result: PutResult, setting: Boolean = true) {
        if (setting) failedEdits++
        AppLog.event(EventCode.CONFIG_NOT_SAVED)
        Toast.makeText(applicationContext, getString(R.string.save_failed, result.reason), Toast.LENGTH_LONG).show()
    }

    /** Runs [work] after the writes before it, even if this activity is gone by then, and hands its result to the main thread. */
    private fun <T> inBackground(work: () -> T, done: (T) -> Unit) = writer.execute {
        val result = work()
        main.post { done(result) }
    }

    private fun requestIfReady() {
        if (started && !requested && link is Link.Connected) requestReport()
    }

    private fun requestReport() {
        val nonce = newNonce()
        awaitReport(nonce)
        inBackground({ store { putString(Contract.KEY_REPORT_REQUEST, nonce) } }) { result -> if (!result.saved) notSent(nonce, result) }
    }

    /** Asks for what Bilibili has now, which starts no search and changes nothing there. */
    private fun requestSnapshot(nonce: String) =
        inBackground({ store { putString(Contract.KEY_SNAPSHOT_REQUEST, nonce) } }) { result -> if (!result.saved) notSent(nonce, result) }

    private fun notSent(nonce: String, result: PutResult) {
        AppLog.warn("report request not written: ${result.reason}", code = EventCode.REQUEST_NOT_WRITTEN)
        logExport.notSent(nonce)
    }

    private fun rescan() {
        val nonce = newNonce()
        awaitReport(nonce)
        inBackground({ store(LocationScan::forgetFailures) { putString(Contract.KEY_REPORT_REQUEST, nonce) } }) { result ->
            if (!result.saved) {
                notSent(nonce, result)
                saveFailed(result, setting = false)
            }
        }
    }

    /** Opens Bilibili with the request to restart, once the settings are written. The module in there does the rest, see HostRestart. */
    private fun restartHost() {
        val launcher = hostLaunchIntent(this)?.component ?: return
        val failures = failedEdits
        inBackground({}) {
            if (failedEdits != failures) return@inBackground
            try {
                if (!hostListens()) return@inBackground openHostInfo()
                startActivity(Intent.makeRestartActivityTask(launcher).putExtra(Contract.EXTRA_RESTART_REQUEST, SystemClock.elapsedRealtime()))
            } catch (_: PackageManager.NameNotFoundException) {
                Toast.makeText(applicationContext, R.string.home_host_missing, Toast.LENGTH_SHORT).show()
            } catch (t: Throwable) {
                AppLog.warn("could not open Bilibili", t)
                Toast.makeText(applicationContext, getString(R.string.restart_failed, t.javaClass.simpleName), Toast.LENGTH_LONG).show()
            }
        }
    }

    /** False when Bilibili may run without this module, or with one from before an update that cannot restart it yet. */
    private fun hostListens(): Boolean {
        val stopped = packageManager.getApplicationInfo(Contract.HOST_PACKAGE, 0).flags and ApplicationInfo.FLAG_STOPPED != 0
        return stopped || report?.let { it.canRestart || it.diagnostics.started != null && !it.predates(moduleUpdatedAt(this)) } == true
    }

    /** The system page where the user can end Bilibili, which only the system may do then. */
    private fun openHostInfo() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${Contract.HOST_PACKAGE}".toUri()))
        } catch (t: Throwable) {
            AppLog.warn("could not open the system page of Bilibili", t)
        }
        Toast.makeText(applicationContext, R.string.restart_by_hand, Toast.LENGTH_LONG).show()
    }

    /** A page opened from the icon closes as the icon goes, by the system, so a toast has to say the rest. */
    private fun hideIcon(hidden: Boolean) {
        launcherIcon.hide(hidden)
        val text = when (launcherIcon.state) {
            IconState.SHOWN -> return
            IconState.HIDDEN -> R.string.hide_icon_done
            IconState.REPLACED -> R.string.hide_icon_replaced
        }
        Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show()
    }

    private fun newNonce() = UUID.randomUUID().toString()

    private fun awaitReport(nonce: String) {
        requested = true
        rescan = Rescan.Waiting(nonce)
        main.removeCallbacks(onTimeout)
        main.postDelayed(onTimeout, Rescan.TIMEOUT_MS)
    }

    private fun withdraw(request: String) =
        inBackground({ store { remove(request) } }) { result ->
            if (!result.saved) AppLog.warn("report request not withdrawn: ${result.reason}")
        }

    companion object {
        const val EXTRA_DEBUG = "bilienhancer.debug"

        /** All pages share the writer. Its replies reach the main thread in order, so a restart sees only failures since the tap. */
        private var failedEdits = 0

        /** One thread, so writes reach the framework in the order they were made. */
        private val writer = Executors.newSingleThreadExecutor { task -> Thread(task, "BiliEnhancer-config").apply { isDaemon = true } }
    }
}
