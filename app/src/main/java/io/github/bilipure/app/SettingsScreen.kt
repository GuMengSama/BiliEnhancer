package io.github.bilipure.app

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.bilipure.R
import io.github.bilipure.core.Category
import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.Feature
import io.github.bilipure.core.Features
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

    data class Connected(val info: FrameworkInfo, val on: Map<String, Boolean>) : Link {
        override fun isOn(feature: Feature) = on[feature.key] ?: feature.defaultOn
    }
}

sealed interface Report {
    data object Absent : Report
    data object Invalid : Report
    data class Shown(val diagnostics: Diagnostics) : Report
}

@Composable
fun SettingsScreen(link: Link, report: Report, onToggle: (Feature, Boolean) -> Unit) {
    val context = LocalContext.current
    val statuses = remember(report) {
        (report as? Report.Shown)?.diagnostics?.features.orEmpty().associate { it.key to it.status }
    }
    val name = stringResource(R.string.app_name)
    MiuixTheme(controller = remember { ThemeController(ColorSchemeMode.System) }) {
        val scroll = MiuixScrollBehavior()
        Scaffold(topBar = { TopAppBar(title = name, largeTitle = name, scrollBehavior = scroll) }) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().overScrollVertical().nestedScroll(scroll.nestedScrollConnection),
                contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            ) {
                item { StatusCard(link) }
                for (category in Category.entries) {
                    val features = Features.all.filter { it.category == category }
                    if (features.isEmpty()) continue
                    item { SmallTitle(stringResource(categoryTitle(category))) }
                    item {
                        Card(Modifier.padding(horizontal = 12.dp)) {
                            for (feature in features) {
                                val status = statuses[feature.key]?.let { DiagnosticsText.feature(context, it) }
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
                when (report) {
                    Report.Absent -> Unit
                    Report.Invalid -> diagnosticsSection { BasicComponent(title = stringResource(R.string.diag_invalid)) }
                    is Report.Shown -> diagnosticsSection { DiagnosticsRows(report.diagnostics) }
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

private fun LazyListScope.diagnosticsSection(rows: @Composable ColumnScope.() -> Unit) {
    item { SmallTitle(stringResource(R.string.diag_title)) }
    item { Card(Modifier.padding(horizontal = 12.dp), content = rows) }
}

@Composable
private fun DiagnosticsRows(d: Diagnostics) {
    val context = LocalContext.current
    BasicComponent(title = stringResource(R.string.diag_process, d.process))
    BasicComponent(title = stringResource(R.string.diag_config, d.config))
    for (adapter in d.adapters) {
        BasicComponent(title = adapterName(adapter.id), summary = DiagnosticsText.adapter(context, adapter))
    }
}

@Composable
private fun adapterName(id: String) = when (id) {
    "moss" -> stringResource(R.string.adapter_moss)
    "rest" -> stringResource(R.string.adapter_rest)
    "kotlinx" -> stringResource(R.string.adapter_kotlinx)
    "method" -> stringResource(R.string.adapter_method)
    else -> id
}

private fun categoryTitle(category: Category) = when (category) {
    Category.AD -> R.string.category_ad
    Category.BLOAT -> R.string.category_bloat
    Category.POPUP -> R.string.category_popup
    Category.MISC -> R.string.category_misc
}
