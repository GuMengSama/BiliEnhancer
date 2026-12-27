package io.github.bilienhancer.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.withResumed
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.R
import io.github.bilienhancer.core.Apk
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Release
import io.github.bilienhancer.core.Spacing
import io.github.bilienhancer.net.ReleaseHttp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

sealed interface UpdateState {
    data object Unchecked : UpdateState
    data object Checking : UpdateState
    data object Latest : UpdateState
    data class Found(val release: Release) : UpdateState
    data class Failed(val reason: String) : UpdateState
}

/** How far the installation of a found release is. */
sealed interface InstallState {
    data object None : InstallState
    data class Running(val step: InstallStep) : InstallState
    data class Failed(val reason: String) : InstallState
}

/** Looks for a newer version of the module and installs it. A view model, so turning the screen neither asks again nor loses the answer. */
class Updates(
    private val prefs: SharedPreferences,
    private val installer: ApkInstaller,
    private val installed: String = BuildConfig.VERSION_NAME,
    private val fetch: () -> Release = ReleaseHttp::latest,
) : ViewModel() {
    var state by mutableStateOf<UpdateState>(UpdateState.Unchecked)
        private set

    /** Whether the dialog about the found release is up. Apart from [state], so the dialog keeps its text while it leaves. */
    var offering by mutableStateOf(false)
        private set

    var install by mutableStateOf<InstallState>(InstallState.None)
        private set

    private var installing: Job? = null

    /** Held until a cancelled installation is all gone, as its download can go on reading for a while. */
    private val oneInstall = Mutex()

    /** The system's page is opened once by itself. After that only the person's tap opens it again. */
    private var asked = false

    var automatic by mutableStateOf(prefs.getBoolean(KEY_AUTOMATIC, false))
        private set

    private var homeShown = false

    fun onHomeShown() {
        if (homeShown) return
        homeShown = true
        if (automatic) check()
    }

    fun changeAutomatic(on: Boolean) {
        automatic = on
        prefs.edit { putBoolean(KEY_AUTOMATIC, on) }
    }

    fun check() {
        if (state == UpdateState.Checking) return
        state = UpdateState.Checking
        viewModelScope.launch {
            state = try {
                val release = withContext(Dispatchers.IO) { fetch() }
                if (release.isNewerThan(installed)) UpdateState.Found(release) else UpdateState.Latest
            } catch (e: IOException) {
                Log.w(Contract.LOG_TAG, "update check failed", e)
                UpdateState.Failed(e.message ?: e.javaClass.simpleName)
            }
            offering = state is UpdateState.Found
        }
    }

    /** Shows the installation that is under way, or else asks GitHub. */
    fun onRowClick() {
        if (install == InstallState.None) check() else offering = true
    }

    fun install(apk: Apk) {
        if (install is InstallState.Running) return
        install = InstallState.Running(InstallStep.Downloading(0))
        asked = false
        installing = viewModelScope.launch {
            val end = try {
                oneInstall.withLock { installer.install(apk).collect { install = InstallState.Running(it) } }
                InstallState.None
            } catch (e: IOException) {
                Log.w(Contract.LOG_TAG, "update not installed", e)
                InstallState.Failed(e.message ?: e.javaClass.simpleName)
            }
            // A cancelled one can still fail by itself, and [install] may be about the next one by then.
            ensureActive()
            install = end
        }
    }

    /** The system's page did not open. */
    fun onAskFailed(reason: String) {
        installing?.cancel()
        install = InstallState.Failed(reason)
    }

    /** Whether this is the first call for the installation under way. */
    fun firstAsk(): Boolean = !asked.also { asked = true }

    /** Hides the dialog. An installation goes on without it. */
    fun dismiss() {
        offering = false
        if (install is InstallState.Failed) install = InstallState.None
    }

    fun cancel() {
        installing?.cancel()
        install = InstallState.None
        dismiss()
    }

    companion object {
        const val PREFS = "updates"
        private const val KEY_AUTOMATIC = "automatic"
    }
}

@Composable
internal fun UpdateRows(updates: Updates) {
    val accent = appearanceAccentColor()
    val badge = Modifier.padding(end = (Spacing.PART - MIUIX_START_GAP).dp)
    ArrowPreference(
        title = stringResource(R.string.update_check_title),
        summary = installSummary(updates.install) ?: when (val state = updates.state) {
            UpdateState.Unchecked -> stringResource(R.string.update_installed, BuildConfig.VERSION_NAME)
            UpdateState.Checking -> stringResource(R.string.update_checking)
            UpdateState.Latest -> stringResource(R.string.update_latest, BuildConfig.VERSION_NAME)
            is UpdateState.Found -> stringResource(R.string.update_found, state.release.version)
            is UpdateState.Failed -> stringResource(R.string.update_failed, state.reason)
        },
        startAction = { CategoryIconBadge(SettingsIcons.RotateCw, accent, badge) },
        onClick = updates::onRowClick,
    )
    SwitchPreference(
        checked = updates.automatic,
        onCheckedChange = updates::changeAutomatic,
        title = stringResource(R.string.update_automatic_title),
        summary = stringResource(R.string.update_automatic_summary),
        startAction = { CategoryIconBadge(SettingsIcons.Power, accent, badge) },
    )
}

@Composable
private fun installSummary(install: InstallState): String? = when (install) {
    InstallState.None -> null
    is InstallState.Running -> when (val step = install.step) {
        is InstallStep.Downloading -> stringResource(R.string.update_downloading, step.percent)
        is InstallStep.Confirm -> stringResource(R.string.update_unconfirmed)
    }
    is InstallState.Failed -> stringResource(R.string.update_install_failed, install.reason)
}

/** Belongs outside a lazy list, as [ImportDialog] does. */
@Composable
internal fun UpdateDialog(updates: Updates) {
    val context = LocalContext.current
    val release = (updates.state as? UpdateState.Found)?.release
    val install = updates.install
    val confirm = (install as? InstallState.Running)?.step as? InstallStep.Confirm
    val noInstaller = stringResource(R.string.update_no_installer)
    val ask = { intent: Intent ->
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w(Contract.LOG_TAG, "no page to confirm the update", e)
            updates.onAskFailed(noInstaller)
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (confirm != null) {
        // The system drops a page opened from the background, so it waits for the person to come back.
        LaunchedEffect(confirm) { lifecycle.withResumed { if (updates.firstAsk()) ask(confirm.ask) } }
    }
    OverlayDialog(
        show = updates.offering && release != null,
        title = release?.let { stringResource(R.string.update_found, it.version) },
        onDismissRequest = updates::dismiss,
    ) {
        if (release == null) return@OverlayDialog
        Column {
            Text(
                release.notes,
                Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                fontSize = 14.sp,
                lineHeight = 21.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (install is InstallState.Failed) {
                Text(
                    stringResource(R.string.update_install_failed, install.reason),
                    Modifier.padding(top = Spacing.PART.dp),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.error,
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = Spacing.INSET.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.PART.dp)) {
                val browse = {
                    openUrl(context, release.apk?.url ?: release.page)
                    updates.dismiss()
                }
                if (install is InstallState.Failed) {
                    TextButton(stringResource(R.string.update_browser), browse, Modifier.weight(1f))
                } else {
                    TextButton(stringResource(R.string.cancel), updates::cancel, Modifier.weight(1f))
                }
                val apk = release.apk
                val downloading = (install as? InstallState.Running)?.step as? InstallStep.Downloading
                TextButton(
                    when {
                        apk == null -> stringResource(R.string.update_browser)
                        downloading != null -> stringResource(R.string.update_downloading, downloading.percent)
                        confirm != null -> stringResource(R.string.update_confirm)
                        install is InstallState.Failed -> stringResource(R.string.update_retry)
                        else -> stringResource(R.string.update_install)
                    },
                    {
                        when {
                            apk == null -> browse()
                            confirm != null -> ask(confirm.ask)
                            else -> updates.install(apk)
                        }
                    },
                    Modifier.weight(1f),
                    enabled = downloading == null,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}
