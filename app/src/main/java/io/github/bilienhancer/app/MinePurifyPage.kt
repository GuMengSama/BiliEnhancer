package io.github.bilienhancer.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.MineBlock
import io.github.bilienhancer.core.MinePurifyPreset
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.MineSnapshotGroup
import io.github.bilienhancer.core.MineSnapshotItem
import io.github.bilienhancer.core.MineTargets
import io.github.bilienhancer.core.minePurifySetting
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

private val minePurifyFeature: Feature
    get() = checkNotNull(Features.byKey(Features.MINE_PURIFY))

@Composable
fun MinePurifyPage(
    link: Link,
    snapshot: MineSnapshot,
    onBack: () -> Unit,
    onToggleFeature: (Boolean) -> Unit,
    onSaveHidden: (String) -> Unit,
) {
    val isConnected = link is Link.Connected
    val featureEnabled = link.isOn(minePurifyFeature)
    val hiddenRaw = link.text(minePurifySetting)
    val hiddenTokens = remember(hiddenRaw) { MineTargets.parse(hiddenRaw) }
    var previewMode by rememberSaveable { mutableStateOf(false) }

    fun applyHidden(next: Set<String>) {
        onSaveHidden(MineTargets.encode(next))
        if (isConnected && !featureEnabled && next.isNotEmpty()) onToggleFeature(true)
    }

    fun toggleToken(token: String) {
        val next = hiddenTokens.toMutableSet()
        if (token in next) next -= token else next += token
        applyHidden(next)
    }

    val hiddenCount = hiddenTokens.size
    val switchSummary = when {
        !isConnected -> "框架未连接，仅可预览"
        !featureEnabled -> "开启后隐藏所选模块"
        hiddenCount == 0 -> "未隐藏任何模块"
        else -> "已隐藏 $hiddenCount 项 · 立即生效"
    }

    Scaffold(topBar = { PageBar(title = "我的页面可视化净化", onBack = onBack) }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().overScrollVertical(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
        ) {
            item("control") {
                Card(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    SwitchPreference(
                        checked = featureEnabled,
                        onCheckedChange = onToggleFeature,
                        title = "启用我的页面净化",
                        summary = switchSummary,
                        enabled = isConnected,
                        startAction = { FeatureLeadingIcon(featureIcon(Features.MINE_PURIFY), enabled = isConnected) },
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusDot(if (snapshot.isLive) Tone.Good.color() else Tone.Info.color())
                        Text(
                            if (snapshot.isLive) "已同步哔哩哔哩真实页面" else "内置布局预览（打开一次哔哩哔哩「我的」页自动同步）",
                            fontSize = 12.5.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SegmentedPill("编辑视图", selected = !previewMode, enabled = true) { previewMode = false }
                        SegmentedPill("预览效果", selected = previewMode, enabled = true) { previewMode = true }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ActionPill(
                            "一键极简",
                            Modifier.weight(1f),
                            enabled = isConnected,
                        ) { applyHidden(MinePurifyPreset.minimalTokens(snapshot)) }
                        ActionPill(
                            "全部恢复",
                            Modifier.weight(1f),
                            enabled = isConnected && hiddenTokens.isNotEmpty(),
                        ) { applyHidden(emptySet()) }
                    }
                }
            }
            item("canvas-title") {
                SmallTitle(if (previewMode) "净化后效果预览" else "页面画布 · 点击模块切换隐藏")
            }
            item("canvas") {
                PhoneCanvasCard {
                    TopBarCanvas(snapshot, hiddenTokens, previewMode, isConnected, ::toggleToken)
                    UserAnchorRegion()
                    if (snapshot.hasVipBanner) {
                        val hidden = MineBlock.VIP_BANNER.token in hiddenTokens
                        if (!previewMode || !hidden) {
                            VipBannerCard(hidden, previewMode, isConnected) { toggleToken(MineBlock.VIP_BANNER.token) }
                        }
                    }
                    if (snapshot.hasLiveTip) {
                        val hidden = MineBlock.LIVE_TIP.token in hiddenTokens
                        if (!previewMode || !hidden) {
                            LiveTipCard(hidden, previewMode, isConnected) { toggleToken(MineBlock.LIVE_TIP.token) }
                        }
                    }
                    for (group in snapshot.groups) {
                        SnapshotGroupSection(
                            group,
                            hiddenTokens,
                            previewMode,
                            isConnected,
                            onToggleToken = ::toggleToken,
                            onApplyHidden = ::applyHidden,
                        )
                    }
                }
            }
            item("hint") {
                Text(
                    "「BiliEnhancer」与「设置」入口始终保留；改动保存后回到哔哩哔哩立即生效。",
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@Composable
private fun SegmentedPill(text: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MiuixTheme.colorScheme.primary.copy(alpha = 0.14f) else MiuixTheme.colorScheme.surfaceContainerHigh
    val fg = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(text, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, color = fg)
    }
}

@Composable
private fun ActionPill(text: String, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        text,
        onClick,
        modifier,
        enabled = enabled,
        cornerRadius = 12.dp,
        colors = ButtonDefaults.textButtonColors(color = CardDefaults.defaultColors().color, textColor = MiuixTheme.colorScheme.onSurface),
    )
}

@Composable
private fun PhoneCanvasCard(content: @Composable () -> Unit) {
    val border = if (isSystemInDarkTheme()) Color(0xFF3A3A42) else Color(0xFFE3E5EA)
    Card(
        Modifier
            .padding(horizontal = 12.dp)
            .border(1.dp, border, RoundedCornerShape(20.dp)),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            content()
        }
    }
}

@Composable
private fun TopBarCanvas(
    snapshot: MineSnapshot,
    hidden: Set<String>,
    previewMode: Boolean,
    enabled: Boolean,
    onToggle: (String) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        for (block in snapshot.topBar) {
            val token = block.token
            val isHidden = token in hidden
            if (previewMode && isHidden) continue
            TopBarChip(block, isHidden, previewMode, enabled) { onToggle(token) }
        }
    }
}

@Composable
private fun TopBarChip(block: MineBlock, hidden: Boolean, previewMode: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .padding(start = 6.dp)
            .mineHiddenOutline(hidden, previewMode)
            .clip(RoundedCornerShape(12.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (hidden && !previewMode) 0.55f else 1f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Icon(
                topBarIcon(block),
                contentDescription = null,
                Modifier.size(18.dp),
                tint = MiuixTheme.colorScheme.onSurface.copy(alpha = if (hidden && !previewMode) 0.45f else 0.9f),
            )
            if (hidden && !previewMode) HiddenBadge(Modifier.align(Alignment.TopEnd))
        }
        Text(
            block.shortTitle,
            Modifier.padding(top = 2.dp),
            fontSize = 10.5.sp,
            maxLines = 1,
            color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (hidden && !previewMode) 0.45f else 0.82f),
        )
    }
}

@Composable
private fun UserAnchorRegion() {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(48.dp)
                .background(MiuixTheme.colorScheme.surfaceContainerHighest, CircleShape),
        )
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                "哔哩哔哩用户 · Lv6",
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.78f),
            )
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                for (label in listOf("动态", "关注", "粉丝")) {
                    Text(label, fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        }
    }
}

@Composable
private fun VipBannerCard(hidden: Boolean, previewMode: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val bg = if (dark) Color(0xFF2F1A22) else Color(0xFFFFECF1)
    val accent = Color(0xFFFB7299)
    Box(
        Modifier
            .fillMaxWidth()
            .mineHiddenOutline(hidden, previewMode)
            .clip(RoundedCornerShape(14.dp))
            .background(bg.copy(alpha = if (hidden && !previewMode) 0.5f else 1f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("成为大会员", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = accent)
                Text("尊享体验等您开启", Modifier.padding(top = 2.dp), fontSize = 11.5.sp, color = accent.copy(alpha = 0.85f))
            }
            Text(
                "大会员中心",
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(accent)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
        }
        if (hidden && !previewMode) {
            Text(
                "已隐藏",
                Modifier
                    .align(Alignment.TopEnd)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MiuixTheme.colorScheme.error.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                fontSize = 10.sp,
                color = MiuixTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun LiveTipCard(hidden: Boolean, previewMode: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .mineHiddenOutline(hidden, previewMode)
            .clip(RoundedCornerShape(12.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (hidden && !previewMode) 0.55f else 1f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            "直播提醒横幅",
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (hidden && !previewMode) 0.45f else 0.88f),
            textDecoration = if (hidden && !previewMode) TextDecoration.LineThrough else null,
        )
    }
}

@Composable
private fun SnapshotGroupSection(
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
            CreatorBannerCard(group, isHidden, previewMode, connected) { onToggleToken(token) }
        }
        group.gwType == 1 -> {
            val token = MineBlock.COMPOSE.token
            val isHidden = token in hidden
            if (previewMode && isHidden) return
            SpecialCard(group, "推荐更新卡片", isHidden, previewMode, connected) { onToggleToken(token) }
        }
        group.moduleType == 3 -> {
            val token = MineBlock.NOTICE.token
            val isHidden = token in hidden
            if (previewMode && isHidden) return
            SpecialCard(group, "运营通知卡片", isHidden, previewMode, connected) { onToggleToken(token) }
        }
        (group.style == 1 || group.style == 3) && group.items.isNotEmpty() -> {
            if (previewMode && group.moduleType == 1 && MineBlock.CREATOR.token in hidden) return
            val hideable = group.items.filter { !isProtectedItem(it) }
            if (previewMode && hideable.isNotEmpty() && hideable.all { it.token in hidden }) return
            GridSection(group, hidden, previewMode, connected, onToggleToken, onApplyHidden)
        }
        group.style == 2 -> ListSection(group, hidden, previewMode, connected, onToggleToken, onApplyHidden)
    }
}

@Composable
private fun CreatorBannerCard(group: MineSnapshotGroup, hidden: Boolean, previewMode: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val accent = Color(0xFFFB7299)
    Box(
        Modifier
            .fillMaxWidth()
            .mineHiddenOutline(hidden, previewMode)
            .clip(RoundedCornerShape(14.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (hidden && !previewMode) 0.55f else 1f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(12.dp),
    ) {
        Column {
            Text("UP", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = accent)
            Text(
                group.bannerTitle.ifBlank { "发布你的第一个视频" },
                Modifier.padding(top = 4.dp),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Text(
                group.bannerSubtitle,
                Modifier.padding(top = 2.dp),
                fontSize = 11.5.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(
                group.buttonText.ifBlank { "有奖发布" },
                Modifier
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(accent)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                fontSize = 11.sp,
                color = Color.White,
            )
        }
        if (hidden && !previewMode) HiddenLabel(Modifier.align(Alignment.TopEnd))
    }
}

@Composable
private fun SpecialCard(
    group: MineSnapshotGroup,
    fallbackTitle: String,
    hidden: Boolean,
    previewMode: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val title = group.bannerTitle.ifBlank { group.title.ifBlank { fallbackTitle } }
    Box(
        Modifier
            .fillMaxWidth()
            .mineHiddenOutline(hidden, previewMode)
            .clip(RoundedCornerShape(12.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (hidden && !previewMode) 0.55f else 1f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(12.dp),
    ) {
        Text(
            title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (hidden && !previewMode) 0.45f else 0.9f),
        )
        if (hidden && !previewMode) HiddenLabel(Modifier.align(Alignment.TopEnd))
    }
}

@Composable
private fun GridSection(
    group: MineSnapshotGroup,
    hidden: Set<String>,
    previewMode: Boolean,
    connected: Boolean,
    onToggleToken: (String) -> Unit,
    onApplyHidden: (Set<String>) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        SectionHeader(group, hidden, connected, previewMode, onApplyHidden)
        for (rowItems in group.items.chunked(4)) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                for (item in rowItems) {
                    val token = item.token
                    val isHidden = token != null && token in hidden
                    val protected = isProtectedItem(item)
                    if (previewMode && isHidden) {
                        Spacer(Modifier.weight(1f))
                        continue
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                        if (token != null && !protected) {
                            GridTile(item, isHidden, previewMode, connected) { onToggleToken(token) }
                        } else {
                            GridTile(item, hidden = false, previewMode, enabled = false, onClick = {})
                        }
                    }
                }
                repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun GridTile(item: MineSnapshotItem, hidden: Boolean, previewMode: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val protected = isProtectedItem(item)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .mineHiddenOutline(hidden, previewMode)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled && !protected, onClick = onClick)
            .padding(vertical = 4.dp),
    ) {
        Box {
            Box(
                Modifier
                    .size(36.dp)
                    .background(
                        MiuixTheme.colorScheme.primary.copy(alpha = if (hidden && !previewMode) 0.08f else 0.12f),
                        RoundedCornerShape(10.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    mineItemIcon(item.title),
                    contentDescription = null,
                    Modifier.size(20.dp),
                    tint = MiuixTheme.colorScheme.primary.copy(alpha = if (hidden && !previewMode) 0.4f else 0.95f),
                )
            }
            if (hidden && !previewMode) HiddenBadge(Modifier.align(Alignment.TopEnd))
        }
        Text(
            item.title,
            Modifier.padding(top = 4.dp),
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            textDecoration = if (hidden && !previewMode) TextDecoration.LineThrough else null,
            color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (hidden && !previewMode) 0.42f else 0.88f),
        )
        if (protected) {
            Text("保护", fontSize = 9.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun ListSection(
    group: MineSnapshotGroup,
    hidden: Set<String>,
    previewMode: Boolean,
    connected: Boolean,
    onToggleToken: (String) -> Unit,
    onApplyHidden: (Set<String>) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        SectionHeader(group, hidden, connected, previewMode, onApplyHidden)
        val visibleItems = group.items.filter { item ->
            val token = item.token
            val isHidden = token != null && token in hidden
            !previewMode || isProtectedItem(item) || !isHidden
        }
        visibleItems.forEachIndexed { index, item ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 4.dp))
            ListRow(item, hidden, previewMode, connected, onToggleToken)
        }
    }
}

@Composable
private fun ListRow(
    item: MineSnapshotItem,
    hidden: Set<String>,
    previewMode: Boolean,
    connected: Boolean,
    onToggleToken: (String) -> Unit,
) {
    val token = item.token
    val protected = isProtectedItem(item)
    val isHidden = token != null && token in hidden
    Row(
        Modifier
            .fillMaxWidth()
            .mineHiddenOutline(isHidden && !protected, previewMode)
            .clickable(enabled = connected && !protected && token != null) {
                if (token != null) onToggleToken(token)
            }
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            mineItemIcon(item.title),
            contentDescription = null,
            Modifier.size(20.dp),
            tint = MiuixTheme.colorScheme.onSurface.copy(alpha = if (isHidden && !previewMode) 0.4f else 0.82f),
        )
        Text(
            item.title,
            Modifier.padding(start = 10.dp).weight(1f),
            fontSize = 14.sp,
            textDecoration = if (isHidden && !previewMode) TextDecoration.LineThrough else null,
            color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (isHidden && !previewMode) 0.42f else 0.92f),
        )
        when {
            protected -> StatusChip("受保护", MiuixTheme.colorScheme.onSurfaceVariantSummary)
            isHidden && !previewMode -> StatusChip("已隐藏", MiuixTheme.colorScheme.error)
            else -> Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                Modifier.size(18.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
private fun SectionHeader(
    group: MineSnapshotGroup,
    hidden: Set<String>,
    connected: Boolean,
    previewMode: Boolean,
    onApplyHidden: (Set<String>) -> Unit,
) {
    if (group.title.isBlank()) return
    val hideableTokens = hideableTokensInGroup(group)
    val allHidden = hideableTokens.isNotEmpty() && hideableTokens.all { it in hidden }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(group.title, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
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
                color = MiuixTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun StatusChip(text: String, color: Color) {
    Text(
        text,
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        fontSize = 10.sp,
        color = color,
    )
}

@Composable
private fun HiddenLabel(modifier: Modifier = Modifier) {
    Text(
        "已隐藏",
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MiuixTheme.colorScheme.error.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        fontSize = 10.sp,
        color = MiuixTheme.colorScheme.error,
    )
}

@Composable
private fun HiddenBadge(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(12.dp)
            .background(MiuixTheme.colorScheme.error, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Close, contentDescription = null, Modifier.size(8.dp), tint = Color.White)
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

private fun Modifier.mineHiddenOutline(hidden: Boolean, previewMode: Boolean): Modifier {
    if (!hidden || previewMode) return this
    val error = Color(0xFFE85D6C)
    return drawBehind {
        val stroke = Stroke(
            width = 1.2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 5f)),
        )
        drawRoundRect(
            error.copy(alpha = 0.55f),
            cornerRadius = CornerRadius(10.dp.toPx()),
            style = stroke,
        )
    }
}

private fun topBarIcon(block: MineBlock): ImageVector = when (block) {
    MineBlock.CAST -> SettingsIcons.PictureInPicture
    MineBlock.SCAN -> SettingsIcons.Search
    MineBlock.THEME -> SettingsIcons.Layers
    MineBlock.DARK_MODE -> SettingsIcons.PauseCircle
    MineBlock.MESSAGE -> Icons.Rounded.Notifications
    MineBlock.ANSWER -> SettingsIcons.Award
    else -> SettingsIcons.Sliders
}

private fun mineItemIcon(title: String): ImageVector = when (title) {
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