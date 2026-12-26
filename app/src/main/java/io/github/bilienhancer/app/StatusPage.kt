package io.github.bilienhancer.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.R
import io.github.bilienhancer.core.Broken
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.Cause
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.Spacing
import io.github.bilienhancer.core.Tally
import io.github.bilienhancer.core.broken
import io.github.bilienhancer.core.isInstalled
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextButtonColors
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

/** 运行状态: the last report in words for the user: broken features first, then enabled features grouped by category, and only the hook points that failed. */
@Composable
internal fun StatusPage(
    link: Link,
    report: StoredReport?,
    rescan: Rescan,
    onBack: () -> Unit,
    onRescan: () -> Unit,
    onSimulateRename: (pointId: String, on: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val d = report?.diagnostics
    val broken = remember(report) { d?.broken().orEmpty() }
    val brokenKeys = remember(broken) { broken.mapTo(HashSet()) { it.feature.key } }
    val statuses = remember(report) { d?.features.orEmpty().associate { it.key to it.status } }
    val enabled = remember(report) {
        Category.entries.map { c -> c to Features.all.filter { it.category == c && statuses[it.key] != HookStatus.Off } }.filter { it.second.isNotEmpty() }
    }
    Scaffold(topBar = { PageBar(stringResource(R.string.status_page_title), onBack) }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().overScrollVertical(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + Spacing.SECTION.dp),
        ) {
            item("summary") { Summary(ModuleState.of(link, d, rescan), report, rescan) }
            item("actions") {
                Row(Modifier.padding(start = Spacing.GUTTER.dp, top = Spacing.GUTTER.dp, end = Spacing.GUTTER.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
                    PageButton(
                        stringResource(R.string.copy_report),
                        Modifier.weight(1f),
                        ButtonDefaults.textButtonColors(color = CardDefaults.defaultColors().color, textColor = MiuixTheme.colorScheme.onSurface),
                        enabled = report != null,
                    ) { report?.let { copy(context, DiagnosticsText.report(context, link, it)) } }
                    PageButton(stringResource(R.string.rescan_action), Modifier.weight(1f), ButtonDefaults.textButtonColorsPrimary(), link is Link.Connected, onRescan)
                }
            }
            if (d == null) return@LazyColumn
            val points = d.points
            if (broken.isNotEmpty()) {
                item("broken-title") { SectionTitle(stringResource(R.string.broken_title)) }
                itemsIndexed(broken, key = { _, it -> "broken-${it.feature.key}" }) { i, it -> BrokenCard(it, if (i > 0) Spacing.GUTTER else 0) }
            }
            for ((category, features) in enabled) {
                item("features-title-${category.name}") { SectionTitle(category.title) }
                item("features-${category.name}") { FeaturesCard(features, statuses, brokenKeys) }
            }
            if (points.isNotEmpty()) {
                item("points-title") { SectionTitle(stringResource(R.string.hooks_title)) }
                item("points") { PointsCard(points) }
            }
            item("diag-title") { SectionTitle(stringResource(R.string.diag_title)) }
            item("diag") {
                SpecCard(Modifier.padding(horizontal = Spacing.GUTTER.dp), stringResource(R.string.diag_process) to d.process, stringResource(R.string.diag_config) to d.config)
            }
            if (BuildConfig.DEBUG && points.isNotEmpty()) {
                item("debug-title") { SectionTitle(stringResource(R.string.debug_title)) }
                item("debug") {
                    Card(Modifier.padding(horizontal = Spacing.GUTTER.dp)) {
                        val simulatedRename = (link as? Link.Connected)?.simulatedRename.orEmpty()
                        for (point in points) {
                            SwitchPreference(
                                checked = point.id in simulatedRename,
                                onCheckedChange = { onSimulateRename(point.id, it) },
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

@Composable
private fun FeaturesCard(features: List<Feature>, statuses: Map<String, HookStatus>, broken: Set<String>) {
    Card(Modifier.padding(horizontal = Spacing.GUTTER.dp)) {
        features.forEachIndexed { i, feature ->
            val status = statuses[feature.key]
            val failing = feature.key in broken
            val value = if (failing && status is HookStatus.Active) stringResource(R.string.status_partly_broken) else when (status) {
                HookStatus.Off -> stringResource(R.string.status_off)
                HookStatus.NotApplicable -> stringResource(R.string.status_not_applicable)
                is HookStatus.Active -> when (feature.tally) {
                    Tally.ITEMS -> stringResource(R.string.feature_items, status.blocked)
                    Tally.BLOCKS -> stringResource(R.string.feature_blocks, status.blocked)
                    Tally.SKIPS -> stringResource(R.string.feature_skips, status.blocked)
                    null -> stringResource(R.string.status_active)
                }
                is HookStatus.Unhooked, is HookStatus.Failed -> stringResource(R.string.status_broken)
                null -> stringResource(R.string.value_none)
            }
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = Spacing.INSET.dp))
            Row(Modifier.fillMaxWidth().padding(Spacing.INSET.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(feature.title, Modifier.weight(1f), fontSize = 15.sp, color = MiuixTheme.colorScheme.onSurface)
                Text(
                    value,
                    fontSize = 13.sp,
                    fontWeight = if (failing) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (failing) Tone.Warn.color() else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@Composable
internal fun BackButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), tint = MiuixTheme.colorScheme.onSurface)
    }
}

@Composable
internal fun PageBar(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MiuixTheme.colorScheme.background).statusBarsPadding().padding(start = Spacing.RELATED.dp, top = Spacing.RELATED.dp, end = Spacing.INSET.dp, bottom = Spacing.RELATED.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BackButton(onBack)
        Text(title, Modifier.padding(start = Spacing.TIGHT.dp), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
    }
}

@Composable
private fun PageButton(text: String, modifier: Modifier, colors: TextButtonColors, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(
        text,
        onClick,
        modifier,
        enabled = enabled,
        cornerRadius = 14.dp,
        minHeight = 46.dp,
        colors = colors,
        textStyle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    )
}

@Composable
private fun Summary(state: ModuleState, report: StoredReport?, rescan: Rescan) {
    val context = LocalContext.current
    val look = state.look()
    val host = report?.diagnostics?.host ?: stringResource(R.string.info_host_unknown)
    Card(Modifier.padding(horizontal = Spacing.GUTTER.dp)) {
        Column(Modifier.fillMaxWidth().padding(Spacing.INSET.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val tone by animateColorAsState(look.tone.color(), tween(400))
                StatusDot(tone)
                AnimatedContent(look.title, Modifier.weight(1f), label = "state") { Text(it, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface) }
            }
            Text(
                if (report == null) look.summary else
                    listOf(look.summary, stringResource(R.string.host_version, host.substringBefore(' ')), DiagnosticsText.updated(context, report.receivedAt))
                    .joinToString(" · "),
                Modifier.padding(top = Spacing.TIGHT.dp),
                fontSize = 14.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            // Keyed by kind, so asking again while waiting changes nothing on the page.
            AnimatedContent(rescan, Modifier.fillMaxWidth(), contentKey = { it::class }, label = "rescan") { shown ->
                val text = DiagnosticsText.rescan(context, shown, report) ?: return@AnimatedContent
                val line = Modifier.padding(top = Spacing.TIGHT.dp)
                if (shown is Rescan.Waiting) WaitingText(text, line) else Text(text, line, fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
    }
}

@Composable
private fun BrokenCard(broken: Broken, gapAbove: Int) {
    val context = LocalContext.current
    var open by rememberSaveable(broken.feature.key) { mutableStateOf(false) }
    val summary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Card(Modifier.padding(start = Spacing.GUTTER.dp, top = gapAbove.dp, end = Spacing.GUTTER.dp)) {
        Column(Modifier.fillMaxWidth().padding(Spacing.INSET.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(Tone.Warn.color())
                Text(
                    broken.feature.title,
                    Modifier.weight(1f),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Box(
                    Modifier
                        .padding(start = Spacing.TIGHT.dp)
                        .border(1.dp, summary.copy(alpha = 0.2f), CircleShape)
                        .defaultMinSize(minHeight = BADGE_HEIGHT)
                        .padding(horizontal = Spacing.RELATED.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(broken.feature.category.title, fontSize = 12.sp, color = summary)
                }
            }
            for (fault in broken.faults) {
                val reason = stringResource(fault.cause.reason())
                Text(
                    fault.process?.let { stringResource(R.string.fault_in_process, DiagnosticsText.processName(it), reason) } ?: reason,
                    Modifier.padding(top = Spacing.TIGHT.dp),
                    fontSize = 14.sp,
                    color = summary,
                )
            }
            Disclosure(stringResource(R.string.tech_details), open, Modifier.padding(top = Spacing.RELATED.dp)) { open = !open }
            AnimatedVisibility(open) {
                Text(
                    DiagnosticsText.faults(context, broken.faults),
                    Modifier.padding(top = Spacing.RELATED.dp).fillMaxWidth()
                        .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f), RoundedCornerShape(10.dp)).padding(Spacing.PART.dp),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MiuixTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

private fun Cause.reason() = when (this) {
    is Cause.Error -> R.string.cause_error
    is Cause.Unhooked -> when {
        points.any { it.status is PointStatus.NotFound } -> R.string.cause_not_found
        points.any { it.status is PointStatus.InstallFailed } -> R.string.cause_install_failed
        else -> R.string.cause_not_scanned
    }
}

@Composable
private fun Disclosure(text: String, open: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val color = MiuixTheme.colorScheme.primary
    Row(modifier.clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 13.sp, color = color)
        FoldArrow(Icons.Rounded.KeyboardArrowDown, open, degrees = 180f, tint = color, Modifier.size(16.dp))
    }
}

/** The arrow of a row that unfolds, turned by [degrees] while the row is [open]. */
@Composable
internal fun FoldArrow(icon: ImageVector, open: Boolean, degrees: Float, tint: Color, modifier: Modifier = Modifier) {
    val angle by animateFloatAsState(if (open) degrees else 0f, label = "fold arrow")
    Icon(icon, contentDescription = null, modifier.graphicsLayer { rotationZ = angle }, tint = tint)
}

@Composable
private fun PointsCard(points: List<PointReport>) {
    val context = LocalContext.current
    val faulty = remember(points) { points.filterNot { it.status.isInstalled } }
    var open by rememberSaveable { mutableStateOf(false) }
    val summary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Card(Modifier.padding(horizontal = Spacing.GUTTER.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = faulty.isNotEmpty()) { open = !open }.padding(Spacing.INSET.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(DiagnosticsText.points(context, points), Modifier.weight(1f), fontSize = 15.sp, color = MiuixTheme.colorScheme.onSurface)
            if (faulty.isNotEmpty()) {
                FoldArrow(Icons.Rounded.KeyboardArrowDown, open, degrees = 180f, tint = summary, Modifier.size(20.dp))
            }
        }
        AnimatedVisibility(open && faulty.isNotEmpty()) {
            Column(Modifier.padding(start = Spacing.INSET.dp, end = Spacing.INSET.dp, bottom = (Spacing.INSET - Spacing.RELATED).dp)) {
                for (point in faulty) {
                    HorizontalDivider()
                    Row(Modifier.padding(vertical = Spacing.RELATED.dp)) {
                        Box(Modifier.padding(top = Spacing.TIGHT.dp)) { StatusDot(point.status.tone().color()) }
                        Column {
                            Text(
                                DiagnosticsText.pointName(context, point.id),
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Text(DiagnosticsText.point(context, point), fontSize = 12.sp, color = summary)
                        }
                    }
                }
            }
        }
    }
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(context.getString(R.string.app_name), text))
    // Android 13 and later confirm a copy themselves.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, R.string.report_copied, Toast.LENGTH_SHORT).show()
}
