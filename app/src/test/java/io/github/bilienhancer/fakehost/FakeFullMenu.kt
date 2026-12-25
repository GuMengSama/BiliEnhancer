package io.github.bilienhancer.fakehost

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kntr.common.trio.vertex.VertexContext

/** The 更多 panel of the landscape full screen: the settings that open it, and the composables that draw it. */
class FakeFullMenu(val a: VertexContext)

@Composable
fun Panel(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier, content = content)

@Composable
fun Group(modifier: Modifier, rows: @Composable () -> Unit) = Column(modifier) { rows() }

@Composable
fun Link(
    title: String,
    icon: String,
    onClick: () -> Unit,
    modifier: Modifier,
    value: String = "",
    arrow: Boolean = true,
    contentDescription: String = "",
) = Row(modifier.clickable(onClick = onClick)) { BasicText(listOf(title, icon, value, arrow, contentDescription).joinToString("|")) }
