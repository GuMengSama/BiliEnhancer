package io.github.bilipure.app

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.bilipure.R
import io.github.bilipure.core.Contract
import io.github.bilipure.core.DiagnosticsCodec
import io.github.bilipure.core.Feature
import io.github.bilipure.core.Features

class SettingsActivity : ComponentActivity() {
    private var link by mutableStateOf(readLink())
    private val onChannelChanged = { link = readLink() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val report = readUntrustedReport()
        ConfigChannel.addListener(onChannelChanged)
        setContent { SettingsScreen(link, report) { feature, on -> save(feature, on) } }
    }

    override fun onStart() {
        super.onStart()
        ConfigChannel.start(this)
        link = readLink()
    }

    override fun onDestroy() {
        ConfigChannel.removeListener(onChannelChanged)
        super.onDestroy()
    }

    private fun readLink(): Link {
        val info = ConfigChannel.frameworkInfo() ?: return Link.Disconnected
        val prefs = ConfigChannel.prefs() ?: return Link.Disconnected
        return Link.Connected(info, Features.all.associate { it.key to prefs.getBoolean(it.key, it.defaultOn) })
    }

    private fun save(feature: Feature, on: Boolean) {
        try {
            val prefs = checkNotNull(ConfigChannel.prefs()) { getString(R.string.framework_disconnected) }
            prefs.edit().putBoolean(feature.key, on).apply()
        } catch (t: Throwable) {
            Toast.makeText(this, getString(R.string.save_failed, t.message ?: t.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
        link = readLink()
    }

    private fun readUntrustedReport(): Report = try {
        if (intent?.hasExtra(Contract.EXTRA_DIAGNOSTICS) != true) {
            Report.Absent
        } else {
            DiagnosticsCodec.decode(intent.getStringArrayListExtra(Contract.EXTRA_DIAGNOSTICS))?.let(Report::Shown) ?: Report.Invalid
        }
    } catch (_: Throwable) {
        Report.Invalid
    }
}
