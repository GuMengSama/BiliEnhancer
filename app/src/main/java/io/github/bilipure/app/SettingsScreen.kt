package io.github.bilipure.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bilipure.BuildConfig
import io.github.bilipure.R
import io.github.bilipure.core.Category
import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.Feature
import io.github.bilipure.core.Features
import io.github.bilipure.core.PointStatus
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.utils.overScrollVertical

sealed interface Link {
    fun isOn(feature: Feature): Boolean

    data object Disconnected : Link {
        override fun isOn(feature: Feature) = feature.defaultOn
    }

    data class Connected(val info: FrameworkInfo, val on: Map<String, Boolean>, val simulatedNotFound: Set<String> = emptySet()) : Link {
        override fun isOn(feature: Feature) = on[feature.key] ?: feature.defaultOn
    }
}

@Composable
fun SettingsScreen(
    link: Link,
    report: StoredReport?,
    rescan: Rescan,
    onToggle: (Feature, Boolean) -> Unit,
    onRescan: () -> Unit,
    onSimulateNotFound: (pointId: String, on: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val diagnostics = report?.diagnostics
    val featureStatuses = remember(report) { diagnostics?.features.orEmpty().associate { it.key to it.status } }
    val points = remember(report) {
        val (installed, notInstalled) = diagnostics?.points.orEmpty().partition { it.status == PointStatus.Installed }
        notInstalled + installed
    }
    val name = stringResource(R.string.app_name)
    MiuixTheme(controller = remember { ThemeController(ColorSchemeMode.System) }) {
        val scroll = MiuixScrollBehavior()
        Scaffold(topBar = { TopAppBar(title = name, largeTitle = name, scrollBehavior = scroll) }) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().overScrollVertical().nestedScroll(scroll.nestedScrollConnection),
                contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            ) {
                item { StatusCard(ModuleState.of(link, diagnostics)) }
                item { InfoCard(link, diagnostics) }
                item { SmallTitle(stringResource(R.string.hooks_title)) }
                item {
                    Card(Modifier.padding(horizontal = 12.dp)) {
                        BasicComponent(
                            title = stringResource(R.string.rescan_action),
                            summary = listOfNotNull(report?.let { DiagnosticsText.updated(context, it.receivedAt) }, DiagnosticsText.rescan(context, rescan))
                                .joinToString("\n").ifEmpty { null },
                            onClick = onRescan,
                            enabled = link is Link.Connected,
                        )
                    }
                }
                if (points.isNotEmpty()) {
                    item {
                        Card(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                            for (point in points) {
                                BasicComponent(
                                    title = DiagnosticsText.pointName(context, point.id),
                                    summary = DiagnosticsText.pointRow(context, point),
                                    startAction = { StatusDot(point.status.tone().color()) },
                                )
                            }
                        }
                    }
                }
                for (category in Category.entries) {
                    val features = Features.all.filter { it.category == category }
                    if (features.isEmpty()) continue
                    item { SmallTitle(stringResource(categoryTitle(category))) }
                    item {
                        Card(Modifier.padding(horizontal = 12.dp)) {
                            for (feature in features) {
                                val status = featureStatuses[feature.key]?.let { DiagnosticsText.feature(context, it) }
                                SwitchPreference(
                                    checked = link.isOn(feature),
                                    onCheckedChange = { onToggle(feature, it) },
                                    title = feature.title,
                                    summary = if (status == null) feature.summary else "${feature.summary}\n$status",
                                    enabled = link is Link.Connected,
                                )
                            }
                        }
                    }
                }
                if (diagnostics != null) {
                    item { SmallTitle(stringResource(R.string.diag_title)) }
                    item { DiagnosticsCard(diagnostics) }
                }
                if (BuildConfig.DEBUG && points.isNotEmpty()) {
                    item { SmallTitle(stringResource(R.string.debug_title)) }
                    item {
                        Card(Modifier.padding(horizontal = 12.dp)) {
                            val simulatedNotFound = (link as? Link.Connected)?.simulatedNotFound.orEmpty()
                            for (point in points) {
                                SwitchPreference(
                                    checked = point.id in simulatedNotFound,
                                    onCheckedChange = { onSimulateNotFound(point.id, it) },
                                    title = stringResource(R.string.debug_simulate, DiagnosticsText.pointName(context, point.id)),
                                    enabled = link is Link.Connected,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class Tone { Info, Good, Warn, Bad }

@Composable
private fun Tone.color(): Color {
    val dark = isSystemInDarkTheme()
    return when (this) {
        Tone.Info -> MiuixTheme.colorScheme.primary
        Tone.Good -> if (dark) Color(0xFF3ED598) else Color(0xFF1FA463)
        Tone.Warn -> if (dark) Color(0xFFFFB540) else Color(0xFFE8920C)
        Tone.Bad -> MiuixTheme.colorScheme.error
    }
}

private fun PointStatus.tone() = when (this) {
    PointStatus.Installed -> Tone.Good
    is PointStatus.NotFound -> Tone.Warn
    is PointStatus.InstallFailed -> Tone.Bad
    PointStatus.Pending -> Tone.Info
}

private class StatusLook(val tone: Tone, val title: String, val summary: String, val icon: ImageVector, val progress: Float)

@Composable
private fun StatusCard(state: ModuleState) {
    val look = when (state) {
        ModuleState.Inactive -> StatusLook(
            Tone.Bad, stringResource(R.string.state_inactive), stringResource(R.string.framework_disconnected_hint), Icons.Rounded.Close, 0f,
        )
        ModuleState.Waiting -> StatusLook(
            Tone.Info, stringResource(R.string.state_waiting), stringResource(R.string.state_waiting_hint), Icons.Rounded.Refresh, 0f,
        )
        is ModuleState.Working -> StatusLook(
            Tone.Good, stringResource(R.string.state_working), stringResource(R.string.hooks_all_installed, state.points), Icons.Rounded.Check, 1f,
        )
        is ModuleState.Degraded -> StatusLook(
            Tone.Warn,
            stringResource(R.string.state_degraded),
            stringResource(R.string.hooks_some_missing, state.missing, state.points),
            Icons.Rounded.Warning,
            (state.points - state.missing) / state.points.toFloat(),
        )
    }
    val accent by animateColorAsState(look.tone.color(), tween(400))
    val sweep by animateFloatAsState(look.progress, tween(600))
    val container = accent.copy(alpha = if (isSystemInDarkTheme()) 0.16f else 0.12f).compositeOver(MiuixTheme.colorScheme.surfaceContainer)
    Card(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), colors = CardDefaults.defaultColors(color = container)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(look.title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
                Text(look.summary, Modifier.padding(top = 6.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            StatusRing(sweep, accent, look.icon, Modifier.padding(start = 16.dp))
        }
    }
}

@Composable
private fun StatusRing(progress: Float, color: Color, icon: ImageVector, modifier: Modifier = Modifier) {
    Box(
        modifier.size(76.dp).drawBehind {
            val stroke = 6.dp.toPx()
            val arc = Size(size.width - stroke, size.height - stroke)
            val inset = Offset(stroke / 2, stroke / 2)
            drawArc(color.copy(alpha = 0.18f), 0f, 360f, false, inset, arc, style = Stroke(stroke))
            if (progress > 0f) drawArc(color, -90f, 360f * progress, false, inset, arc, style = Stroke(stroke, cap = StrokeCap.Round))
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(34.dp), tint = color)
    }
}

@Composable
private fun StatusDot(color: Color) {
    Box(Modifier.padding(end = 4.dp).size(10.dp).background(color, CircleShape))
}

@Composable
private fun InfoCard(link: Link, diagnostics: Diagnostics?) {
    Card(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
        InfoRow(Icons.Rounded.Info, stringResource(R.string.info_module), "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        InfoRow(
            Icons.Rounded.Build,
            stringResource(R.string.info_framework),
            when (link) {
                is Link.Connected -> stringResource(R.string.framework_version, link.info.name, link.info.version, link.info.api) +
                    "\n" + stringResource(R.string.framework_connected_hint)
                Link.Disconnected -> stringResource(R.string.info_not_connected)
            },
        )
        InfoRow(
            Icons.Rounded.PlayArrow,
            stringResource(R.string.bilibili),
            if (diagnostics == null) stringResource(R.string.info_no_report) else diagnostics.host ?: stringResource(R.string.info_host_unknown),
        )
    }
}

@Composable
private fun InfoRow(icon: ImageVector, title: String, summary: String) {
    BasicComponent(
        title = title,
        summary = summary,
        startAction = { Icon(icon, contentDescription = null, Modifier.padding(end = 12.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions) },
    )
}

@Composable
private fun DiagnosticsCard(d: Diagnostics) {
    Card(Modifier.padding(horizontal = 12.dp)) {
        BasicComponent(title = stringResource(R.string.diag_process, d.process))
        BasicComponent(title = stringResource(R.string.diag_config, d.config))
    }
}

private fun categoryTitle(category: Category) = when (category) {
    Category.AD -> R.string.category_ad
    Category.BLOAT -> R.string.category_bloat
    Category.POPUP -> R.string.category_popup
    Category.MISC -> R.string.category_misc
}
