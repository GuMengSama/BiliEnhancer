package io.github.bilienhancer.core

/** Shows the module's entries, such as 「视频数据」 and 「空降助手」, in a video page. */
interface VideoEntries {
    /** What [view] shows instead of [text]: a description with the entries behind it, or a title with its badge. Null to leave it. */
    fun rewrite(view: Any, text: CharSequence): CharSequence?

    /** Adds the entries to the 更多 panel [menu] just filled. */
    fun addTo(menu: Any)

    /** Opens the entry behind [item], tapped in the panel of [click]. False when the item is the host's own. */
    fun open(click: Any, item: Any): Boolean

    /** [settings] builds its 更多 panel of the landscape full screen, which [close] closes. */
    fun fullMenu(settings: Any, close: Any)

    /** What that panel, laid out by [layout], holds instead of [content]: the entries behind it. Null to leave it. */
    fun fullMenuContent(layout: Class<*>, content: Any): Any?
}

object VideoEntriesHost {
    /** Set once by the host runtime before the hooks install. */
    @Volatile var entries: VideoEntries? = null
}

/** Android's own method, so it has no fingerprint. */
internal val SET_TEXT = MethodRef("android.widget.TextView", "setText", listOf("java.lang.CharSequence", "android.widget.TextView\$BufferType"))

/**
 * For every feature with an entry. The old page takes the entries in the description, the new one in its 更多 panel. Both
 * pages' titles are followed here, so that the badge finds a title that was there before 空降助手 was turned on.
 */
internal val videoEntryRules = listOf(
    newTitleRule { loader, args -> SponsorSkip.players?.titled(loader, args) },
    Rule.Method(SET_TEXT) { call ->
        val text = call.args[0] as? CharSequence
        val rewritten = if (text == null) null else VideoEntriesHost.entries?.rewrite(checkNotNull(call.receiver), text)
        if (rewritten == null) Outcome.Proceed else Outcome.Rewrite(listOf(rewritten, call.args[1]))
    },
    Rule.Method(NewPage.menu) { call ->
        val entries = VideoEntriesHost.entries ?: return@Method Outcome.Proceed
        Outcome.After { entries.addTo(checkNotNull(call.receiver ?: call.args[0])) }
    },
    Rule.Method(NewPage.menuClick) { call ->
        val opened = VideoEntriesHost.entries?.open(checkNotNull(call.receiver), checkNotNull(call.args[0])) == true
        if (opened) Outcome.Return(null) else Outcome.Proceed
    },
    Rule.Method(NewPage.fullMenu, optional = true) { call ->
        VideoEntriesHost.entries?.fullMenu(checkNotNull(call.receiver), checkNotNull(call.args[1]))
        Outcome.Watched
    },
    Rule.Method(NewPage.fullMenuLayout, optional = true) { call ->
        val content = VideoEntriesHost.entries?.fullMenuContent(call.owner, checkNotNull(call.args[2]))
        if (content == null) Outcome.Proceed
        else Outcome.Rewrite(call.args.toMutableList().also { it[2] = content })
    },
)
