package io.github.bilienhancer.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.MinePurifyPreset
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.MineTargets
import io.github.bilienhancer.core.minePurifySetting
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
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
                MineCanvas(
                    snapshot,
                    hiddenTokens,
                    previewMode,
                    isConnected,
                    onToggleToken = ::toggleToken,
                    onApplyHidden = ::applyHidden,
                )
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
