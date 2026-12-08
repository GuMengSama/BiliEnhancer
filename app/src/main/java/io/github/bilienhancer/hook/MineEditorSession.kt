package io.github.bilienhancer.hook

import io.github.bilienhancer.core.MineEditorChange
import io.github.bilienhancer.core.MineEditorController
import io.github.bilienhancer.core.MineSectionTitle

/**
 * One open in-host Mine page editor: the [controller] it edits, where its icons come from, and what saving an edit
 * does. [save] sends an edit's writes and calls its `redraw` when the save is refused and the edit was taken back;
 * [closed] runs once the editor is gone.
 */
class MineEditorSession(
    val controller: MineEditorController,
    val source: MineEditorSource,
    val live: Boolean,
    private val save: (MineEditorChange, redraw: () -> Unit) -> Unit,
    private val closed: () -> Unit,
) {
    fun toggle(token: String, redraw: () -> Unit) = apply(controller.toggle(token), redraw)

    fun bulk(title: MineSectionTitle, redraw: () -> Unit) = apply(controller.bulk(title), redraw)

    fun minimal(redraw: () -> Unit) = apply(controller.minimal(), redraw)

    fun restoreAll(redraw: () -> Unit) = apply(controller.restoreAll(), redraw)

    fun close() = closed()

    private fun apply(change: MineEditorChange?, redraw: () -> Unit) {
        if (change != null) save(change, redraw)
    }
}
