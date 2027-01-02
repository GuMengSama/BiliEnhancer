package io.github.bilienhancer.fakehost

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter

/** The composables of the 更多 panel until 9.23, whose links take a painter that replaces the named icon. */
@Composable
fun PainterGroup(modifier: Modifier, rows: @Composable () -> Unit) = Column(modifier) { rows() }

@Composable
fun PainterLink(
    title: String,
    icon: String,
    onClick: () -> Unit,
    modifier: Modifier,
    value: String = "",
    arrow: Boolean = true,
    contentDescription: String = "",
    painter: Painter? = null,
) = Row(modifier.clickable(onClick = onClick)) {
    BasicText(listOf(title, if (painter == null) icon else "painter", value, arrow, contentDescription).joinToString("|"))
}
