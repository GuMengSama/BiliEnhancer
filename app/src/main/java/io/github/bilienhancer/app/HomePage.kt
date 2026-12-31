package io.github.bilienhancer.app

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import io.github.bilienhancer.R
import io.github.bilienhancer.core.Appearance
import io.github.bilienhancer.core.CategoryGroup
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.IntSetting
import io.github.bilienhancer.core.Spacing
import io.github.bilienhancer.core.StatusCardStyle
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

private const val PROJECT_URL = "https://github.com/GuMengSama/BiliEnhancer"
private const val ISSUES_URL = "$PROJECT_URL/issues"


/** What the launcher icon opens: the module's status, versions, a way into the settings, how to use it, and where it lives. Its controls flip the status card's look, export or import the settings and hide the icon. */
@Composable
internal fun HomePage(
    link: Link,
    diagnostics: Diagnostics?,
    state: ModuleState,
    list: LazyListState,
    backup: ConfigBackup,
    updates: Updates,
    onOpenStatus: () -> Unit,
    onOpenSettings: () -> Unit,
    onRestartHost: () -> Unit,
    onIntSetting: (IntSetting, Int) -> Unit,
    iconState: IconState,
    onHideIcon: (Boolean) -> Unit,
) {
    LaunchedEffect(updates) { updates.onHomeShown() }
    val context = LocalContext.current
    val about = appearanceAccentColor()
    val guide = CategoryGroup.GENERAL.accentColor()
    val titleColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().overScrollVertical(),
            state = list,
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + Spacing.SECTION.dp),
        ) {
            item("header") {
                HomeHeader(
                    onFlipCard = if (link is Link.Connected) {
                        { onIntSetting(Appearance.STATUS_CARD, StatusCardStyle.of(link.value(Appearance.STATUS_CARD)).next().ordinal) }
                    } else {
                        null
                    },
                )
            }
            statusCards(link, diagnostics, state, onOpenStatus)
            item("cta") { HostEntryCard(connected = link is Link.Connected, onOpen = { openHost(context) }, onRestart = onRestartHost) }
            item("guide-title") { SectionTitle(stringResource(R.string.guide_title), textColor = titleColor) }
            item("guide") {
                Card(Modifier.padding(horizontal = Spacing.GUTTER.dp)) {
                    GuideRow(SettingsIcons.Zap, guide, R.string.guide_activate_title, R.string.guide_activate_body)
                    HorizontalDivider(Modifier.padding(horizontal = Spacing.INSET.dp))
                    GuideRow(SettingsIcons.Gear, guide, R.string.guide_open_title, R.string.guide_open_body, R.string.guide_open_here to onOpenSettings)
                    HorizontalDivider(Modifier.padding(horizontal = Spacing.INSET.dp))
                    GuideRow(SettingsIcons.RotateCw, guide, R.string.guide_restart_title, R.string.guide_restart_body)
                    HorizontalDivider(Modifier.padding(horizontal = Spacing.INSET.dp))
                    GuideRow(SettingsIcons.TriangleAlert, guide, R.string.guide_broken_title, R.string.guide_broken_body)
                }
            }
            item("backup-title") { SectionTitle(stringResource(R.string.backup_title), textColor = titleColor) }
            item("backup") { BackupCard(backup, enabled = link is Link.Connected) }
            item("appearance-title") { SectionTitle(stringResource(R.string.appearance_title), textColor = titleColor) }
            item("appearance") {
                Card(Modifier.padding(horizontal = Spacing.GUTTER.dp)) { HideIconPreference(iconState, onHideIcon) }
            }
            item("about-title") { SectionTitle(stringResource(R.string.about_title), textColor = titleColor) }
            item("about") {
                Card(Modifier.padding(horizontal = Spacing.GUTTER.dp)) {
                    UpdateRows(updates)
                    ArrowPreference(
                        title = stringResource(R.string.about_project_title),
                        startAction = { CategoryIconBadge(SettingsIcons.GitBranch, about, Modifier.padding(end = (Spacing.PART - MIUIX_START_GAP).dp)) },
                        onClick = { openUrl(context, PROJECT_URL) },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.about_feedback_title),
                        startAction = { CategoryIconBadge(SettingsIcons.Bug, about, Modifier.padding(end = (Spacing.PART - MIUIX_START_GAP).dp)) },
                        onClick = { openUrl(context, ISSUES_URL) },
                    )
                }
            }
        }
        ImportDialog(backup)
        UpdateDialog(updates)
    }
}

/** The launcher icon at the badge size, its artwork filling the square, beside the bold name, and a button that flips the status card's look. */
@Composable
private fun HomeHeader(onFlipCard: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(start = (Spacing.GUTTER + Spacing.INSET).dp, top = Spacing.INSET.dp, end = Spacing.GUTTER.dp, bottom = Spacing.RELATED.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(ICON_BADGE_SIZE.dp, 9.dp)
        Text(
            stringResource(R.string.app_name),
            Modifier.padding(start = Spacing.PART.dp),
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.weight(1f))
        if (onFlipCard != null) {
            IconButton(onClick = onFlipCard) {
                Icon(SettingsIcons.LayoutDashboard, stringResource(R.string.flip_status_card), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
    }
}

/** The module's launcher artwork clipped to a rounded square of [size]. */
@Composable
internal fun AppIcon(size: Dp, cornerRadius: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(cornerRadius)).background(colorResource(R.color.ic_launcher_background)),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, Modifier.requiredSize(size * 3 / 2))
    }
}

private fun StatusCardStyle.next(): StatusCardStyle = StatusCardStyle.entries[(ordinal + 1) % StatusCardStyle.entries.size]

/** The way into the settings: a card that says where they are and buttons that restart and open Bilibili, or one greyed button until the module is active. */
@Composable
private fun HostEntryCard(connected: Boolean, onOpen: () -> Unit, onRestart: () -> Unit) {
    val pink = CategoryGroup.PAGE.accentColor()
    val off = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Card(Modifier.padding(start = Spacing.GUTTER.dp, top = Spacing.SECTION.dp, end = Spacing.GUTTER.dp)) {
        Column(Modifier.padding(Spacing.INSET.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(16.dp)
                        .background(if (connected) pink.copy(alpha = 0.22f) else Color.Transparent, CircleShape)
                        .padding(Spacing.TIGHT.dp)
                        .background(if (connected) pink else off.copy(alpha = 0.5f), CircleShape),
                )
                Text(
                    stringResource(if (connected) R.string.cta_title else R.string.cta_inactive_title),
                    Modifier.padding(start = Spacing.TIGHT.dp),
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
            }
            if (connected) {
                Text(
                    stringResource(R.string.cta_body),
                    Modifier.padding(top = Spacing.TIGHT.dp),
                    fontSize = 13.sp,
                    lineHeight = 21.sp,
                    color = off,
                )
            }
            Row(Modifier.padding(top = Spacing.PART.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
                if (connected) {
                    PillButton(R.string.restart_host, pink.copy(alpha = 0.13f), pink, onRestart)
                    PillButton(R.string.cta_button, pink, Color.White, onOpen)
                } else {
                    PillButton(R.string.cta_inactive_button, off.copy(alpha = 0.15f), off, onClick = null)
                }
            }
        }
    }
}

/** Shares the width of its row. Without [onClick] it takes no taps. */
@Composable
private fun RowScope.PillButton(label: Int, background: Color, color: Color, onClick: (() -> Unit)?) {
    Box(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .heightIn(min = 42.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(horizontal = Spacing.INSET.dp, vertical = Spacing.TIGHT.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(label), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = color)
    }
}

/** A row that unfolds its [body] under it, then an optional [action] as a text button. */
@Composable
private fun GuideRow(icon: ImageVector, accent: Color, title: Int, body: Int, action: Pair<Int, () -> Unit>? = null) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    val summary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    // The body is not a bottomAction: Miuix puts a gap above one even while it is folded away.
    Column(Modifier.clickable { open = !open }.padding(bottom = (Spacing.INSET - Spacing.PART).dp)) {
        BasicComponent(
            title = stringResource(title),
            startAction = { CategoryIconBadge(icon, accent, Modifier.padding(end = (Spacing.PART - MIUIX_START_GAP).dp)) },
            endActions = { FoldArrow(Icons.AutoMirrored.Rounded.KeyboardArrowRight, open, degrees = 90f, tint = summary) },
            insideMargin = PaddingValues(start = Spacing.INSET.dp, top = Spacing.INSET.dp, end = Spacing.INSET.dp, bottom = Spacing.PART.dp),
        )
        AnimatedVisibility(open, enter = fadeIn() + expandVertically(expandFrom = Alignment.Top), exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top)) {
            Column(Modifier.padding(start = Spacing.INSET.dp + GUIDE_TEXT_INDENT, end = Spacing.INSET.dp, bottom = Spacing.PART.dp)) {
                Text(stringResource(body), fontSize = 13.sp, lineHeight = 21.sp, color = summary)
                action?.let { (text, onClick) ->
                    Text(
                        stringResource(text),
                        Modifier.padding(top = Spacing.TIGHT.dp).clickable(onClick = onClick).padding(vertical = Spacing.TIGHT.dp),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

/** The icon badge and its gap, so the unfolded text lines up under the title. */
private val GUIDE_TEXT_INDENT = (ICON_BADGE_SIZE + Spacing.PART).dp

private fun openHost(context: Context) {
    hostLaunchIntent(context)?.let(context::startActivity)
}

/** What starts Bilibili. When it is not installed, a toast says so and the result is null. */
internal fun hostLaunchIntent(context: Context): Intent? {
    val launch = context.packageManager.getLaunchIntentForPackage(Contract.HOST_PACKAGE)
    if (launch == null) Toast.makeText(context, R.string.home_host_missing, Toast.LENGTH_SHORT).show()
    return launch
}

internal fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (_: Exception) {
        Toast.makeText(context, url, Toast.LENGTH_LONG).show()
    }
}
