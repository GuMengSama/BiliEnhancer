package io.github.bilipure.app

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.bilipure.R
import io.github.bilipure.core.Contract
import io.github.bilipure.core.Feature
import io.github.bilipure.core.Features
import java.util.UUID

class SettingsActivity : ComponentActivity() {
    private val main = Handler(Looper.getMainLooper())
    private var link by mutableStateOf(readLink())
    private var report by mutableStateOf<StoredReport?>(null)
    private var rescan by mutableStateOf<Rescan>(Rescan.Idle)
    private val uiPrefs by lazy { getSharedPreferences(StatusStyle.PREFS, MODE_PRIVATE) }
    private var statusStyle by mutableStateOf(StatusStyle.GLOW)
    private var started = false
    private var requested = false

    private val onChannelChanged = {
        link = readLink()
        requestIfReady()
    }
    private val onReport = {
        report = ReportStore.read(this)
        rescan = rescan.answeredBy(report)
    }
    private val onTimeout = Runnable { rescan = rescan.timedOut() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        ConfigChannel.addListener(onChannelChanged)
        statusStyle = StatusStyle.read(uiPrefs)
        setContent {
            SettingsScreen(
                link = link,
                report = report,
                rescan = rescan,
                statusStyle = statusStyle,
                onToggle = ::saveAndRequestReport,
                onRescan = ::requestReport,
                onSimulateNotFound = ::setSimulatedNotFound,
                onStatusStyle = ::saveStatusStyle,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        started = true
        ConfigChannel.start(this)
        ReportStore.addListener(onReport)
        report = ReportStore.read(this)
        link = readLink()
        requestIfReady()
    }

    override fun onStop() {
        started = false
        requested = false
        main.removeCallbacks(onTimeout)
        ReportStore.removeListener(onReport)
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
        val simulatedNotFound = try {
            prefs.getStringSet(Contract.KEY_SIMULATE_NOT_FOUND, null).orEmpty().toSet()
        } catch (_: ClassCastException) {
            emptySet()
        }
        return Link.Connected(info, Features.all.associate { it.key to prefs.getBoolean(it.key, it.defaultOn) }, simulatedNotFound)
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

    private fun setSimulatedNotFound(pointId: String, on: Boolean) {
        val current = (link as? Link.Connected)?.simulatedNotFound.orEmpty()
        edit { it.putStringSet(Contract.KEY_SIMULATE_NOT_FOUND, if (on) current + pointId else current - pointId) }
        link = readLink()
    }

    private fun saveStatusStyle(style: StatusStyle) {
        StatusStyle.write(uiPrefs, style)
        statusStyle = style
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
}
