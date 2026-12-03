package io.github.bilipure.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bilipure.BuildConfig
import io.github.bilipure.R
import io.github.bilipure.core.Category
import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.Feature
import io.github.bilipure.core.Features
import io.github.bilipure.core.HookStatus
import io.github.bilipure.core.PointReport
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
    statusStyle: StatusStyle,
    onToggle: (Feature, Boolean) -> Unit,
    onRescan: () -> Unit,
    onSimulateNotFound: (pointId: String, on: Boolean) -> Unit,
    onStatusStyle: (StatusStyle) -> Unit,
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
                item {
                    val state = ModuleState.of(link, diagnostics)
                    when (statusStyle) {
                        StatusStyle.GLOW -> GlowStatus(state, link, diagnostics)
                        StatusStyle.BENTO -> BentoStatus(state, link, diagnostics)
                    }
                }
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
                item { SmallTitle(stringResource(R.string.appearance_title)) }
                item {
                    Card(Modifier.padding(horizontal = 12.dp)) {
                        SwitchPreference(
                            checked = statusStyle == StatusStyle.BENTO,
                            onCheckedChange = { onStatusStyle(if (it) StatusStyle.BENTO else StatusStyle.GLOW) },
                            title = stringResource(R.string.status_layout_title),
                            summary = stringResource(R.string.status_layout_summary),
                        )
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

@Composable
private fun Tone.secondColor(): Color {
    val dark = isSystemInDarkTheme()
    return when (this) {
        Tone.Info -> if (dark) Color(0xFF7B87FF) else Color(0xFF5B6CF0)
        Tone.Good -> if (dark) Color(0xFF2EC4B6) else Color(0xFF0EA5A0)
        Tone.Warn -> if (dark) Color(0xFFF97316) else Color(0xFFE8590C)
        Tone.Bad -> if (dark) Color(0xFFF43F75) else Color(0xFFD92D6B)
    }
}

private fun PointStatus.tone() = when (this) {
    PointStatus.Installed -> Tone.Good
    is PointStatus.NotFound -> Tone.Warn
    is PointStatus.InstallFailed -> Tone.Bad
    PointStatus.Pending -> Tone.Info
}

private class StatusLook(val tone: Tone, val title: String, val summary: String, val icon: ImageVector, val brief: String = summary)

@Composable
private fun ModuleState.look(): StatusLook = when (this) {
    ModuleState.Inactive -> StatusLook(
        Tone.Bad,
        stringResource(R.string.state_inactive),
        stringResource(R.string.framework_disconnected_hint),
        Icons.Rounded.Close,
        stringResource(R.string.bento_inactive),
    )
    ModuleState.Waiting -> StatusLook(
        Tone.Info,
        stringResource(R.string.state_waiting),
        stringResource(R.string.state_waiting_hint),
        Icons.Rounded.Refresh,
        stringResource(R.string.bento_waiting),
    )
    is ModuleState.Working -> StatusLook(
        Tone.Good, stringResource(R.string.state_working), stringResource(R.string.hooks_all_installed, points), Icons.Rounded.Check,
    )
    is ModuleState.Degraded -> StatusLook(
        Tone.Warn,
        stringResource(R.string.state_degraded),
        stringResource(R.string.hooks_some_missing, missing, points),
        Icons.Rounded.Warning,
        stringResource(R.string.hooks_missing_count, missing),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlowStatus(state: ModuleState, link: Link, diagnostics: Diagnostics?) {
    val look = state.look()
    val accent by animateColorAsState(look.tone.color(), tween(400))
    val groups = diagnostics?.let { groupPoints(it.points) }.orEmpty()
    val missing = diagnostics?.points?.firstOrNull { it.status != PointStatus.Installed }
    Card(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
        Column(Modifier.fillMaxWidth().glow(accent).padding(start = 18.dp, top = 20.dp, end = 18.dp, bottom = 18.dp)) {
            Row {
                Column(Modifier.weight(1f)) {
                    Text(look.title, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
                    Text(look.summary, Modifier.padding(top = 4.dp), fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                StatusOrb(accent, look.icon, Modifier.padding(start = 12.dp))
            }
            if (groups.isNotEmpty()) PointSegments(groups, Modifier.padding(top = 18.dp))
            if (missing != null) FirstMissing(missing, Modifier.padding(top = 12.dp))
            FlowRow(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (chip in statusChips(link, diagnostics)) Chip(chip)
            }
        }
    }
}

@Composable
private fun statusChips(link: Link, diagnostics: Diagnostics?): List<String> = buildList {
    when (link) {
        is Link.Connected -> {
            add(stringResource(R.string.chip_framework, link.info.name, link.info.version))
            add(stringResource(R.string.chip_api, link.info.api))
        }
        Link.Disconnected -> add(stringResource(R.string.framework_disconnected))
    }
    add(if (diagnostics == null) stringResource(R.string.chip_host_none) else stringResource(R.string.chip_host, diagnostics.hostVersion()))
    add(stringResource(R.string.chip_module, BuildConfig.VERSION_NAME))
}

@Composable
private fun FirstMissing(point: PointReport, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tone = point.status.tone().color()
    val state = when (point.status) {
        is PointStatus.NotFound -> R.string.point_status_not_found
        is PointStatus.InstallFailed -> R.string.point_status_install_failed
        else -> R.string.point_pending
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        StatusDot(tone)
        Caption(
            stringResource(R.string.hooks_first_missing, DiagnosticsText.pointName(context, point.id), stringResource(state)),
            Modifier.padding(start = 4.dp),
            tone,
        )
    }
}

@Composable
private fun Diagnostics.hostVersion() = host?.substringBefore(" (") ?: stringResource(R.string.info_host_unknown)

private fun Modifier.glow(color: Color) = drawBehind {
    ellipse(color.copy(alpha = 0.36f), Offset(size.width, 0f), 0.95f * size.width, 1.2f * size.height, 0.62f)
    ellipse(color.copy(alpha = 0.13f), Offset(0f, 1.15f * size.height), 0.7f * size.width, 0.9f * size.height, 0.72f)
}

private fun DrawScope.ellipse(color: Color, center: Offset, radiusX: Float, radiusY: Float, fade: Float) {
    val squash = radiusY / radiusX
    withTransform({ scale(1f, squash, center) }) {
        drawRect(
            Brush.radialGradient(0f to color, fade to color.copy(alpha = 0f), center = center, radius = radiusX),
            topLeft = Offset(0f, center.y - center.y / squash),
            size = Size(size.width, size.height / squash),
        )
    }
}

@Composable
private fun StatusOrb(color: Color, icon: ImageVector, modifier: Modifier = Modifier) {
    Box(
        modifier.size(56.dp).shadow(12.dp, CircleShape, ambientColor = color, spotColor = color).background(color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(30.dp), tint = Color.White)
    }
}

@Composable
private fun PointSegments(groups: List<PointGroup>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        for (group in groups) {
            Column(Modifier.weight(group.points.size.toFloat()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (point in group.points) {
                        Box(Modifier.weight(1f).height(28.dp).background(point.status.tone().color(), RoundedCornerShape(6.dp)))
                    }
                }
                Caption(stringResource(group.category?.let(::categoryTitle) ?: R.string.category_base), maxLines = 1)
            }
        }
    }
}

private val FixedLine = TextStyle(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))

@Composable
private fun Chip(text: String) {
    val shape = RoundedCornerShape(50)
    Text(
        text,
        Modifier.background(MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f), shape)
            .border(1.dp, MiuixTheme.colorScheme.dividerLine, shape)
            .padding(horizontal = 11.dp, vertical = 4.dp),
        fontSize = 13.sp,
        lineHeight = 18.sp,
        maxLines = 1,
        color = MiuixTheme.colorScheme.onSurface,
        style = FixedLine,
    )
}

@Composable
private fun BentoStatus(state: ModuleState, link: Link, diagnostics: Diagnostics?) {
    val look = state.look()
    val accent by animateColorAsState(look.tone.color(), tween(400))
    val second by animateColorAsState(look.tone.secondColor(), tween(400))
    val none = stringResource(R.string.value_none)
    val active = diagnostics?.features.orEmpty().map { it.status }.filterIsInstance<HookStatus.Active>()
    val points = diagnostics?.points.orEmpty()
    Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Card(Modifier.weight(1f).fillMaxHeight(), colors = CardDefaults.defaultColors(color = Color.Transparent)) {
                Column(Modifier.fillMaxSize().gradient(accent, second).padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Box(Modifier.size(42.dp).background(Color.White.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(look.icon, contentDescription = null, Modifier.size(24.dp), tint = Color.White)
                    }
                    Column {
                        Text(look.title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text(look.brief, Modifier.padding(top = 4.dp), fontSize = 13.sp, color = Color.White.copy(alpha = 0.9f))
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(
                    stringResource(R.string.bento_hooks),
                    if (diagnostics == null) none else "${points.count { it.status == PointStatus.Installed }}/${points.size}",
                    Modifier.weight(1f),
                ) {
                    if (points.isNotEmpty()) {
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            for (point in points) {
                                Box(Modifier.weight(1f).height(6.dp).background(point.status.tone().color(), RoundedCornerShape(3.dp)))
                            }
                        }
                    }
                }
                StatTile(
                    stringResource(R.string.bento_hits),
                    if (diagnostics == null) none else active.sumOf { it.hits }.toString(),
                    Modifier.weight(1f),
                ) {
                    Caption(if (diagnostics == null) stringResource(R.string.bento_no_data) else stringResource(R.string.bento_features_working, active.size))
                }
            }
        }
        Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Caption(stringResource(R.string.info_framework))
                    TileValue(
                        when (link) {
                            is Link.Connected -> stringResource(R.string.framework_version, link.info.name, link.info.version, link.info.api)
                            Link.Disconnected -> stringResource(R.string.info_not_connected)
                        },
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Caption(stringResource(R.string.bilibili))
                    TileValue(if (diagnostics == null) none else diagnostics.hostVersion())
                }
            }
        }
    }
}

private fun Modifier.gradient(from: Color, to: Color) = drawBehind {
    val direction = Offset(0.342f, 0.940f)
    val half = (size.width * direction.x + size.height * direction.y) / 2
    drawRect(Brush.linearGradient(listOf(from, to), start = center - direction * half, end = center + direction * half))
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier, footer: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth(), insideMargin = PaddingValues(14.dp)) {
        Caption(label)
        Text(value, Modifier.padding(top = 6.dp), fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
        footer()
    }
}

@Composable
private fun TileValue(text: String) {
    Text(text, fontSize = 15.sp, lineHeight = 20.sp, color = MiuixTheme.colorScheme.onSurface, style = FixedLine)
}

@Composable
private fun Caption(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    maxLines: Int = Int.MAX_VALUE,
) {
    Text(text, modifier, color = color, fontSize = 13.sp, maxLines = maxLines)
}

@Composable
private fun StatusDot(color: Color) {
    Box(Modifier.padding(end = 4.dp).size(10.dp).background(color, CircleShape))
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
