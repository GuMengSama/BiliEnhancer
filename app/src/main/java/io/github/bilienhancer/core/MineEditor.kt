package io.github.bilienhancer.core

/**
 * One edit of the hidden set: what it was [before], what it is [after], and the [writes] that save it. [seq] numbers the
 * edits of one controller in the order they were sent.
 */
class MineEditorChange(val before: Set<String>, val after: Set<String>, val enablesFeature: Boolean, val seq: Int = 0) {
    val writes: List<Write> =
        listOfNotNull(
            Write.Text(Features.MINE_PURIFY_HIDDEN, MineTargets.encode(after)),
            if (enablesFeature) Write.Flag(Features.MINE_PURIFY, true) else null,
        )
}

/**
 * The state behind a visual editor of the Mine page: the hidden set, the edit or preview view, and the writes each
 * edit needs. An edit shows at once and every write carries the whole set, so the last write sent decides the config.
 * The controller keeps [saved], the set the config is known to hold. The caller reports each result in send order with
 * [textSaved], [textRefused], [flagSaved] or [flagRefused].
 */
class MineEditorController(snapshot: MineSnapshot, initial: Set<String>, private var featureOn: Boolean) {
    /** The page the editor draws. It changes only through [useSnapshot], never the hidden set. */
    var snapshot: MineSnapshot = snapshot
        private set

    var hidden: Set<String> = MineTargets.parse(MineTargets.encode(initial))
        private set

    /** The hidden set the config holds as far as the results so far say; it starts as the set the editor opened with. */
    var saved: Set<String> = hidden
        private set

    var preview: Boolean = false

    val summary: String get() = minePurifySummary(MineTargets.encode(hidden))

    private var sent = 0
    private var savedSeq = 0
    private var featureSaved = featureOn
    private var flagSeq = 0

    /** Draws [next] from now on. A page captured later replaces the built-in one the editor started with. */
    fun useSnapshot(next: MineSnapshot) {
        snapshot = next
    }

    fun blocks(): List<MineCanvasBlock> = MineLayout.of(snapshot, hidden, preview)

    /** Flips [token]. Null for a token that cannot be hidden. */
    fun toggle(token: String): MineEditorChange? =
        change(if (token in hidden) hidden - token else hidden + token)

    /** The one-tap minimal preset. */
    fun minimal(): MineEditorChange? = change(MinePurifyPreset.minimalTokens(snapshot))

    fun restoreAll(): MineEditorChange? = change(emptySet())

    /** A section heading's 全藏 or 全显. */
    fun bulk(title: MineSectionTitle): MineEditorChange? = change(title.toggled(hidden))

    private fun change(next: Set<String>): MineEditorChange? {
        val clean = MineTargets.parse(MineTargets.encode(next))
        if (clean == hidden) return null
        val change = MineEditorChange(hidden, clean, enablesFeature = !featureOn && clean.isNotEmpty(), seq = ++sent)
        hidden = clean
        if (change.enablesFeature) {
            featureOn = true
            flagSeq = change.seq
        }
        return change
    }

    /** The config now holds [change]'s set. */
    fun textSaved(change: MineEditorChange) {
        if (change.seq <= savedSeq) return
        savedSeq = change.seq
        saved = change.after
    }

    /**
     * [change] was refused. Only the newest edit goes back to [saved]: a later one already carries the whole set and
     * decides the config on its own. True when the view changed.
     */
    fun textRefused(change: MineEditorChange): Boolean {
        if (change.seq != sent || hidden == saved) return false
        hidden = saved
        return true
    }

    /** The user switched the feature to [on] outside the editor, so edits ask for it from that state and no edit's flag result counts. */
    fun featureSwitched(on: Boolean) {
        featureOn = on
        featureSaved = on
        flagSeq = 0
    }

    /** The feature is on now, so no later edit asks for it. */
    fun flagSaved(change: MineEditorChange) {
        if (change.seq == flagSeq) featureSaved = true
    }

    /** The feature could not be turned on, so the next nonempty edit asks again, unless a newer switch is on its way. */
    fun flagRefused(change: MineEditorChange) {
        if (change.seq == flagSeq) featureOn = featureSaved
    }
}
