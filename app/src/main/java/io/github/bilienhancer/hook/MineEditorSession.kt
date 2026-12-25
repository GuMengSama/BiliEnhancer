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
    private val onSnapshot: () -> Unit = {},
) {
    /** Draws the sheet again. Set by the sheet while it is open, a no-op before and after. */
    var redraw: () -> Unit = {}

    /** True when the editor draws the page the host built, false while it draws the built-in layout. */
    val live: Boolean get() = controller.snapshot.isLive

    /** True while the module app is being asked for the page it stored. */
    var loading: Boolean = false
        private set

    /** True when the sheet draws the built-in layout and no stored page is on its way. */
    val unsynced: Boolean get() = !live && !loading

    /**
     * Asks for the page the module app stored when this process has not built the page yet. The built-in layout shows
     * until it arrives, and the controller keeps the page for the next sheet even when this one is closed by then.
     */
    fun loadStored() {
        if (live || loading) return
        loading = true
        source.stored { page ->
            loading = false
            if (page != null && !live) {
                controller.useSnapshot(page)
                onSnapshot()
            }
            redraw()
        }
    }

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
