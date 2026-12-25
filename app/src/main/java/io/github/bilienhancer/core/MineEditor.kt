package io.github.bilienhancer.core

/**
 * One edit of the hidden set: what it is [after], and the [writes] that save it. [seq] numbers the edits of one
 * controller in the order they were sent.
 */
class MineEditorChange(val after: Set<String>, val seq: Int = 0) {
    val writes: List<Write> = listOf(Write.Text(Features.MINE_PURIFY_HIDDEN, MineTargets.encode(after)))
}

/**
 * The state behind the editor of the Mine page: the hidden set, the edit or preview view, and the writes each
 * edit needs. An edit shows at once and every write carries the whole set, so the last write sent decides the config.
 * The controller keeps [saved], the set the config is known to hold. The caller reports each result in send order with
 * [textSaved] or [textRefused].
 */
class MineEditorController(
    snapshot: MineSnapshot,
    initial: Set<String>,
    private val readCurrent: (() -> Set<String>)? = null,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    /** The page the editor draws. It changes only through [useSnapshot], never the hidden set. */
    var snapshot: MineSnapshot = snapshot
        private set

    var hidden: Set<String> = MineTargets.parse(MineTargets.encode(initial))
        private set

    /** The hidden set the config holds as far as the results so far say; it starts as the set the editor opened with. */
    var saved: Set<String> = hidden
        private set

    var preview: Boolean = false

    private var sent = 0
    private var savedSeq = 0
    private var settledSeq = 0

    /** The sets edits replaced since [readCurrent] last answered something new, and when the last of those edits was saved. */
    private val replaced = HashSet<Set<String>>()
    private var savedAt = 0L

    /** Draws [next] from now on. A page captured later replaces the built-in one the editor started with. */
    fun useSnapshot(next: MineSnapshot) {
        snapshot = next
    }

    /**
     * Refreshes [hidden] and [saved] from [readCurrent] when no edit is in flight. True when the state changed. The config
     * reaches this process a moment after a save is confirmed, so a set the edits [replaced] is not news until [ARRIVAL_MS]
     * later.
     */
    fun refresh(): Boolean {
        if (sent > settledSeq) return false
        val reader = readCurrent ?: return false
        val live = MineTargets.parse(MineTargets.encode(reader()))
        if (live == hidden && live == saved) return false
        if (live in replaced && nowMs() - savedAt < ARRIVAL_MS) return false
        replaced.clear()
        saved = live
        hidden = live
        return true
    }

    fun blocks(): List<MineCanvasBlock> = MineLayout.of(snapshot, hidden, preview)

    /** Flips [token]. Null for a token that cannot be hidden. */
    fun toggle(token: String): MineEditorChange? {
        val hide = !MineLayout.isHidden(snapshot, hidden, token)
        return change(MineLayout.with(snapshot, sync(), token, hide))
    }

    /** The one-tap minimal preset. */
    fun minimal(): MineEditorChange? {
        sync()
        return change(MinePurifyPreset.minimalTokens(snapshot))
    }

    fun restoreAll(): MineEditorChange? {
        sync()
        return change(emptySet())
    }

    /** A section heading's 全藏 or 全显. */
    fun bulk(title: MineSectionTitle): MineEditorChange? {
        val base = sync()
        return change(title.toggled(base))
    }

    private fun sync(): Set<String> {
        refresh()
        return hidden
    }

    private fun change(next: Set<String>): MineEditorChange? {
        val clean = MineTargets.parse(MineTargets.encode(next))
        if (clean == hidden) return null
        val change = MineEditorChange(clean, seq = ++sent)
        replaced += hidden
        hidden = clean
        return change
    }

    /** The config now holds [change]'s set. */
    fun textSaved(change: MineEditorChange) {
        if (change.seq > settledSeq) settledSeq = change.seq
        if (change.seq <= savedSeq) return
        savedSeq = change.seq
        savedAt = nowMs()
        saved = change.after
    }

    /**
     * [change] was refused. Only the newest edit goes back to [saved]: a later one already carries the whole set and
     * decides the config on its own. True when the view changed.
     */
    fun textRefused(change: MineEditorChange): Boolean {
        if (change.seq > settledSeq) settledSeq = change.seq
        if (change.seq != sent || hidden == saved) return false
        hidden = saved
        return true
    }

    private companion object {
        const val ARRIVAL_MS = 3000L
    }
}
