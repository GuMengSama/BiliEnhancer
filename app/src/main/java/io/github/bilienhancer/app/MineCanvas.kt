package io.github.bilienhancer.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bilienhancer.core.MineBlock
import io.github.bilienhancer.core.MineCanvasBlock
import io.github.bilienhancer.core.MineCanvasItem
import io.github.bilienhancer.core.MineLayout
import io.github.bilienhancer.core.MineSectionTitle
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.Spacing
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

private class HostPalette(
    val surface: Color,
    val text: Color,
    val secondary: Color,
    val pink: Color,
    val divider: Color,
    val chip: Color,
    val avatar: Color,
    val vipBackground: Color,
    val creatorBorder: Color,
    val creatorGlow: Color,
)

@Composable
private fun hostPalette(): HostPalette =
    if (isSystemInDarkTheme()) {
        HostPalette(
            surface = Color(0xFF17181A),
            text = Color(0xFFE7E9EB),
            secondary = Color(0xFF757A81),
            pink = Color(0xFFFF6699),
            divider = Color(0xFF2F3134),
            chip = Color(0xFF2B2D30),
            avatar = Color(0xFF3A3C40),
            vipBackground = Color(0xFF2D1F24),
            creatorBorder = Color(0xFF4A2A36),
            creatorGlow = Color(0xFF2A1D22),
        )
    } else {
        HostPalette(
            surface = Color(0xFFFFFFFF),
            text = Color(0xFF18191C),
            secondary = Color(0xFF9499A0),
            pink = Color(0xFFFF6699),
            divider = Color(0xFFE3E5E7),
            chip = Color(0xFFF1F2F3),
            avatar = Color(0xFF8E9096),
            vipBackground = Color(0xFFFDEFF3),
            creatorBorder = Color(0xFFFFD6E3),
            creatorGlow = Color(0xFFFFF0F4),
        )
    }

private const val HIDDEN_ALPHA = 0.3f

private const val TAG_HEIGHT = 20

/** Grid label size, and the smallest it shrinks to so a long name fits its column instead of being cut. */
private const val GRID_LABEL_SP = 13
private const val GRID_LABEL_MIN_SP = 10

/** The page as the host shows it, with each hideable block tappable. [onToggleToken] flips one token, [onApplyHidden] replaces the set. */
@Composable
fun MineCanvas(
    snapshot: MineSnapshot,
    hidden: Set<String>,
    previewMode: Boolean,
    connected: Boolean,
    onToggleToken: (String) -> Unit,
    onApplyHidden: (Set<String>) -> Unit,
) {
    val p = hostPalette()
    val editable = connected && !previewMode
    Column(
        Modifier
            .padding(horizontal = Spacing.GUTTER.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surface)
            .padding(Spacing.INSET.dp),
    ) {
        for (block in MineLayout.of(snapshot, hidden, previewMode)) {
            when (block) {
                is MineCanvasBlock.TopBar -> TopBar(p, block, editable, onToggleToken)
                MineCanvasBlock.Header -> HostHeader(p)
                is MineCanvasBlock.VipBanner -> VipBanner(p, block.marked, editable) { onToggleToken(block.token) }
                is MineCanvasBlock.LiveTip -> LiveTip(p, block.marked, editable) { onToggleToken(block.token) }
                is MineCanvasBlock.CreatorBanner -> CreatorBanner(p, block, editable) { onToggleToken(block.token) }
                is MineCanvasBlock.Card -> SpecialCard(p, block, editable) { onToggleToken(block.token) }
                is MineCanvasBlock.Grid -> GridSection(p, block, hidden, previewMode, editable, onToggleToken, onApplyHidden)
                is MineCanvasBlock.Rows -> ListSection(p, block, hidden, previewMode, editable, onToggleToken, onApplyHidden)
            }
        }
    }
}

/** [content] dimmed, with the small "已隐藏" tag at the top right, when [marked]. */
@Composable
private fun Hideable(
    marked: Boolean,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable () -> Unit,
) {
    val opacity = animateFloatAsState(if (marked) HIDDEN_ALPHA else 1f, tween(if (marked) 150 else 200))
    Box(modifier) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = opacity.value }, contentAlignment = contentAlignment) { content() }
        AnimatedVisibility(marked, Modifier.align(Alignment.TopEnd), enter = fadeIn(tween(200)), exit = fadeOut(tween(150))) {
            HostTag(
                "已隐藏",
                Spacing.TIGHT,
                Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFF999999)),
                fontSize = 9.sp,
                color = Color.White,
            )
        }
    }
}

/** A tiny tag: [sideInset] each side, [TAG_HEIGHT] tall, text centered. [modifier] draws its shape. */
@Composable
private fun HostTag(
    text: String,
    sideInset: Int,
    modifier: Modifier,
    fontSize: androidx.compose.ui.unit.TextUnit,
    color: Color,
    fontWeight: FontWeight? = null,
) {
    Box(modifier.height(TAG_HEIGHT.dp).padding(horizontal = sideInset.dp), contentAlignment = Alignment.Center) {
        Text(text, fontSize = fontSize, fontWeight = fontWeight, color = color, maxLines = 1)
    }
}

/** A banner or card on the replica page: [Spacing.GUTTER] below the block above; the canvas inset holds the sides. */
private fun Modifier.cardMargin(): Modifier =
    padding(top = Spacing.GUTTER.dp)

private fun strike(marked: Boolean): TextDecoration? = if (marked) TextDecoration.LineThrough else null

@Composable
private fun TopBar(p: HostPalette, bar: MineCanvasBlock.TopBar, enabled: Boolean, onToggle: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        for (button in bar.buttons) {
            Hideable(
                marked = button.marked,
                modifier = Modifier.size(42.dp).clickable(enabled = enabled) { onToggle(button.token) },
                contentAlignment = Alignment.Center,
            ) {
                HostIcon(button.icon, 42.dp, topBarFallback(button.block), p.text, fallbackSize = 24.dp, pictureTint = p.text)
            }
        }
    }
}

/** The signed-in header as a placeholder: the real one holds the account's own data. */
@Composable
private fun HostHeader(p: HostPalette) {
    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.RELATED.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(60.dp).background(p.avatar, CircleShape))
        Column(Modifier.padding(start = Spacing.PART.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(p.chip)
                    .padding(start = Spacing.PART.dp, top = Spacing.TIGHT.dp, end = Spacing.RELATED.dp, bottom = Spacing.TIGHT.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("哔哩哔哩用户", fontSize = 16.sp, color = p.text)
                Chevron(p, 16)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                HostTag("正式会员", Spacing.RELATED, Modifier.border(1.dp, p.pink, RoundedCornerShape(3.dp)), fontSize = 11.sp, color = p.pink)
                Spacer(Modifier.weight(1f))
                Text("空间", fontSize = 14.sp, color = p.secondary)
                Chevron(p, 16)
            }
            Text("B币：-  硬币：-", fontSize = 12.sp, color = p.secondary)
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = Spacing.RELATED.dp, bottom = Spacing.TIGHT.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf("动态", "关注", "粉丝").forEachIndexed { index, label ->
            if (index > 0) Box(Modifier.width(1.dp).height(24.dp).background(p.divider))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("-", fontSize = 16.sp, color = p.text)
                Text(label, fontSize = 13.sp, color = p.secondary)
            }
        }
    }
}

@Composable
private fun Chevron(p: HostPalette, size: Int) {
    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, Modifier.size(size.dp), tint = p.secondary)
}

@Composable
private fun VipBanner(p: HostPalette, marked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Hideable(
        marked,
        Modifier.cardMargin().fillMaxWidth().height(54.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            Modifier.fillMaxSize().background(p.vipBackground).padding(horizontal = Spacing.PART.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.TIGHT.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(18.dp).background(p.pink, CircleShape), contentAlignment = Alignment.Center) {
                        Text("大", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                    Text("成为大会员", Modifier.padding(start = Spacing.TIGHT.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.pink, textDecoration = strike(marked))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("限量装扮免费领", fontSize = 13.sp, color = p.secondary)
                    Chevron(p, 14)
                }
            }
            PinkPill(p, "大会员中心", 15.sp)
        }
    }
}

@Composable
private fun PinkPill(p: HostPalette, text: String, fontSize: androidx.compose.ui.unit.TextUnit, leading: ImageVector? = null) {
    Row(
        Modifier.height(30.dp).clip(RoundedCornerShape(15.dp)).background(p.pink).padding(horizontal = Spacing.RELATED.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) Icon(leading, contentDescription = null, Modifier.padding(end = Spacing.TIGHT.dp).size(16.dp), tint = Color.White)
        Text(text, fontSize = fontSize, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
    }
}

@Composable
private fun LiveTip(p: HostPalette, marked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Hideable(
        marked,
        Modifier.cardMargin().fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(Modifier.fillMaxWidth().background(p.vipBackground).padding(Spacing.PART.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("直播提醒横幅", Modifier.weight(1f), fontSize = 14.sp, color = p.text, textDecoration = strike(marked))
            Chevron(p, 16)
        }
    }
}

@Composable
private fun CreatorBanner(p: HostPalette, banner: MineCanvasBlock.CreatorBanner, enabled: Boolean, onClick: () -> Unit) {
    val marked = banner.marked
    val shape = RoundedCornerShape(8.dp)
    Hideable(marked, Modifier.cardMargin().fillMaxWidth().clip(shape).clickable(enabled = enabled, onClick = onClick)) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(Brush.horizontalGradient(0.55f to p.surface, 1f to p.creatorGlow))
                .border(1.dp, p.creatorBorder, shape)
                .padding(Spacing.PART.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.TIGHT.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HostTag(
                        "UP",
                        Spacing.TIGHT,
                        Modifier.clip(RoundedCornerShape(3.dp)).background(p.pink),
                        fontSize = 9.sp,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        banner.title,
                        Modifier.padding(start = Spacing.TIGHT.dp),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = p.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textDecoration = strike(marked),
                    )
                }
                if (banner.subtitle.isNotBlank()) {
                    Text(banner.subtitle, fontSize = 13.sp, color = p.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            PinkPill(p, banner.buttonText, 15.sp, SettingsIcons.Upload)
        }
    }
}

@Composable
private fun SpecialCard(p: HostPalette, card: MineCanvasBlock.Card, enabled: Boolean, onClick: () -> Unit) {
    val marked = card.marked
    Hideable(
        marked,
        Modifier.cardMargin().fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, onClick = onClick),
    ) {
        Text(
            card.title,
            Modifier.fillMaxWidth().background(p.chip).padding(Spacing.PART.dp),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = p.text,
            textDecoration = strike(marked),
        )
    }
}

@Composable
private fun SectionTitle(
    p: HostPalette,
    title: MineSectionTitle?,
    hidden: Set<String>,
    connected: Boolean,
    previewMode: Boolean,
    onApplyHidden: (Set<String>) -> Unit,
) {
    if (title == null) return
    Row(
        Modifier.fillMaxWidth().padding(top = Spacing.GUTTER.dp, bottom = Spacing.TIGHT.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title.text, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text)
        if (!previewMode && connected && title.bulk) {
            Text(
                if (title.allHidden) "全显" else "全藏",
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onApplyHidden(title.toggled(hidden)) }
                    .padding(start = Spacing.PART.dp, top = Spacing.RELATED.dp, bottom = Spacing.RELATED.dp),
                fontSize = 12.sp,
                color = p.pink,
            )
        }
    }
}

@Composable
private fun GridSection(
    p: HostPalette,
    grid: MineCanvasBlock.Grid,
    hidden: Set<String>,
    previewMode: Boolean,
    connected: Boolean,
    onToggleToken: (String) -> Unit,
    onApplyHidden: (Set<String>) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = if (grid.title == null) Spacing.GUTTER.dp else 0.dp)) {
        SectionTitle(p, grid.title, hidden, connected, previewMode, onApplyHidden)
        for (rowItems in grid.rows) {
            Row(Modifier.fillMaxWidth()) {
                for (item in rowItems) {
                    Box(Modifier.weight(1f)) {
                        GridTile(p, item, enabled = item.clickable(connected)) { item.token?.let(onToggleToken) }
                    }
                }
                repeat(MineLayout.GRID_COLUMNS - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun GridTile(p: HostPalette, item: MineCanvasItem, enabled: Boolean, onClick: () -> Unit) {
    Hideable(
        item.marked,
        Modifier.fillMaxWidth().height(64.dp).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            HostIcon(item.icon, 24.dp, itemFallback(item.title), p.pink)
            BasicText(
                item.title,
                Modifier.padding(top = Spacing.TIGHT.dp),
                style = TextStyle(color = p.text, fontSize = GRID_LABEL_SP.sp, textAlign = TextAlign.Center, textDecoration = strike(item.marked)),
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = GRID_LABEL_MIN_SP.sp, maxFontSize = GRID_LABEL_SP.sp),
            )
        }
    }
}

@Composable
private fun ListSection(
    p: HostPalette,
    rows: MineCanvasBlock.Rows,
    hidden: Set<String>,
    previewMode: Boolean,
    connected: Boolean,
    onToggleToken: (String) -> Unit,
    onApplyHidden: (Set<String>) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        SectionTitle(p, rows.title, hidden, connected, previewMode, onApplyHidden)
        for (item in rows.items) {
            ListRow(p, item, enabled = item.clickable(connected)) { item.token?.let(onToggleToken) }
        }
    }
}

@Composable
private fun ListRow(p: HostPalette, item: MineCanvasItem, enabled: Boolean, onClick: () -> Unit) {
    Hideable(
        item.marked,
        Modifier.fillMaxWidth().height(56.dp).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            HostIcon(item.icon, 22.dp, itemFallback(item.title), p.text)
            Text(
                item.title,
                Modifier.padding(start = Spacing.PART.dp).weight(1f),
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textDecoration = strike(item.marked),
                color = p.text,
            )
            Chevron(p, 18)
        }
    }
}

private fun topBarFallback(block: MineBlock): ImageVector = when (block) {
    MineBlock.CAST -> SettingsIcons.PictureInPicture
    MineBlock.SCAN -> SettingsIcons.Search
    MineBlock.THEME -> SettingsIcons.Layers
    MineBlock.THEME_ENTRANCE -> SettingsIcons.Palette
    MineBlock.DARK_MODE -> SettingsIcons.PauseCircle
    MineBlock.MESSAGE -> Icons.Rounded.Notifications
    MineBlock.ANSWER -> SettingsIcons.Award
    else -> SettingsIcons.Sliders
}

private fun itemFallback(title: String): ImageVector = when (title) {
    "离线缓存" -> SettingsIcons.Download
    "历史记录" -> SettingsIcons.Home
    "我的收藏" -> SettingsIcons.Award
    "稍后再看" -> SettingsIcons.FastForward
    "游戏中心" -> SettingsIcons.Gamepad
    "个性装扮" -> SettingsIcons.Layers
    "我的钱包" -> SettingsIcons.Smartphone
    "我的直播" -> SettingsIcons.PlaySquare
    "创作中心" -> SettingsIcons.ListVideo
    "漫画" -> SettingsIcons.Rss
    "联系客服", "客服" -> SettingsIcons.MessageSquare
    "听视频" -> SettingsIcons.Headphones
    "设置" -> SettingsIcons.Sliders
    "BiliEnhancer" -> SettingsIcons.Sliders
    else -> SettingsIcons.LayoutDashboard
}
