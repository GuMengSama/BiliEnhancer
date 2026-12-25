package io.github.bilienhancer.core

/** Shows the module's entries, such as 「视频数据」 and 「空降助手」, in a video page. */
interface VideoEntries {
    /** What [view] shows instead of [text]: a description with the entries behind it, or a title with its badge. Null to leave it. */
    fun rewrite(view: Any, text: CharSequence): CharSequence?
}

object VideoEntriesHost {
    /** Set once by the host runtime before the hooks install. */
    @Volatile var entries: VideoEntries? = null
}

/** Android's own method, so it has no fingerprint. */
internal val SET_TEXT = MethodRef("android.widget.TextView", "setText", listOf("java.lang.CharSequence", "android.widget.TextView\$BufferType"))

/** For every feature with an entry. */
internal val videoEntryRules = listOf(
    Rule.Method(SET_TEXT) { call ->
        val text = call.args[0] as? CharSequence
        val rewritten = if (text == null) null else VideoEntriesHost.entries?.rewrite(checkNotNull(call.receiver), text)
        if (rewritten == null) Outcome.Proceed else Outcome.Rewrite(listOf(rewritten, call.args[1]))
    },
)
