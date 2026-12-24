package io.github.bilienhancer.app

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.R
import io.github.bilienhancer.core.AccountSetting
import io.github.bilienhancer.core.AppEntry
import io.github.bilienhancer.core.Appearance
import io.github.bilienhancer.core.BoolSetting
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.IntSetting
import io.github.bilienhancer.core.LinesSetting
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.ModesSetting
import io.github.bilienhancer.core.MultiChoiceSetting
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.SettingsStyle
import io.github.bilienhancer.core.SponsorContributor
import io.github.bilienhancer.core.TextSetting
import io.github.bilienhancer.core.VisualSetting
import io.github.bilienhancer.core.isInstalled
import java.util.UUID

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

    private val backup = ConfigBackup(this) {
        link = readLink()
        requestReport()
    }

    private val onChannelChanged = {
        link = readLink()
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
        debugCommands = debugCommandsOf(intent)
        entry = AppEntry.of(intent.getStringExtra(Contract.EXTRA_ENTRY))
        report = ReportStore.read(this)
        mineSnapshot = MineSnapshotStore.read(this)
        ConfigChannel.addListener(onChannelChanged)
        setContent {
            SettingsScreen(
                link = link,
                report = report,
                rescan = rescan,
                backup = backup,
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
                onRescan = ::requestReport,
                onSimulateRename = ::setSimulatedRename,
                onExit = ::finish,
            )
        }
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
        link = readLink()
        runDebugCommands()
        requestIfReady()
    }

    override fun onStop() {
        started = false
        requested = false
        main.removeCallbacks(onTimeout)
        ReportStore.removeListener(onReport)
        MineSnapshotStore.removeListener(onMineSnapshot)
        withdrawRequest()
        rescan = Rescan.Idle
        super.onStop()
    }

    override fun onDestroy() {
        ConfigChannel.removeListener(onChannelChanged)
        super.onDestroy()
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
        return Link.Connected(info, Features.all.associate { it.key to prefs.getBoolean(it.key, it.defaultOn) }, simulatedRename, values, texts, bools)
    }

    private fun storedValue(prefs: SharedPreferences, setting: IntSetting): Int =
        try {
            prefs.getInt(setting.key, setting.default).takeIf { it in setting.values } ?: setting.default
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
        val written = edit { prefs ->
            for (command in commands) when (command) {
                "simulate-all" -> prefs.putStringSet(Contract.KEY_SIMULATE_RENAME, Fingerprints.all.keys.toSet())
                "simulate-none" -> prefs.remove(Contract.KEY_SIMULATE_RENAME)
                "forget-locations" -> prefs.remove(Contract.KEY_LOCATIONS)
                else -> Log.w(Contract.LOG_TAG, "debug: unknown command $command")
            }
        }
        if (written) Log.i(Contract.LOG_TAG, "debug: ${commands.joinToString(",")} done")
        link = readLink()
    }

    private fun saveAndRequestReport(feature: Feature, on: Boolean) {
        val nonce = newNonce()
        val written = edit {
            it.putBoolean(feature.key, on)
            it.putString(Contract.KEY_REPORT_REQUEST, nonce)
        }
        if (written) awaitReport(nonce)
        link = readLink()
    }

    private fun saveIntSetting(setting: IntSetting, value: Int) {
        val saved = edit { it.putInt(setting.key, value) }
        link = readLink()
        if (saved && setting === Appearance.SETTINGS_STYLE && SettingsStyle.of(value) == SettingsStyle.HOST && !openHostSettings()) {
            Toast.makeText(this, R.string.settings_style_host_applies, Toast.LENGTH_SHORT).show()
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
            Log.w(Contract.LOG_TAG, "could not open in-host settings", t)
            false
        }
    }

    private fun saveLinesSetting(setting: LinesSetting, text: String) {
        edit { it.putString(setting.key, text) }
        link = readLink()
    }

    private fun saveTextSetting(setting: TextSetting, text: String) {
        edit { it.putString(setting.key, text) }
        link = readLink()
    }

    private fun saveMultiChoiceSetting(setting: MultiChoiceSetting, text: String) {
        edit { it.putString(setting.key, text) }
        link = readLink()
    }

    private fun saveModesSetting(setting: ModesSetting, text: String) {
        edit { it.putString(setting.key, text) }
        link = readLink()
    }

    private fun saveBoolSetting(setting: BoolSetting, on: Boolean) {
        edit { it.putBoolean(setting.key, on) }
        link = readLink()
    }

    private fun saveAccountSetting(setting: AccountSetting, privateId: String): Boolean {
        val trimmed = privateId.trim()
        if (!SponsorContributor.isStorableUserId(trimmed)) return false
        val saved = edit { it.putString(setting.key, trimmed) }
        link = readLink()
        return saved
    }

    private fun saveVisualSetting(setting: VisualSetting, text: String) {
        edit { it.putString(setting.key, text) }
        link = readLink()
    }

    private fun setSimulatedRename(pointId: String, on: Boolean) {
        val current = (link as? Link.Connected)?.simulatedRename.orEmpty()
        edit { it.putStringSet(Contract.KEY_SIMULATE_RENAME, if (on) current + pointId else current - pointId) }
        link = readLink()
    }

    private fun edit(change: (SharedPreferences.Editor) -> Unit): Boolean {
        try {
            val prefs = checkNotNull(ConfigChannel.prefs()) { getString(R.string.framework_disconnected) }
            prefs.edit().also(change).apply()
            return true
        } catch (t: Throwable) {
            Toast.makeText(this, getString(R.string.save_failed, t.message ?: t.javaClass.simpleName), Toast.LENGTH_LONG).show()
            return false
        }
    }

    private fun requestIfReady() {
        if (started && !requested && link is Link.Connected) requestReport()
    }

    private fun requestReport() {
        val prefs = ConfigChannel.prefs() ?: return
        val nonce = newNonce()
        try {
            prefs.edit().putString(Contract.KEY_REPORT_REQUEST, nonce).apply()
        } catch (t: Throwable) {
            Log.w(Contract.LOG_TAG, "report request not written", t)
            return
        }
        awaitReport(nonce)
    }

    private fun newNonce() = UUID.randomUUID().toString()

    private fun awaitReport(nonce: String) {
        requested = true
        rescan = Rescan.Waiting(nonce)
        main.removeCallbacks(onTimeout)
        main.postDelayed(onTimeout, Rescan.TIMEOUT_MS)
    }

    private fun withdrawRequest() {
        try {
            ConfigChannel.prefs()?.edit()?.remove(Contract.KEY_REPORT_REQUEST)?.apply()
        } catch (t: Throwable) {
            Log.w(Contract.LOG_TAG, "report request not withdrawn", t)
        }
    }

    companion object {
        const val EXTRA_DEBUG = "bilienhancer.debug"
    }
}
