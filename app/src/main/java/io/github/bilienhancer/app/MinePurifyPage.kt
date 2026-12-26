package io.github.bilienhancer.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import io.github.bilienhancer.core.MineLayout
import io.github.bilienhancer.core.MinePurifyPreset
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.MineTargets
import io.github.bilienhancer.core.Spacing
import io.github.bilienhancer.core.minePurifySetting
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

@Composable
fun MinePurifyPage(
    link: Link,
    snapshot: MineSnapshot,
    onBack: () -> Unit,
    onSaveHidden: (String) -> Unit,
) {
    val isConnected = link is Link.Connected
    val hiddenRaw = link.text(minePurifySetting)
    val hiddenTokens = remember(hiddenRaw) { MineTargets.parse(hiddenRaw) }
    var previewMode by rememberSaveable { mutableStateOf(false) }

    fun applyHidden(next: Set<String>) {
        if (previewMode) return
        onSaveHidden(MineTargets.encode(next))
    }

    fun toggleToken(token: String) {
        applyHidden(MineLayout.with(snapshot, hiddenTokens, token, hide = !MineLayout.isHidden(snapshot, hiddenTokens, token)))
    }

    Scaffold(topBar = { PageBar(title = "自定义「我的」页面", onBack = onBack) }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().overScrollVertical(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + Spacing.SECTION.dp,
            ),
        ) {
            item("control") {
                Card(Modifier.padding(start = Spacing.GUTTER.dp, top = Spacing.GUTTER.dp, end = Spacing.GUTTER.dp), insideMargin = PaddingValues(Spacing.INSET.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = Spacing.PART.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusDot(if (snapshot.isLive) Tone.Good.color() else Tone.Info.color())
                        Text(
                            when {
                                !isConnected -> "框架未连接，仅可预览"
                                snapshot.isLive -> "已同步"
                                else -> "未同步，打开一次「我的」页即可"
                            },
                            fontSize = 12.5.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = Spacing.RELATED.dp),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp),
                    ) {
                        SegmentedPill("编辑视图", selected = !previewMode, enabled = true) { previewMode = false }
                        SegmentedPill("预览效果", selected = previewMode, enabled = true) { previewMode = true }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp),
                    ) {
                        ActionPill(
                            "一键极简",
                            Modifier.weight(1f),
                            enabled = isConnected && !previewMode,
                        ) { applyHidden(MinePurifyPreset.minimalTokens(snapshot)) }
                        ActionPill(
                            "全部恢复",
                            Modifier.weight(1f),
                            enabled = isConnected && !previewMode && hiddenTokens.isNotEmpty(),
                        ) { applyHidden(emptySet()) }
                    }
                }
            }
            item("canvas-title") {
                SectionTitle(if (previewMode) "" else "点击模块切换隐藏")
            }
            item("canvas") {
                AnimatedContent(
                    targetState = previewMode,
                    transitionSpec = {
                        (fadeIn(tween(200)) togetherWith fadeOut(tween(150))).using(SizeTransform { _, _ -> tween(200) })
                    },
                    label = "Mine preview",
                ) { preview ->
                    MineCanvas(
                        snapshot,
                        hiddenTokens,
                        preview,
                        isConnected,
                        onToggleToken = ::toggleToken,
                        onApplyHidden = ::applyHidden,
                    )
                }
            }
        }
    }
}

@Composable
private fun SegmentedPill(text: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val duration = if (selected) 200 else 150
    val bg by animateColorAsState(if (selected) colors.primary.copy(alpha = 0.14f) else colors.surfaceContainerHigh, tween(duration))
    val fg by animateColorAsState(if (selected) colors.primary else colors.onSurfaceVariantSummary, tween(duration))
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Spacing.PART.dp, vertical = Spacing.RELATED.dp),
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
