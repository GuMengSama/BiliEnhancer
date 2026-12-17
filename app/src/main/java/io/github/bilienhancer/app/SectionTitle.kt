package io.github.bilienhancer.app

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.bilienhancer.core.Spacing
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** A page section's title: [Spacing.SECTION] after the section above and [Spacing.RELATED] before its own card, so it groups with what follows. */
@Composable
fun SectionTitle(text: String, textColor: Color = MiuixTheme.colorScheme.onBackgroundVariant) {
    val side = (Spacing.GUTTER + Spacing.INSET).dp
    SmallTitle(
        text,
        textColor = textColor,
        insideMargin = PaddingValues(start = side, top = Spacing.SECTION.dp, end = side, bottom = Spacing.RELATED.dp),
    )
}
