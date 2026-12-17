package io.github.bilienhancer.core

/**
 * Global spacing tokens in dp, all on a 4 dp grid, shared by the Compose pages (`Spacing.INSET.dp`) and the
 * views injected into the host (`dp(Spacing.INSET)`).
 *
 * Values follow Gestalt proximity: the closer two things are related, the smaller the gap between them, so each
 * level of nesting reads as one group. A container's inset is larger than any gap inside it, so its content
 * groups to it (common region), and an outer container's inset is larger than an inner one's.
 *
 * Pick a token by the relation between the two things, never by the number you want.
 */
object Spacing {
    /** Inside one element: a glyph and its label, a dot and its text, a title and its own subtitle, a badge's side inset. */
    const val TIGHT = 4

    /** Between elements of one group: chips, sibling buttons, a field and its hint or error, a control's vertical inset. */
    const val RELATED = 8

    /** Between parts of one component: a leading icon and the text it heads, a body and its action row, a control's side inset. */
    const val PART = 12

    /** Content inset of a card, a row, or a bar. */
    const val INSET = 16

    /** Content inset of a dialog or a sheet, which hold cards and rows; matches the title inset of miuix and host dialogs so content lines up under it. */
    const val SURFACE = 24

    /** Between sections of a page, and after the last one. */
    const val SECTION = 24

    /** Screen edge to card, and card to card. The card's own background already groups its content, so this stays below [INSET]. */
    const val GUTTER = 12
}
