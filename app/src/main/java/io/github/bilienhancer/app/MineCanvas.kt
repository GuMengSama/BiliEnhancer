package io.github.bilienhancer.app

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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bilienhancer.core.MineBlock
import io.github.bilienhancer.core.MineIcons
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.MineSnapshotGroup
import io.github.bilienhancer.core.MineSnapshotItem
import io.github.bilienhancer.core.MineTargets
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
    Column(
        Modifier
            .padding(horizontal = 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surface)
            .padding(bottom = 12.dp),
    ) {
        TopBar(p, snapshot, hidden, previewMode, connected, onToggleToken)
        HostHeader(p)
        if (snapshot.hasVipBanner) {
            val isHidden = MineBlock.VIP_BANNER.token in hidden
            if (!previewMode || !isHidden) {
                VipBanner(p, isHidden && !previewMode, connected) { onToggleToken(MineBlock.VIP_BANNER.token) }
            }
        }
        if (snapshot.hasLiveTip) {
            val isHidden = MineBlock.LIVE_TIP.token in hidden
            if (!previewMode || !isHidden) {
                LiveTip(p, isHidden && !previewMode, connected) { onToggleToken(MineBlock.LIVE_TIP.token) }
            }
        }
        for (group in snapshot.groups) {
            GroupSection(p, group, hidden, previewMode, connected, onToggleToken, onApplyHidden)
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
    Box(modifier) {
        Box(Modifier.fillMaxSize().alpha(if (marked) HIDDEN_ALPHA else 1f), contentAlignment = contentAlignment) { content() }
        if (marked) {
            Text(
                "已隐藏",
                Modifier
                    .align(Alignment.TopEnd)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF999999))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
                fontSize = 9.sp,
                color = Color.White,
            )
        }
    }
}

private fun strike(marked: Boolean): TextDecoration? = if (marked) TextDecoration.LineThrough else null

@Composable
private fun TopBar(
    p: HostPalette,
    snapshot: MineSnapshot,
    hidden: Set<String>,
    previewMode: Boolean,
    enabled: Boolean,
    onToggle: (String) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
        for (block in snapshot.topBar) {
            val token = block.token
            val isHidden = token in hidden
            if (previewMode && isHidden) continue
            Hideable(
                marked = isHidden && !previewMode,
                modifier = Modifier.size(42.dp).clickable(enabled = enabled) { onToggle(token) },
                contentAlignment = Alignment.Center,
            ) {
                HostIcon(MineIcons.topKey(block), 42.dp, topBarFallback(block), p.text, fallbackSize = 24.dp)
            }
        }
    }
}

/** The signed-in header as a placeholder: the real one holds the account's own data. */
@Composable
private fun HostHeader(p: HostPalette) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(60.dp).background(p.avatar, CircleShape))
        Column(Modifier.padding(start = 16.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.clip(RoundedCornerShape(4.dp)).background(p.chip).padding(start = 8.dp, top = 3.dp, end = 4.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("哔哩哔哩用户", fontSize = 16.sp, color = p.text)
                Chevron(p, 16)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "正式会员",
                    Modifier.border(1.dp, p.pink, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                    fontSize = 11.sp,
                    color = p.pink,
                )
                Spacer(Modifier.weight(1f))
                Text("空间", fontSize = 14.sp, color = p.secondary)
                Chevron(p, 16)
            }
            Text("B币：-  硬币：-", fontSize = 12.sp, color = p.secondary)
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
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
        Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().height(54.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            Modifier.fillMaxSize().background(p.vipBackground).padding(start = 12.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(18.dp).background(p.pink, CircleShape), contentAlignment = Alignment.Center) {
                        Text("大", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                    Text("成为大会员", Modifier.padding(start = 4.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.pink, textDecoration = strike(marked))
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
        Modifier.height(30.dp).clip(RoundedCornerShape(15.dp)).background(p.pink).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) Icon(leading, contentDescription = null, Modifier.padding(end = 4.dp).size(16.dp), tint = Color.White)
        Text(text, fontSize = fontSize, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
    }
}

@Composable
private fun LiveTip(p: HostPalette, marked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Hideable(
        marked,
        Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(Modifier.fillMaxWidth().background(p.vipBackground).padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("直播提醒横幅", Modifier.weight(1f), fontSize = 14.sp, color = p.text, textDecoration = strike(marked))
            Chevron(p, 16)
        }
    }
}

@Composable
private fun GroupSection(
    p: HostPalette,
    group: MineSnapshotGroup,
    hidden: Set<String>,
    previewMode: Boolean,
    connected: Boolean,
    onToggleToken: (String) -> Unit,
    onApplyHidden: (Set<String>) -> Unit,
) {
    when {
        group.moduleType == 1 && group.items.isEmpty() -> {
            val token = MineBlock.CREATOR.token
            val isHidden = token in hidden
            if (previewMode && isHidden) return
            CreatorBanner(p, group, isHidden && !previewMode, connected) { onToggleToken(token) }
        }
        group.gwType == 1 -> {
            val token = MineBlock.COMPOSE.token
            val isHidden = token in hidden
            if (previewMode && isHidden) return
            SpecialCard(p, group, "推荐更新卡片", isHidden && !previewMode, connected) { onToggleToken(token) }
        }
        group.moduleType == 3 -> {
            val token = MineBlock.NOTICE.token
            val isHidden = token in hidden
            if (previewMode && isHidden) return
            SpecialCard(p, group, "运营通知卡片", isHidden && !previewMode, connected) { onToggleToken(token) }
        }
        (group.style == 1 || group.style == 3) && group.items.isNotEmpty() -> {
            if (previewMode && group.moduleType == 1 && MineBlock.CREATOR.token in hidden) return
            val hideable = group.items.filter { !isProtectedItem(it) }
            if (previewMode && hideable.isNotEmpty() && hideable.all { it.token in hidden }) return
            GridSection(p, group, hidden, previewMode, connected, onToggleToken, onApplyHidden)
        }
        group.style == 2 -> ListSection(p, group, hidden, previewMode, connected, onToggleToken, onApplyHidden)
    }
}

@Composable
private fun CreatorBanner(p: HostPalette, group: MineSnapshotGroup, marked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Hideable(marked, Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().clip(shape).clickable(enabled = enabled, onClick = onClick)) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(Brush.horizontalGradient(0.55f to p.surface, 1f to p.creatorGlow))
                .border(1.dp, p.creatorBorder, shape)
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "UP",
                        Modifier.clip(RoundedCornerShape(3.dp)).background(p.pink).padding(horizontal = 4.dp, vertical = 1.dp),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        group.bannerTitle.ifBlank { "发布你的第一个视频" },
                        Modifier.padding(start = 6.dp),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = p.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textDecoration = strike(marked),
                    )
                }
                if (group.bannerSubtitle.isNotBlank()) {
                    Text(group.bannerSubtitle, fontSize = 13.sp, color = p.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            PinkPill(p, group.buttonText.ifBlank { "有奖发布" }, 15.sp, SettingsIcons.Upload)
        }
    }
}

@Composable
private fun SpecialCard(p: HostPalette, group: MineSnapshotGroup, fallbackTitle: String, marked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val title = group.bannerTitle.ifBlank { group.title.ifBlank { fallbackTitle } }
    Hideable(
        marked,
        Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, onClick = onClick),
    ) {
        Text(
            title,
            Modifier.fillMaxWidth().background(p.chip).padding(14.dp),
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
    group: MineSnapshotGroup,
    hidden: Set<String>,
    connected: Boolean,
    previewMode: Boolean,
    onApplyHidden: (Set<String>) -> Unit,
) {
    if (group.title.isBlank()) return
    val hideableTokens = hideableTokensInGroup(group)
    val allHidden = hideableTokens.isNotEmpty() && hideableTokens.all { it in hidden }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 20.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(group.title, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text)
        if (!previewMode && connected && hideableTokens.isNotEmpty()) {
            Text(
                if (allHidden) "全显" else "全藏",
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        val next = hidden.toMutableSet()
                        if (allHidden) next -= hideableTokens else next += hideableTokens
                        onApplyHidden(next)
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                fontSize = 12.sp,
                color = p.pink,
            )
        }
    }
}

@Composable
private fun GridSection(
    p: HostPalette,
    group: MineSnapshotGroup,
    hidden: Set<String>,
    previewMode: Boolean,
    connected: Boolean,
    onToggleToken: (String) -> Unit,
    onApplyHidden: (Set<String>) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = if (group.title.isBlank()) 8.dp else 0.dp)) {
        SectionTitle(p, group, hidden, connected, previewMode, onApplyHidden)
        val shown = if (previewMode) group.items.filter { isProtectedItem(it) || it.token?.let { token -> token in hidden } != true } else group.items
        for (rowItems in shown.chunked(4)) {
            Row(Modifier.fillMaxWidth()) {
                for (item in rowItems) {
                    val token = item.token
                    val marked = !previewMode && token != null && token in hidden
                    val tappable = connected && token != null && !isProtectedItem(item)
                    Box(Modifier.weight(1f)) {
                        GridTile(p, item, marked) { if (tappable && token != null) onToggleToken(token) }
                    }
                }
                repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun GridTile(p: HostPalette, item: MineSnapshotItem, marked: Boolean, onClick: () -> Unit) {
    val clickable = !isProtectedItem(item)
    Hideable(
        marked,
        Modifier.fillMaxWidth().height(64.dp).clickable(enabled = clickable, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            HostIcon(item.icon, 24.dp, itemFallback(item.title), p.pink)
            Text(
                item.title,
                Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                textDecoration = strike(marked),
                color = p.text,
            )
        }
    }
}

@Composable
private fun ListSection(
    p: HostPalette,
    group: MineSnapshotGroup,
    hidden: Set<String>,
    previewMode: Boolean,
    connected: Boolean,
    onToggleToken: (String) -> Unit,
    onApplyHidden: (Set<String>) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        SectionTitle(p, group, hidden, connected, previewMode, onApplyHidden)
        for (item in group.items) {
            val token = item.token
            val isHidden = token != null && token in hidden
            if (previewMode && isHidden && !isProtectedItem(item)) continue
            ListRow(p, item, marked = isHidden && !previewMode && !isProtectedItem(item), enabled = connected && token != null) {
                if (token != null) onToggleToken(token)
            }
        }
    }
}

@Composable
private fun ListRow(p: HostPalette, item: MineSnapshotItem, marked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Hideable(
        marked,
        Modifier.fillMaxWidth().height(56.dp).clickable(enabled = enabled && !isProtectedItem(item), onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            HostIcon(item.icon, 22.dp, itemFallback(item.title), p.text)
            Text(
                item.title,
                Modifier.padding(start = 12.dp).weight(1f),
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textDecoration = strike(marked),
                color = p.text,
            )
            Chevron(p, 18)
        }
    }
}

private fun hideableTokensInGroup(group: MineSnapshotGroup): Set<String> {
    if (group.moduleType == 1 && group.items.isEmpty()) return setOf(MineBlock.CREATOR.token)
    return group.items.mapNotNull { item ->
        if (isProtectedItem(item)) null else item.token
    }.toSet()
}

private fun isProtectedItem(item: MineSnapshotItem): Boolean =
    item.protected || MineTargets.isProtectedUri(item.uri)

private fun topBarFallback(block: MineBlock): ImageVector = when (block) {
    MineBlock.CAST -> SettingsIcons.PictureInPicture
    MineBlock.SCAN -> SettingsIcons.Search
    MineBlock.THEME -> SettingsIcons.Layers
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
