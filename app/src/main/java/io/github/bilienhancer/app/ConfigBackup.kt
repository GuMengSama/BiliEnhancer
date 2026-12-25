package io.github.bilienhancer.app

import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.BundleCompat
import androidx.lifecycle.lifecycleScope
import io.github.bilienhancer.R
import io.github.bilienhancer.core.ConfigFile
import io.github.bilienhancer.core.ConfigImport
import io.github.bilienhancer.core.ConfigRead
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Spacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate

/** A file read and waiting for the person to confirm. */
class PendingImport(val import: ConfigImport, stored: Map<String, *>) {
    val changes = import.changes(stored)
    val credentialServers = import.newCredentialServers(stored)
}

/** Exports the settings to a file the person picks and imports them back. Create it with the activity, which its pickers need. */
class ConfigBackup(private val activity: ComponentActivity, private val onImported: () -> Unit) {
    var pending by mutableStateOf<PendingImport?>(null)
        private set

    /** The document being asked about. It outlives the activity by its address only, because its content may hold server addresses. */
    private var source: Uri? = null

    private val create = activity.registerForActivityResult(CreateDocument("application/json")) { uri -> uri?.let(::write) }
    private val open = activity.registerForActivityResult(OpenDocument()) { uri -> uri?.let(::read) }

    fun export() = pick(R.string.export_failed) { create.launch("BiliEnhancer-${LocalDate.now()}.json") }

    /** Any type, because file managers often do not know a .json file as `application/json`. */
    fun import() = pick(R.string.import_failed) { open.launch(arrayOf("*/*")) }

    fun dismiss() {
        pending = null
        source = null
    }

    fun save(state: Bundle) = state.putParcelable(STATE_SOURCE, source)

    /** Reads the document again that was being asked about when the activity was recreated. */
    fun restore(state: Bundle?) {
        state?.let { BundleCompat.getParcelable(it, STATE_SOURCE, Uri::class.java) }?.let(::read)
    }

    /** Imports, or asks again when the account key would now reach a server the dialog did not name. */
    fun confirm() {
        val shown = pending ?: return
        val from = source
        dismiss()
        run(R.string.import_failed) {
            val changed = withContext(Dispatchers.IO) {
                val prefs = prefs()
                // Bilibili may have changed the settings while the dialog was up.
                val now = PendingImport(shown.import, prefs.all)
                if (!shown.credentialServers.containsAll(now.credentialServers)) return@withContext now
                val result = prefs.save { put(shown.import) }
                if (!result.saved) throw IOException(result.reason)
                null
            }
            if (changed != null) {
                pending = changed
                source = from
                return@run
            }
            onImported()
            toast(activity.getString(R.string.import_done))
        }
    }

    private fun write(uri: Uri) = run(R.string.export_failed) {
        withContext(Dispatchers.IO) {
            val text = ConfigFile.encode(Features.all, prefs().all)
            val out = activity.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("无法打开文件")
            out.use { it.write(text.toByteArray()) }
        }
        toast(activity.getString(R.string.export_done))
    }

    private fun read(uri: Uri) = run(R.string.import_failed) {
        source = uri
        val next = try {
            withContext(Dispatchers.IO) {
                val input = activity.contentResolver.openInputStream(uri) ?: throw IOException("无法打开文件")
                when (val read = ConfigFile.decode(Features.all, input.use(::readText))) {
                    is ConfigRead.Refused -> throw IOException(read.reason)
                    is ConfigRead.Read -> PendingImport(read.import, prefs().all)
                }
            }
        } catch (t: Throwable) {
            source = null
            throw t
        }
        if (next.changes == 0) source = null
        when {
            next.changes > 0 -> pending = next
            next.import.skipped > 0 -> toast(activity.getString(R.string.import_nothing, next.import.skipped))
            else -> toast(activity.getString(R.string.import_same))
        }
    }

    private fun readText(input: InputStream): String {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return bytes.toString("UTF-8")
            bytes.write(buffer, 0, count)
            if (bytes.size() > ConfigFile.MAX_BYTES) throw IOException("文件过大")
        }
    }

    /** Waits, because the picker may have outlived this process and the framework link with it. */
    private fun prefs() = ConfigChannel.awaitPrefs(activity, FRAMEWORK_WAIT_MS)
        ?: throw IOException(activity.getString(R.string.framework_disconnected))

    private fun pick(failure: Int, launch: () -> Unit) {
        try {
            launch()
        } catch (_: ActivityNotFoundException) {
            toast(activity.getString(failure, activity.getString(R.string.no_file_picker)))
        }
    }

    private fun run(failure: Int, work: suspend () -> Unit) {
        activity.lifecycleScope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(Contract.LOG_TAG, "config backup failed", t)
                toast(activity.getString(failure, t.message ?: t.javaClass.simpleName))
            }
        }
    }

    private fun toast(text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val FRAMEWORK_WAIT_MS = 5000L
        const val STATE_SOURCE = "bilienhancer.import"
    }
}

@Composable
internal fun BackupCard(backup: ConfigBackup, enabled: Boolean) {
    val accent = appearanceAccentColor()
    val badge = Modifier.padding(end = (Spacing.PART - MIUIX_START_GAP).dp)
    Card(Modifier.padding(horizontal = Spacing.GUTTER.dp)) {
        ArrowPreference(
            title = stringResource(R.string.export_title),
            summary = stringResource(R.string.export_summary),
            startAction = { CategoryIconBadge(SettingsIcons.Upload, accent, badge) },
            enabled = enabled,
            onClick = backup::export,
        )
        ArrowPreference(
            title = stringResource(R.string.import_title),
            startAction = { CategoryIconBadge(SettingsIcons.Download, accent, badge) },
            enabled = enabled,
            onClick = backup::import,
        )
    }
}

/** Belongs outside a lazy list: rotation can scroll the item that would hold it off the screen, and the dialog with it. */
@Composable
internal fun ImportDialog(backup: ConfigBackup) {
    val pending = backup.pending
    OverlayDialog(
        show = pending != null,
        title = stringResource(R.string.import_confirm_title),
        summary = pending?.let { confirmText(it) },
        onDismissRequest = backup::dismiss,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.PART.dp)) {
            TextButton(stringResource(R.string.cancel), backup::dismiss, Modifier.weight(1f))
            TextButton(stringResource(R.string.import_action), backup::confirm, Modifier.weight(1f), colors = ButtonDefaults.textButtonColorsPrimary())
        }
    }
}

@Composable
private fun confirmText(pending: PendingImport): String = listOfNotNull(
    stringResource(R.string.import_confirm_changes, pending.changes),
    pending.import.skipped.takeIf { it > 0 }?.let { stringResource(R.string.import_confirm_skipped, it) },
    pending.credentialServers.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.import_confirm_credential, it.joinToString("\n")) },
).joinToString("\n\n")
