package io.github.bilienhancer.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Process
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.bilienhancer.R
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Spacing
import top.yukonga.miuix.kmp.preference.SwitchPreference

enum class IconState {
    SHOWN,
    HIDDEN,

    /** Hidden, but the system shows one of its own in its place, which opens the system page of the app. */
    REPLACED,
}

/** The module's icon among the apps. The system keeps whether it is hidden, also over an update. */
class LauncherIcon(private val context: Context) {
    private val alias = ComponentName(context, Contract.LAUNCHER_ALIAS)

    var state by mutableStateOf(read())
        private set

    fun refresh() {
        state = read()
    }

    fun hide(hidden: Boolean) {
        val setting = if (hidden) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        context.packageManager.setComponentEnabledSetting(alias, setting, PackageManager.DONT_KILL_APP)
        refresh()
    }

    private fun read(): IconState = when {
        context.packageManager.getComponentEnabledSetting(alias) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> IconState.SHOWN
        systemShowsOne() -> IconState.REPLACED
        else -> IconState.HIDDEN
    }

    /** Only picks the hint, so a system that refuses to answer must not keep the page from opening: it is the way to get the icon back. */
    private fun systemShowsOne(): Boolean = try {
        context.getSystemService(LauncherApps::class.java).getActivityList(context.packageName, Process.myUserHandle()).isNotEmpty()
    } catch (e: RuntimeException) {
        AppLog.warn("could not ask for the launcher entries", e)
        false
    }
}

@Composable
internal fun HideIconPreference(state: IconState, onHide: (Boolean) -> Unit) {
    SwitchPreference(
        checked = state != IconState.SHOWN,
        onCheckedChange = onHide,
        title = stringResource(R.string.hide_icon_title),
        summary = stringResource(if (state == IconState.REPLACED) R.string.hide_icon_replaced else R.string.hide_icon_summary),
        startAction = { CategoryIconBadge(SettingsIcons.EyeOff, appearanceAccentColor(), Modifier.padding(end = (Spacing.PART - MIUIX_START_GAP).dp)) },
    )
}
