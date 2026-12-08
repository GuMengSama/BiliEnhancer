package io.github.bilienhancer.hook

import io.github.bilienhancer.core.MineEditorChange
import io.github.bilienhancer.core.MineEditorController
import io.github.bilienhancer.core.MineSectionTitle

/**
 * One open in-host Mine page editor sheet. The [controller] belongs to the settings row and outlives the sheet, so a
 * sheet only attaches to it: [save] sends an edit's writes, [redraw] is the sheet's way to draw the controller's current
 * state again, and [closed] runs once the sheet is gone.
 */
class MineEditorSession(
    val controller: MineEditorController,
    val source: MineEditorSource,
    private val save: (MineEditorChange) -> Unit,
    private val closed: () -> Unit,
) {
    /** Draws the sheet again. Set by the sheet while it is open, a no-op before and after. */
    var redraw: () -> Unit = {}

    /** True when the editor draws the page the host built, false while it draws the built-in layout. */
    val live: Boolean get() = controller.snapshot.isLive

    fun toggle(token: String) = apply(controller.toggle(token))

    fun bulk(title: MineSectionTitle) = apply(controller.bulk(title))

    fun minimal() = apply(controller.minimal())

    fun restoreAll() = apply(controller.restoreAll())

    fun close() {
        redraw = {}
        closed()
    }

    private fun apply(change: MineEditorChange?) {
        if (change != null) save(change)
    }
}
