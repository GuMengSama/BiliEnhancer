package io.github.bilienhancer.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.R
import io.github.bilienhancer.core.Appearance
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.Spacing
import io.github.bilienhancer.core.StatusCardStyle
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

internal enum class Tone { Info, Good, Warn, Bad }

@Composable
internal fun Tone.color(): Color {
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

internal fun PointStatus.tone() = when (this) {
    is PointStatus.Installed -> Tone.Good
    is PointStatus.NotFound -> Tone.Warn
    is PointStatus.InstallFailed -> Tone.Bad
    PointStatus.Pending -> Tone.Info
}

internal class StatusLook(val tone: Tone, val title: String, val summary: String, val icon: ImageVector, val brief: String = summary)

@Composable
internal fun ModuleState.look(): StatusLook = when (this) {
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
    ModuleState.Working -> StatusLook(Tone.Good, stringResource(R.string.state_working), stringResource(R.string.state_working_hint), Icons.Rounded.Check)
    ModuleState.Unconfirmed ->
        StatusLook(Tone.Info, stringResource(R.string.state_unconfirmed), stringResource(R.string.state_unconfirmed_hint), Icons.Rounded.Refresh)
    is ModuleState.Degraded ->
        StatusLook(Tone.Warn, stringResource(R.string.state_degraded), stringResource(R.string.state_degraded_summary, broken.size), Icons.Rounded.Warning)
}

/** The label of the way into the status page: a call to action when something is wrong. */
@Composable
private fun ModuleState.openLabel() =
    stringResource(if (this is ModuleState.Degraded) R.string.status_open_details else R.string.status_page_title)

@Composable
private fun StatusCard(modifier: Modifier, onOpen: (() -> Unit)?, colors: CardColors = CardDefaults.defaultColors(), content: @Composable ColumnScope.() -> Unit) {
    Card(modifier, colors = colors, pressFeedbackType = if (onOpen == null) PressFeedbackType.None else PressFeedbackType.Sink, onClick = onOpen, content = content)
}

private val ModuleState.hasReport get() = this !is ModuleState.Inactive && this !is ModuleState.Waiting

/** Fades from one state to the next only where the card's words differ, not on every report. */
@Composable
private fun StateText(state: ModuleState, modifier: Modifier = Modifier, content: @Composable (ModuleState) -> Unit) {
    AnimatedContent(state, modifier, contentKey = { (it as? ModuleState.Degraded)?.broken?.size ?: it }, label = "state") { content(it) }
}

/** The status card in the style the user picked, then the info card. The status card opens [onOpenStatus] once there is a report. */
internal fun LazyListScope.statusCards(link: Link, diagnostics: Diagnostics?, state: ModuleState, onOpenStatus: () -> Unit) {
    val onOpen = onOpenStatus.takeIf { state.hasReport }
    item("status") {
        AnimatedContent(StatusCardStyle.of(link.value(Appearance.STATUS_CARD)), transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "status card") { style ->
            when (style) {
                StatusCardStyle.GLOW -> GlowStatus(state, onOpen)
                StatusCardStyle.BENTO -> BentoStatus(state, diagnostics, onOpen)
            }
        }
    }
    item("info") { InfoCard(link, diagnostics) }
}

@Composable
private fun GlowStatus(state: ModuleState, onOpen: (() -> Unit)?) {
    val look = state.look()
    val accent by animateColorAsState(look.tone.color(), tween(400))
    StatusCard(Modifier.padding(Spacing.GUTTER.dp), onOpen) {
        Row(Modifier.fillMaxWidth().glow(accent).padding(Spacing.INSET.dp)) {
            StateText(state, Modifier.weight(1f)) { shown ->
                val text = shown.look()
                Column(Modifier.fillMaxWidth()) {
                    Text(text.title, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
                    Text(text.summary, Modifier.padding(top = Spacing.TIGHT.dp), fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    if (shown.hasReport) {
                        val label = if (shown is ModuleState.Degraded) accent else MiuixTheme.colorScheme.onSurfaceVariantSummary
                        Row(
                            Modifier.padding(top = Spacing.PART.dp).background(label.copy(alpha = 0.13f), CircleShape)
                                .heightIn(min = CHIP_MIN_HEIGHT).padding(start = Spacing.PART.dp, end = Spacing.RELATED.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(shown.openLabel(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = label)
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, Modifier.size(16.dp), tint = label)
                        }
                    }
                }
            }
            StatusOrb(accent, look.icon, Modifier.padding(start = Spacing.PART.dp))
        }
    }
}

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
        Crossfade(icon, label = "status icon") { Icon(it, contentDescription = null, Modifier.size(30.dp), tint = Color.White) }
    }
}

@Composable
private fun BentoStatus(state: ModuleState, diagnostics: Diagnostics?, onOpen: (() -> Unit)?) {
    val look = state.look()
    val accent by animateColorAsState(look.tone.color(), tween(400))
    val second by animateColorAsState(look.tone.secondColor(), tween(400))
    val blocked = diagnostics?.let { blockedByCategory(it) }
    Row(Modifier.padding(Spacing.GUTTER.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.GUTTER.dp)) {
        StatusCard(Modifier.weight(1f).fillMaxHeight(), onOpen, CardDefaults.defaultColors(color = Color.Transparent)) {
            Column(Modifier.fillMaxSize().gradient(accent, second).padding(Spacing.INSET.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.size(42.dp).background(Color.White.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
                    Crossfade(look.icon, label = "status icon") { Icon(it, contentDescription = null, Modifier.size(24.dp), tint = Color.White) }
                }
                StateText(state, Modifier.padding(top = Spacing.PART.dp)) { shown ->
                    val text = shown.look()
                    Column(Modifier.fillMaxWidth()) {
                        Text(text.title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text(text.brief, Modifier.padding(top = Spacing.TIGHT.dp), fontSize = 13.sp, color = Color.White.copy(alpha = 0.9f))
                        if (shown.hasReport) {
                            Row(Modifier.padding(top = Spacing.RELATED.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(shown.openLabel(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, Modifier.size(14.dp), tint = Color.White)
                            }
                        }
                    }
                }
            }
        }
        Card(Modifier.weight(1f).fillMaxHeight()) {
            Column(Modifier.fillMaxSize().padding(Spacing.INSET.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Caption(stringResource(R.string.bento_blocked))
                    AnimatedContent(
                        blocked?.sumOf { it.second },
                        Modifier.fillMaxWidth().padding(top = Spacing.TIGHT.dp),
                        transitionSpec = { slideInVertically { it } + fadeIn() togetherWith slideOutVertically { -it } + fadeOut() },
                        label = "blocked",
                    ) { total ->
                        Text(
                            total?.toString() ?: stringResource(R.string.value_none),
                            fontSize = 32.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
                Column(Modifier.padding(top = Spacing.PART.dp), verticalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
                    if (blocked == null) Caption(stringResource(R.string.bento_no_data))
                    for ((category, count) in blocked.orEmpty().take(BENTO_ROWS)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Caption(category.title)
                            Text(count.toString(), fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }
}

/** The right tile lists only the busiest categories, so it stays as short as the left one. */
private const val BENTO_ROWS = 4

/** What the counting features of each category kept from the user, busiest first; a category with nothing counted stays out. */
internal fun blockedByCategory(diagnostics: Diagnostics): List<Pair<Category, Long>> =
    diagnostics.features.mapNotNull { report ->
        val blocked = (report.status as? HookStatus.Active)?.blocked?.takeIf { it > 0 } ?: return@mapNotNull null
        val feature = Features.byKey(report.key)?.takeIf { it.tally != null } ?: return@mapNotNull null
        feature.category to blocked
    }.groupBy({ it.first }, { it.second }).map { (category, counts) -> category to counts.sum() }.sortedByDescending { it.second }

private fun Modifier.gradient(from: Color, to: Color) = drawBehind {
    val direction = Offset(0.342f, 0.940f)
    val half = (size.width * direction.x + size.height * direction.y) / 2
    drawRect(Brush.linearGradient(listOf(from, to), start = center - direction * half, end = center + direction * half))
}

@Composable
private fun Caption(text: String) {
    Text(text, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
}

/** [text] behind a spinner, for what the user waits for. */
@Composable
internal fun WaitingText(text: String, modifier: Modifier = Modifier) {
    val color = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        InfiniteProgressIndicator(Modifier.padding(end = Spacing.RELATED.dp), color, size = 14.dp, strokeWidth = 1.5.dp, orbitingDotSize = 1.5.dp)
        Text(text, fontSize = 14.sp, color = color)
    }
}

@Composable
internal fun StatusDot(color: Color) {
    Box(Modifier.padding(end = Spacing.TIGHT.dp).size(10.dp).background(color, CircleShape))
}

@Composable
private fun InfoCard(link: Link, diagnostics: Diagnostics?) {
    SpecCard(
        Modifier.padding(horizontal = Spacing.GUTTER.dp),
        stringResource(R.string.info_module) to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        stringResource(R.string.info_framework) to when (link) {
            is Link.Connected -> stringResource(R.string.framework_version, link.info.name, link.info.version, link.info.api)
            Link.Disconnected -> stringResource(R.string.info_not_connected)
        },
        stringResource(R.string.bilibili) to
            if (diagnostics == null) stringResource(R.string.info_no_report) else diagnostics.host ?: stringResource(R.string.info_host_unknown),
    )
}

@Composable
internal fun SpecCard(modifier: Modifier, vararg rows: Pair<String, String>) {
    Card(modifier) {
        rows.forEachIndexed { i, (label, value) ->
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = Spacing.INSET.dp))
            Row(Modifier.fillMaxWidth().padding(Spacing.INSET.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                Text(
                    value,
                    Modifier.weight(1f).padding(start = Spacing.PART.dp),
                    fontSize = 12.5.sp,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.End,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}
