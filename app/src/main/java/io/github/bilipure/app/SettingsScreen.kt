package io.github.bilipure.app

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.bilipure.BuildConfig
import io.github.bilipure.R
import io.github.bilipure.core.Category
import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.Feature
import io.github.bilipure.core.Features
import io.github.bilipure.core.PointStatus
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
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

    /** [faults] are the hook point ids the debug switches have the host report as not found. */
    data class Connected(val info: FrameworkInfo, val on: Map<String, Boolean>, val faults: Set<String> = emptySet()) : Link {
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
    onFault: (pointId: String, on: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val diagnostics = report?.diagnostics
    val featureStatuses = remember(report) { diagnostics?.features.orEmpty().associate { it.key to it.status } }
    // Stable, so the points that did not get installed come first and the rest keep the host's order.
    val points = remember(report) { diagnostics?.points.orEmpty().sortedBy { it.status == PointStatus.Installed } }
    val name = stringResource(R.string.app_name)
    MiuixTheme(controller = remember { ThemeController(ColorSchemeMode.System) }) {
        val scroll = MiuixScrollBehavior()
        Scaffold(topBar = { TopAppBar(title = name, largeTitle = name, scrollBehavior = scroll) }) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().overScrollVertical().nestedScroll(scroll.nestedScrollConnection),
                contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            ) {
                item { StatusCard(link) }
                item { SmallTitle(stringResource(R.string.hooks_title)) }
                item {
                    Card(Modifier.padding(horizontal = 12.dp)) {
                        BasicComponent(
                            title = diagnostics?.let { DiagnosticsText.summary(context, it) } ?: stringResource(R.string.hooks_none),
                            summary = listOfNotNull(report?.let { DiagnosticsText.updated(context, it.receivedAt) }, DiagnosticsText.rescan(context, rescan))
                                .joinToString("\n").ifEmpty { null },
                        )
                        BasicComponent(
                            title = stringResource(R.string.rescan_action),
                            onClick = onRescan,
                            enabled = link is Link.Connected,
                        )
                    }
                }
                if (points.isNotEmpty()) {
                    item {
                        Card(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                            for (point in points) {
                                BasicComponent(title = DiagnosticsText.pointName(context, point.id), summary = DiagnosticsText.pointRow(context, point))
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
                            val faults = (link as? Link.Connected)?.faults.orEmpty()
                            for (point in points) {
                                SwitchPreference(
                                    checked = point.id in faults,
                                    onCheckedChange = { onFault(point.id, it) },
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

@Composable
private fun StatusCard(link: Link) {
    val (title, hint) = when (link) {
        is Link.Connected -> stringResource(R.string.framework_connected, link.info.name, link.info.version, link.info.api) to
            stringResource(R.string.framework_connected_hint)
        Link.Disconnected -> stringResource(R.string.framework_disconnected) to stringResource(R.string.framework_disconnected_hint)
    }
    Card(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) { BasicComponent(title = title, summary = hint) }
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
