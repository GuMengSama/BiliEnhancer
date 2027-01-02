package io.github.bilienhancer.app

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.CategoryGroup
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Spacing
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

fun Category.icon(): ImageVector = when (this) {
    Category.STARTUP -> SettingsIcons.Power
    Category.PRIVACY -> SettingsIcons.Lock
    Category.APPEARANCE -> SettingsIcons.Sparkle
    Category.DEBUG -> SettingsIcons.Terminal
    Category.HOME -> SettingsIcons.Home
    Category.SEARCH -> SettingsIcons.Search
    Category.PLAYER -> SettingsIcons.PlaySquare
    Category.REGION -> SettingsIcons.Globe
    Category.STORY -> SettingsIcons.PlayPortrait
    Category.LIVE -> SettingsIcons.Tv
    Category.COMMENTS -> SettingsIcons.MessageSquare
    Category.DYNAMIC -> SettingsIcons.DynamicLines
    Category.MINE -> SettingsIcons.User
}

@Composable
fun Category.accentColor(): Color = group.accentColor()

@Composable
fun CategoryGroup.accentColor(): Color {
    val dark = isSystemInDarkTheme()
    return when (this) {
        CategoryGroup.GENERAL -> if (dark) Color(0xFF66A3FF) else Color(0xFF2E6FD9)
        CategoryGroup.PAGE -> if (dark) Color(0xFFFF75A0) else Color(0xFFD93870)
    }
}

@Composable
fun appearanceAccentColor(): Color =
    if (isSystemInDarkTheme()) Color(0xFF3ED598) else Color(0xFF16A37F)

fun featureIcon(key: String): ImageVector = when (key) {
    Features.SPLASH_AD -> SettingsIcons.Smartphone
    Features.HOME_AUTO_REFRESH -> SettingsIcons.RotateCw
    Features.FEED_AD -> SettingsIcons.Home
    Features.FEED_FILTER -> SettingsIcons.LayoutGrid
    Features.FEED_ORIGINAL -> SettingsIcons.ImagePlay
    Features.FEED_VIDEO, Features.RELATE_VIDEO -> SettingsIcons.Filter
    Features.FEED_KEYWORD -> SettingsIcons.TextSearch
    Features.FEED_REFILL -> SettingsIcons.ListChecks
    Features.POPULAR_AD -> SettingsIcons.TrendingUp
    Features.SEARCH_AD -> SettingsIcons.Search
    Features.REGION_UNLOCK -> SettingsIcons.Globe
    Features.VIEW_AD -> SettingsIcons.PlaySquare
    Features.STORY_AD -> SettingsIcons.PlayPortrait
    Features.RELATE_AD -> SettingsIcons.ListVideo
    Features.RELATE_FILTER -> SettingsIcons.LayoutGrid
    Features.RELATE_KEYWORD -> SettingsIcons.TextSearch
    Features.REPLY_AD -> SettingsIcons.MessageSquare
    Features.DYNAMIC_AD -> SettingsIcons.Rss
    Features.PAUSE_AD -> SettingsIcons.PauseCircle
    Features.END_PAGE -> SettingsIcons.PlaySquare
    Features.FULLSCREEN_RELATE -> SettingsIcons.PictureInPicture
    Features.REWARD_AD -> SettingsIcons.Gift
    Features.PLAYER_CARD -> SettingsIcons.Layers
    Features.YST_PASTER -> SettingsIcons.TvOff
    Features.DM_COMMAND -> SettingsIcons.ListChecks
    Features.SPONSOR_SKIP -> SettingsIcons.FastForward
    Features.VIDEO_QUALITY -> SettingsIcons.Sliders
    Features.LONG_PRESS_SPEED -> SettingsIcons.Gauge
    Features.SPEED_LOCK -> SettingsIcons.Lock
    Features.TRIPLE_SPEED -> SettingsIcons.FastForward
    Features.VIDEO_TOOLS -> SettingsIcons.ChartBar
    Features.FAKE_WIFI -> SettingsIcons.Cast
    Features.HIDE_GAME_CENTER -> SettingsIcons.Gamepad
    Features.HIDE_BOTTOM_BAR -> SettingsIcons.LayoutDashboard
    Features.FLOATING_BOTTOM_BAR -> SettingsIcons.Layers
    Features.FLOATING_CARDS -> SettingsIcons.LayoutGrid
    Features.TEEN_POPUP -> SettingsIcons.ShieldCheck
    Features.HOME_POPUP -> SettingsIcons.BellOff
    Features.UPDATE_CHECK -> SettingsIcons.Download
    Features.BACKGROUND_PLAY -> SettingsIcons.Headphones
    Features.SMALL_WINDOW -> SettingsIcons.PictureInPicture
    Features.SCREEN_CAST -> SettingsIcons.Cast
    Features.BANGUMI_CACHE -> SettingsIcons.Download
    Features.LIVE_FOLLOW_CARD -> SettingsIcons.UserX
    Features.LIVE_DOUBLE_TAP -> SettingsIcons.PauseCircle
    Features.BLOCK_P2P -> SettingsIcons.ShareOff
    Features.REPLY_LEVEL -> SettingsIcons.Award
    Features.REPLY_BLOCK -> SettingsIcons.UserX
    Features.REPLY_KEYWORD -> SettingsIcons.Filter
    Features.COMMENT_GIF -> SettingsIcons.ImagePlay
    Features.MINE_PURIFY -> SettingsIcons.LayoutDashboard
    Features.FULL_NUMBER -> SettingsIcons.Hash
    Features.SECURITY_DEFEND -> SettingsIcons.Bug
    Features.PUSH_PRIVACY -> SettingsIcons.MessageSquare
    Features.PERMISSION_PRIVACY -> SettingsIcons.ShieldCheck
    Features.SHARE_CONTACT_PRIVACY -> SettingsIcons.UserX
    Features.NEURON_LOG_PRIVACY -> SettingsIcons.Lock
    Features.STORY_PRIVACY -> SettingsIcons.ListVideo
    Features.SHARE_PRIVACY -> SettingsIcons.ShareOff
    Features.STATISTICS_PRIVACY -> SettingsIcons.Lock
    Features.FOREGROUND_PRIVACY -> SettingsIcons.Smartphone
    Features.DEVICE_FINGERPRINT -> SettingsIcons.Fingerprint
    Features.CRASH_NAVIGATION_PRIVACY -> SettingsIcons.Lock
    Features.CRASH_PRIVACY -> SettingsIcons.Bug
    Features.CLIPBOARD_REPORT -> SettingsIcons.Clipboard
    Features.AD_APP_LIST -> SettingsIcons.LayoutGrid
    Features.AD_LOCATION -> SettingsIcons.MapPin
    Features.AD_MMA -> SettingsIcons.ShieldCheck
    Features.AD_DEVICE_ID -> SettingsIcons.Smartphone
    Features.SEARCH_INPUT_REPORT -> SettingsIcons.TextSearch
    Features.TRACE -> SettingsIcons.Terminal
    else -> SettingsIcons.Sliders
}

/** Gap miuix BasicComponent inserts after its start action. */
internal const val MIUIX_START_GAP = 8

/** Side of the square [CategoryIconBadge] draws behind its glyph. */
internal const val ICON_BADGE_SIZE = 36

/** Height of a badge or tag, and the minimum width of a [CountPill] so one digit is a circle. */
internal val BADGE_HEIGHT = 20.dp

/** Minimum height of a chip, which centers its label. */
internal val CHIP_MIN_HEIGHT = 32.dp

@Composable
fun CategoryIconBadge(icon: ImageVector, accent: Color, modifier: Modifier = Modifier) {
    val bgAlpha = if (isSystemInDarkTheme()) 0.18f else 0.12f
    Box(
        modifier = modifier.size(ICON_BADGE_SIZE.dp).background(accent.copy(alpha = bgAlpha), RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = accent)
    }
}

@Composable
fun CountPill(count: Int, accent: Color, modifier: Modifier = Modifier) {
    val bgAlpha = if (isSystemInDarkTheme()) 0.22f else 0.14f
    Box(
        modifier = modifier
            .padding(end = Spacing.RELATED.dp)
            .defaultMinSize(minWidth = BADGE_HEIGHT, minHeight = BADGE_HEIGHT)
            .background(accent.copy(alpha = bgAlpha), CircleShape)
            .padding(horizontal = Spacing.TIGHT.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(count.toString(), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = accent)
    }
}

@Composable
fun FeatureLeadingIcon(icon: ImageVector, enabled: Boolean) {
    Icon(
        icon,
        contentDescription = null,
        modifier = Modifier.padding(end = (Spacing.PART - MIUIX_START_GAP).dp).size(20.dp),
        tint = MiuixTheme.colorScheme.onSurface.copy(alpha = if (enabled) 0.85f else 0.38f),
    )
}

object SettingsIcons {
    val Power: ImageVector = outlineIcon("Power") {
        moveTo(12f, 3f)
        lineTo(12f, 12f)
        moveTo(17.66f, 6.84f)
        arcTo(8f, 8f, 0f, true, true, 6.34f, 6.84f)
    }

    val ShieldCheck: ImageVector = outlineIcon("ShieldCheck") {
        shieldPath()
        moveTo(9f, 12f)
        lineTo(11f, 14f)
        lineTo(15.5f, 9.5f)
    }

    val Lock: ImageVector = outlineIcon("Lock") {
        roundedRect(4f, 11f, 16f, 10f, 2f)
        moveTo(8f, 11f)
        lineTo(8f, 7f)
        arcTo(4f, 4f, 0f, false, true, 16f, 7f)
        lineTo(16f, 11f)
    }

    val Clipboard: ImageVector = outlineIcon("Clipboard") {
        roundedRect(8f, 2f, 8f, 4f, 1f)
        moveTo(16f, 4f)
        lineTo(18f, 4f)
        arcTo(2f, 2f, 0f, false, true, 20f, 6f)
        lineTo(20f, 20f)
        arcTo(2f, 2f, 0f, false, true, 18f, 22f)
        lineTo(6f, 22f)
        arcTo(2f, 2f, 0f, false, true, 4f, 20f)
        lineTo(4f, 6f)
        arcTo(2f, 2f, 0f, false, true, 6f, 4f)
        lineTo(8f, 4f)
    }

    val MapPin: ImageVector = outlineIcon("MapPin") {
        moveTo(12f, 22f)
        curveTo(12f, 22f, 4f, 15.5f, 4f, 10f)
        arcTo(8f, 8f, 0f, false, true, 20f, 10f)
        curveTo(20f, 15.5f, 12f, 22f, 12f, 22f)
        close()
        circle(12f, 10f, 3f)
    }

    val LayoutDashboard: ImageVector = outlineIcon("LayoutDashboard") {
        roundedRect(3f, 3f, 7f, 9f, 1.5f)
        roundedRect(14f, 3f, 7f, 5f, 1.5f)
        roundedRect(14f, 12f, 7f, 9f, 1.5f)
        roundedRect(3f, 16f, 7f, 5f, 1.5f)
    }

    val BellOff: ImageVector = outlineIcon("BellOff") {
        moveTo(6f, 9f)
        arcTo(6f, 6f, 0f, false, true, 18f, 9f)
        lineTo(18f, 13.5f)
        lineTo(20f, 16.5f)
        lineTo(4f, 16.5f)
        lineTo(6f, 13.5f)
        close()
        moveTo(10f, 19.5f)
        arcTo(2f, 2f, 0f, false, false, 14f, 19.5f)
        moveTo(3f, 3f)
        lineTo(21f, 21f)
    }

    val Sliders: ImageVector = outlineIcon("Sliders") {
        moveTo(21f, 5f); lineTo(14f, 5f)
        moveTo(10f, 5f); lineTo(3f, 5f)
        moveTo(14f, 3f); lineTo(14f, 7f)
        moveTo(21f, 12f); lineTo(12f, 12f)
        moveTo(8f, 12f); lineTo(3f, 12f)
        moveTo(8f, 10f); lineTo(8f, 14f)
        moveTo(21f, 19f); lineTo(16f, 19f)
        moveTo(12f, 19f); lineTo(3f, 19f)
        moveTo(16f, 17f); lineTo(16f, 21f)
    }

    val ChoiceSetting: ImageVector = Sliders

    val LinesSetting: ImageVector = outlineIcon("LinesSetting") {
        moveTo(4f, 6f); lineTo(20f, 6f)
        moveTo(4f, 12f); lineTo(20f, 12f)
        moveTo(4f, 18f); lineTo(14f, 18f)
    }

    val ListChecks: ImageVector = outlineIcon("ListChecks") {
        moveTo(3f, 6f); lineTo(4.8f, 7.8f); lineTo(8f, 4.5f)
        moveTo(11.5f, 6.5f); lineTo(20.5f, 6.5f)
        moveTo(3f, 12.5f); lineTo(4.8f, 14.3f); lineTo(8f, 11f)
        moveTo(11.5f, 13f); lineTo(20.5f, 13f)
        moveTo(3f, 19f); lineTo(4.8f, 20.8f); lineTo(8f, 17.5f)
        moveTo(11.5f, 19.5f); lineTo(20.5f, 19.5f)
    }

    val MultiChoiceSetting: ImageVector = ListChecks

    val ModesSetting: ImageVector = ChoiceSetting

    val VisualSetting: ImageVector = LayoutDashboard

    val Globe: ImageVector = outlineIcon("Globe") {
        circle(12f, 12f, 9f)
        moveTo(3f, 12f); lineTo(21f, 12f)
        moveTo(12f, 3f)
        curveTo(17f, 8f, 17f, 16f, 12f, 21f)
        curveTo(7f, 16f, 7f, 8f, 12f, 3f)
    }

    val TextSetting: ImageVector = Globe

    val ServerCheck: ImageVector = outlineIcon("ServerCheck") {
        moveTo(3f, 12f)
        lineTo(7f, 12f)
        lineTo(10f, 20f)
        lineTo(14f, 4f)
        lineTo(17f, 12f)
        lineTo(21f, 12f)
    }

    val User: ImageVector = outlineIcon("User") {
        circle(12f, 8f, 4f)
        moveTo(4f, 21f)
        lineTo(4f, 20f)
        arcTo(4f, 4f, 0f, false, true, 8f, 16f)
        lineTo(16f, 16f)
        arcTo(4f, 4f, 0f, false, true, 20f, 20f)
        lineTo(20f, 21f)
    }

    val DynamicLines: ImageVector = outlineIcon("DynamicLines") {
        moveTo(4f, 7f); lineTo(20f, 7f)
        moveTo(4f, 12f); lineTo(16f, 12f)
        moveTo(4f, 17f); lineTo(20f, 17f)
    }

    val Smartphone: ImageVector = outlineIcon("Smartphone") {
        roundedRect(6f, 2.5f, 12f, 19f, 2f)
        moveTo(11f, 18f)
        lineTo(13f, 18f)
    }

    val Fingerprint: ImageVector = outlineIconOfPaths(
        "Fingerprint",
        "M12 10a2 2 0 0 0-2 2c0 1.02-.1 2.51-.26 4",
        "M14 13.12c0 2.38 0 6.38-1 8.88",
        "M17.29 21.02c.12-.6.43-2.3.5-3.02",
        "M2 12a10 10 0 0 1 18-6",
        "M2 16h.01",
        "M21.8 16c.2-2 .131-5.354 0-6",
        "M5 19.5C5.5 18 6 15 6 12a6 6 0 0 1 .34-2",
        "M8.65 22c.21-.66.45-1.32.57-2",
        "M9 6.8a6 6 0 0 1 9 5.2v2",
    )

    val Home: ImageVector = outlineIcon("Home") {
        moveTo(3f, 10.5f)
        lineTo(12f, 3f)
        lineTo(21f, 10.5f)
        moveTo(5f, 9f)
        lineTo(5f, 20f)
        lineTo(19f, 20f)
        lineTo(19f, 9f)
        moveTo(9.5f, 20f)
        lineTo(9.5f, 14f)
        lineTo(14.5f, 14f)
        lineTo(14.5f, 20f)
    }

    val TrendingUp: ImageVector = outlineIcon("TrendingUp") {
        moveTo(22f, 7f)
        lineTo(13.5f, 15.5f)
        lineTo(8.5f, 10.5f)
        lineTo(2f, 17f)
        moveTo(16f, 7f)
        lineTo(22f, 7f)
        lineTo(22f, 13f)
    }

    val Search: ImageVector = outlineIcon("Search") {
        circle(11f, 11f, 7f)
        moveTo(21f, 21f)
        lineTo(16.65f, 16.65f)
    }

    val PlaySquare: ImageVector = outlineIcon("PlaySquare") {
        roundedRect(3f, 3f, 18f, 18f, 2.5f)
        moveTo(10f, 8.5f)
        lineTo(16f, 12f)
        lineTo(10f, 15.5f)
        close()
    }

    val PlayPortrait: ImageVector = outlineIcon("PlayPortrait") {
        roundedRect(5.5f, 2.5f, 13f, 19f, 2.5f)
        moveTo(10f, 8.5f)
        lineTo(15.5f, 12f)
        lineTo(10f, 15.5f)
        close()
    }

    val ListVideo: ImageVector = outlineIcon("ListVideo") {
        moveTo(12f, 5f); lineTo(3f, 5f)
        moveTo(12f, 11f); lineTo(3f, 11f)
        moveTo(12f, 17f); lineTo(3f, 17f)
        moveTo(16f, 8f)
        lineTo(21f, 11f)
        lineTo(16f, 14f)
        close()
    }

    val MessageSquare: ImageVector = outlineIcon("MessageSquare") {
        moveTo(21f, 15f)
        arcTo(2f, 2f, 0f, false, true, 19f, 17f)
        lineTo(7f, 17f)
        lineTo(3f, 21f)
        lineTo(3f, 5f)
        arcTo(2f, 2f, 0f, false, true, 5f, 3f)
        lineTo(19f, 3f)
        arcTo(2f, 2f, 0f, false, true, 21f, 5f)
        close()
    }

    val Rss: ImageVector = outlineIcon("Rss") {
        moveTo(4f, 11f)
        arcTo(9f, 9f, 0f, false, true, 13f, 20f)
        moveTo(4f, 4f)
        arcTo(16f, 16f, 0f, false, true, 20f, 20f)
        circle(5f, 19f, 1f)
    }

    val PauseCircle: ImageVector = outlineIcon("PauseCircle") {
        circle(12f, 12f, 9f)
        moveTo(10f, 9f); lineTo(10f, 15f)
        moveTo(14f, 9f); lineTo(14f, 15f)
    }

    val Layers: ImageVector = outlineIcon("Layers") {
        moveTo(12f, 3f)
        lineTo(3f, 7.5f)
        lineTo(12f, 12f)
        lineTo(21f, 7.5f)
        close()
        moveTo(3f, 12f)
        lineTo(12f, 16.5f)
        lineTo(21f, 12f)
        moveTo(3f, 16.5f)
        lineTo(12f, 21f)
        lineTo(21f, 16.5f)
    }

    val Tv: ImageVector = outlineIcon("Tv") {
        roundedRect(3f, 7f, 18f, 13f, 2.5f)
        moveTo(8f, 3.5f); lineTo(12f, 7f); lineTo(16f, 3.5f)
    }

    val TvOff: ImageVector = outlineIcon("TvOff") {
        roundedRect(3f, 7f, 18f, 13f, 2.5f)
        moveTo(8f, 3.5f); lineTo(11f, 7f)
        moveTo(16f, 3.5f); lineTo(13f, 7f)
        moveTo(3f, 3f); lineTo(21f, 21f)
    }

    val FastForward: ImageVector = outlineIcon("FastForward") {
        moveTo(3f, 6f)
        lineTo(11f, 12f)
        lineTo(3f, 18f)
        close()
        moveTo(13f, 6f)
        lineTo(21f, 12f)
        lineTo(13f, 18f)
        close()
    }

    val Gauge: ImageVector = outlineIcon("Gauge") {
        moveTo(4.2f, 18f)
        arcTo(9f, 9f, 0f, true, true, 19.8f, 18f)
        moveTo(12f, 13.5f); lineTo(16f, 9.5f)
    }

    val ChartBar: ImageVector = outlineIcon("ChartBar") {
        moveTo(4f, 3f); lineTo(4f, 20f); lineTo(21f, 20f)
        moveTo(9f, 16f); lineTo(9f, 11f)
        moveTo(13.5f, 16f); lineTo(13.5f, 6f)
        moveTo(18f, 16f); lineTo(18f, 9f)
    }

    val Gamepad: ImageVector = outlineIcon("Gamepad") {
        roundedRect(2.5f, 6f, 19f, 12f, 4f)
        moveTo(6.5f, 12f); lineTo(10.5f, 12f)
        moveTo(8.5f, 10f); lineTo(8.5f, 14f)
        circle(15.5f, 10.5f, 0.7f)
        circle(17.5f, 13.5f, 0.7f)
    }

    val Download: ImageVector = outlineIcon("Download") {
        moveTo(12f, 3f); lineTo(12f, 15f)
        moveTo(7f, 10f); lineTo(12f, 15f); lineTo(17f, 10f)
        moveTo(4f, 17f); lineTo(4f, 19.5f)
        arcTo(1.5f, 1.5f, 0f, false, false, 5.5f, 21f)
        lineTo(18.5f, 21f)
        arcTo(1.5f, 1.5f, 0f, false, false, 20f, 19.5f)
        lineTo(20f, 17f)
    }

    val Upload: ImageVector = outlineIcon("Upload") {
        moveTo(12f, 15f); lineTo(12f, 3f)
        moveTo(7f, 8f); lineTo(12f, 3f); lineTo(17f, 8f)
        moveTo(4f, 17f); lineTo(4f, 19.5f)
        arcTo(1.5f, 1.5f, 0f, false, false, 5.5f, 21f)
        lineTo(18.5f, 21f)
        arcTo(1.5f, 1.5f, 0f, false, false, 20f, 19.5f)
        lineTo(20f, 17f)
    }

    val Headphones: ImageVector = outlineIcon("Headphones") {
        moveTo(3f, 18f)
        lineTo(3f, 12f)
        arcTo(9f, 9f, 0f, false, true, 21f, 12f)
        lineTo(21f, 18f)
        roundedRect(3f, 14f, 4f, 6f, 1.5f)
        roundedRect(17f, 14f, 4f, 6f, 1.5f)
    }

    val PictureInPicture: ImageVector = outlineIcon("PictureInPicture") {
        roundedRect(2.5f, 4f, 19f, 16f, 2f)
        roundedRect(12f, 12f, 7f, 5f, 1f)
    }

    val Cast: ImageVector = outlineIcon("Cast") {
        moveTo(2f, 8f)
        lineTo(2f, 6f)
        arcTo(2f, 2f, 0f, false, true, 4f, 4f)
        lineTo(20f, 4f)
        arcTo(2f, 2f, 0f, false, true, 22f, 6f)
        lineTo(22f, 18f)
        arcTo(2f, 2f, 0f, false, true, 20f, 20f)
        lineTo(14f, 20f)
        moveTo(2f, 12f)
        arcTo(8f, 8f, 0f, false, true, 10f, 20f)
        moveTo(2f, 16f)
        arcTo(4f, 4f, 0f, false, true, 6f, 20f)
        circle(2.5f, 19.5f, 0.6f)
    }

    val ShareOff: ImageVector = outlineIcon("ShareOff") {
        circle(18f, 5f, 2.5f)
        circle(6f, 12f, 2.5f)
        circle(18f, 19f, 2.5f)
        moveTo(8.2f, 10.7f); lineTo(15.8f, 6.3f)
        moveTo(8.2f, 13.3f); lineTo(15.8f, 17.7f)
        moveTo(3f, 3f); lineTo(21f, 21f)
    }

    val Gift: ImageVector = outlineIcon("Gift") {
        roundedRect(3f, 8f, 18f, 4f, 1f)
        moveTo(12f, 8f)
        lineTo(12f, 21f)
        moveTo(19f, 12f)
        lineTo(19f, 19f)
        arcTo(2f, 2f, 0f, false, true, 17f, 21f)
        lineTo(7f, 21f)
        arcTo(2f, 2f, 0f, false, true, 5f, 19f)
        lineTo(5f, 12f)
        moveTo(12f, 8f)
        arcTo(4.8f, 8f, 0f, false, false, 7.5f, 3f)
        arcTo(2.5f, 2.5f, 0f, false, false, 7.5f, 8f)
        moveTo(12f, 8f)
        arcTo(4.8f, 8f, 0f, false, true, 16.5f, 3f)
        arcTo(2.5f, 2.5f, 0f, false, true, 16.5f, 8f)
    }

    val ImagePlay: ImageVector = outlineIcon("ImagePlay") {
        roundedRect(3f, 3f, 18f, 18f, 2.5f)
        moveTo(10f, 8.5f)
        lineTo(15.5f, 12f)
        lineTo(10f, 15.5f)
        close()
    }

    val Award: ImageVector = outlineIcon("Award") {
        circle(12f, 9f, 6f)
        moveTo(8.5f, 14f)
        lineTo(7f, 21f)
        lineTo(12f, 18.5f)
        lineTo(17f, 21f)
        lineTo(15.5f, 14f)
    }

    val UserX: ImageVector = outlineIcon("UserX") {
        circle(9f, 7f, 3.5f)
        moveTo(3f, 20f)
        lineTo(3f, 18f)
        arcTo(4f, 4f, 0f, false, true, 7f, 14f)
        lineTo(11f, 14f)
        arcTo(4f, 4f, 0f, false, true, 15f, 18f)
        lineTo(15f, 20f)
        moveTo(17f, 8f); lineTo(21f, 12f)
        moveTo(21f, 8f); lineTo(17f, 12f)
    }

    val Filter: ImageVector = outlineIcon("Filter") {
        moveTo(22f, 3f)
        lineTo(2f, 3f)
        lineTo(10f, 12.46f)
        lineTo(10f, 19f)
        lineTo(14f, 21f)
        lineTo(14f, 12.46f)
        close()
    }

    val Terminal: ImageVector = outlineIcon("Terminal") {
        moveTo(4f, 17f)
        lineTo(10f, 11f)
        lineTo(4f, 5f)
        moveTo(12f, 19f)
        lineTo(20f, 19f)
    }

    val LayoutGrid: ImageVector = outlineIcon("LayoutGrid") {
        roundedRect(3f, 3f, 7.5f, 7.5f, 1.5f)
        roundedRect(13.5f, 3f, 7.5f, 7.5f, 1.5f)
        roundedRect(3f, 13.5f, 7.5f, 7.5f, 1.5f)
        roundedRect(13.5f, 13.5f, 7.5f, 7.5f, 1.5f)
    }

    val TextSearch: ImageVector = outlineIcon("TextSearch") {
        moveTo(4f, 6f); lineTo(20f, 6f)
        moveTo(4f, 12f); lineTo(11f, 12f)
        moveTo(4f, 18f); lineTo(10f, 18f)
        circle(16.5f, 15.5f, 3.5f)
        moveTo(21f, 20f); lineTo(19f, 18f)
    }

    val Hash: ImageVector = outlineIcon("Hash") {
        moveTo(4f, 9f); lineTo(20f, 9f)
        moveTo(4f, 15f); lineTo(20f, 15f)
        moveTo(10f, 3f); lineTo(8f, 21f)
        moveTo(16f, 3f); lineTo(14f, 21f)
    }

    val Sparkle: ImageVector = outlineIcon("Sparkle") {
        moveTo(12f, 3f)
        lineTo(14f, 10f); lineTo(21f, 12f); lineTo(14f, 14f); lineTo(12f, 21f)
        lineTo(10f, 14f); lineTo(3f, 12f); lineTo(10f, 10f)
        close()
    }

    val EyeOff: ImageVector = outlineIconOfPaths(
        "EyeOff",
        "M10.7 5.1A10.7 10.7 0 0 1 22 12a10.7 10.7 0 0 1-1.5 2.5",
        "M14.1 14.2a3 3 0 0 1-4.3-4.3",
        "M17.5 17.5A10.7 10.7 0 0 1 2 12a10.7 10.7 0 0 1 4.5-5.5",
        "M2 2l20 20",
    )

    val Palette: ImageVector = outlineIcon("Palette") {
        circle(13.5f, 6.5f, 1f)
        circle(17.5f, 10.5f, 1f)
        circle(8.5f, 7.5f, 1f)
        circle(6.5f, 12.5f, 1f)
        moveTo(12f, 2f)
        arcTo(10f, 10f, 0f, false, false, 12f, 22f)
        curveTo(13f, 22f, 14f, 21.2f, 14f, 20f)
        curveTo(14f, 19.5f, 13.8f, 19f, 13.5f, 18.7f)
        curveTo(13.2f, 18.3f, 13f, 17.9f, 13f, 17.4f)
        curveTo(13f, 16.3f, 13.9f, 15.4f, 15f, 15.4f)
        lineTo(17.4f, 15.4f)
        arcTo(5.6f, 5.6f, 0f, false, false, 22f, 10f)
        curveTo(22f, 5.6f, 17.5f, 2f, 12f, 2f)
        close()
    }

    val Zap: ImageVector = outlineIcon("Zap") {
        moveTo(13f, 2f)
        lineTo(3f, 14f)
        lineTo(12f, 14f)
        lineTo(11f, 22f)
        lineTo(21f, 10f)
        lineTo(12f, 10f)
        close()
    }

    val Gear: ImageVector = outlineIconOfPaths(
        "Gear",
        "M15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0z",
        "M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z",
    )

    val RotateCw: ImageVector = outlineIcon("RotateCw") {
        moveTo(21f, 12f)
        arcTo(9f, 9f, 0f, true, true, 18f, 5.3f)
        lineTo(21f, 8f)
        moveTo(21f, 3f); lineTo(21f, 8f); lineTo(16f, 8f)
    }

    val TriangleAlert: ImageVector = outlineIcon("TriangleAlert") {
        moveTo(12f, 9f); lineTo(12f, 13f)
        moveTo(12f, 17f); lineTo(12.01f, 17f)
        moveTo(10.3f, 3.9f)
        lineTo(1.8f, 18f)
        arcTo(2f, 2f, 0f, false, false, 3.5f, 21f)
        lineTo(20.5f, 21f)
        arcTo(2f, 2f, 0f, false, false, 22.2f, 18f)
        lineTo(13.7f, 3.9f)
        arcTo(2f, 2f, 0f, false, false, 10.3f, 3.9f)
        close()
    }

    val GitBranch: ImageVector = outlineIcon("GitBranch") {
        circle(6f, 6f, 2f)
        circle(6f, 18f, 2f)
        circle(18f, 8f, 2f)
        moveTo(6f, 8f); lineTo(6f, 16f)
        moveTo(18f, 10f)
        curveTo(18f, 14f, 12f, 13f, 8f, 17f)
    }

    val Bug: ImageVector = outlineIcon("Bug") {
        roundedRect(8f, 6f, 8f, 14f, 4f)
        moveTo(19f, 7f); lineTo(16f, 9f)
        moveTo(5f, 7f); lineTo(8f, 9f)
        moveTo(19f, 19f); lineTo(16f, 17f)
        moveTo(5f, 19f); lineTo(8f, 17f)
        moveTo(20f, 13f); lineTo(16f, 13f)
        moveTo(4f, 13f); lineTo(8f, 13f)
        moveTo(10f, 4f); lineTo(11f, 6f)
        moveTo(14f, 4f); lineTo(13f, 6f)
    }
}

private fun outlineIcon(name: String, draw: PathBuilder.() -> Unit): ImageVector =
    outlineBuilder(name).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = draw,
        )
    }.build()

private fun outlineIconOfPaths(name: String, vararg svgPaths: String): ImageVector =
    outlineBuilder(name).apply {
        for (d in svgPaths) {
            addPath(
                addPathNodes(d),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

private fun outlineBuilder(name: String) =
    ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)

private fun PathBuilder.shieldPath() {
    moveTo(12f, 21f)
    quadTo(19f, 17.5f, 19f, 11.5f)
    lineTo(19f, 5.5f)
    lineTo(12f, 3f)
    lineTo(5f, 5.5f)
    lineTo(5f, 11.5f)
    quadTo(5f, 17.5f, 12f, 21f)
    close()
}

private fun PathBuilder.roundedRect(x: Float, y: Float, w: Float, h: Float, r: Float) {
    val cr = r.coerceAtMost(minOf(w, h) / 2f)
    moveTo(x + cr, y)
    lineTo(x + w - cr, y)
    if (cr > 0f) arcTo(cr, cr, 0f, false, true, x + w, y + cr)
    lineTo(x + w, y + h - cr)
    if (cr > 0f) arcTo(cr, cr, 0f, false, true, x + w - cr, y + h)
    lineTo(x + cr, y + h)
    if (cr > 0f) arcTo(cr, cr, 0f, false, true, x, y + h - cr)
    lineTo(x, y + cr)
    if (cr > 0f) arcTo(cr, cr, 0f, false, true, x + cr, y)
    close()
}

private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
    moveTo(cx - r, cy)
    arcTo(r, r, 0f, false, true, cx + r, cy)
    arcTo(r, r, 0f, false, true, cx - r, cy)
    close()
}
