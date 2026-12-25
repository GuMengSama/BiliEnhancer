package io.github.bilienhancer.core

import java.util.Collections

private object MainListFields {
    const val REPLIES = 2
    const val SUBJECT_CONTROL = 3
    const val UP_TOP = 4
    const val ADMIN_TOP = 5
    const val VOTE_TOP = 6
    const val TOP_REPLIES = 14
    val PINNED = intArrayOf(UP_TOP, ADMIN_TOP, VOTE_TOP, TOP_REPLIES)
}

private object DetailListFields {
    const val SUBJECT_CONTROL = 2
    const val ROOT = 3
}

private object DialogListFields {
    const val SUBJECT_CONTROL = 2
    const val REPLIES = 3
}

private object FoldListFields {
    const val REPLIES = 1
    const val SUBJECT_CONTROL = 4
}

private object HotspotPageFields {
    const val REPLIES = 5
}

internal object CommentFields {
    const val REPLIES = 1
    const val OID = 3
    const val TYPE = 4
    const val MID = 5
    const val CONTENT = 12
    const val MEMBER = 13
    const val TRANSLATED_CONTENT = 17
}

internal object ContentFields {
    const val MESSAGE = 1
    const val PICTURES = 9
}

internal object MemberFields {
    const val NAME = 2
    const val LEVEL = 5
}

private object SubjectControlFields {
    const val UP_MID = 1
}

/** Decides one comment; [upMid] is the page's UP (subject_control.up_mid), null when the reply has none. */
internal fun interface CommentFilter {
    fun keeps(comment: ProtoMessage, upMid: Long?): Boolean
}

private fun ProtoMessage.upMid(subjectControl: Int): Long? = message(subjectControl)?.varint(SubjectControlFields.UP_MID)

/** The UP of each comment section opened lately, by what the section belongs to: a hotspot page does not say who the UP is. */
private val sectionUps = Collections.synchronizedMap(object : LinkedHashMap<Pair<Long?, Long>, Long>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: Map.Entry<Pair<Long?, Long>, Long>) = size > 64
})

private fun ProtoMessage.section(replies: Int): Pair<Long?, Long>? =
    messages(replies).firstOrNull()?.let { first -> first.varint(CommentFields.OID)?.let { first.varint(CommentFields.TYPE) to it } }

private fun dropSubReplies(comment: ProtoMessage, filter: CommentFilter, upMid: Long?) {
    Blocked.add(comment.removeIf(CommentFields.REPLIES) { !filter.keeps(it, upMid) })
}

/**
 * Drops the root comments [filter] refuses from `replies`, and from the four pinned lists when [pinnedRoots], and from
 * every kept comment in all five lists the 楼中楼 previews it refuses.
 */
internal fun filterMainList(bytes: ByteArray, filter: CommentFilter, pinnedRoots: Boolean): ByteArray =
    ProtoMessage.edit(bytes) { reply ->
        val upMid = reply.upMid(MainListFields.SUBJECT_CONTROL)
        if (upMid != null) reply.section(MainListFields.REPLIES)?.let { sectionUps[it] = upMid }
        val rootLists = if (pinnedRoots) intArrayOf(MainListFields.REPLIES, *MainListFields.PINNED) else intArrayOf(MainListFields.REPLIES)
        for (field in rootLists) Blocked.add(reply.removeIf(field) { !filter.keeps(it, upMid) })
        for (field in intArrayOf(MainListFields.REPLIES, *MainListFields.PINNED)) {
            reply.messages(field).forEach { dropSubReplies(it, filter, upMid) }
        }
    }

/** Keeps the root of a comment thread and drops the replies under it that [filter] refuses. */
internal fun filterDetailList(bytes: ByteArray, filter: CommentFilter): ByteArray =
    ProtoMessage.edit(bytes) { reply ->
        val upMid = reply.upMid(DetailListFields.SUBJECT_CONTROL)
        reply.message(DetailListFields.ROOT)?.let { dropSubReplies(it, filter, upMid) }
    }

/** Drops the replies of a 查看对话 page that [filter] refuses. */
internal fun filterDialogList(bytes: ByteArray, filter: CommentFilter): ByteArray =
    ProtoMessage.edit(bytes) { reply ->
        val upMid = reply.upMid(DialogListFields.SUBJECT_CONTROL)
        Blocked.add(reply.removeIf(DialogListFields.REPLIES) { !filter.keeps(it, upMid) })
    }

/** Drops the folded comments [filter] refuses, and from every kept one the 楼中楼 previews it refuses. */
internal fun filterFoldList(bytes: ByteArray, filter: CommentFilter): ByteArray =
    ProtoMessage.edit(bytes) { reply ->
        val upMid = reply.upMid(FoldListFields.SUBJECT_CONTROL)
        Blocked.add(reply.removeIf(FoldListFields.REPLIES) { !filter.keeps(it, upMid) })
        reply.messages(FoldListFields.REPLIES).forEach { dropSubReplies(it, filter, upMid) }
    }

/**
 * Drops the hotspot comments [filter] refuses, and from every kept one the 楼中楼 previews it refuses. A filter that
 * [sparesUp] drops nothing while the UP is unknown.
 */
internal fun filterHotspotPage(bytes: ByteArray, filter: CommentFilter, sparesUp: Boolean): ByteArray =
    ProtoMessage.edit(bytes) { reply ->
        val upMid = reply.section(HotspotPageFields.REPLIES)?.let(sectionUps::get)
        if (sparesUp && upMid == null) return@edit
        Blocked.add(reply.removeIf(HotspotPageFields.REPLIES) { !filter.keeps(it, upMid) })
        reply.messages(HotspotPageFields.REPLIES).forEach { dropSubReplies(it, filter, upMid) }
    }

private fun editThread(comment: ProtoMessage, edit: (ProtoMessage) -> Unit) {
    edit(comment)
    comment.messages(CommentFields.REPLIES).forEach(edit)
}

/** Runs [edit] on every comment of a MainList reply: the roots of `replies` and the four pinned lists, and the 楼中楼 previews under them. */
internal fun editMainList(bytes: ByteArray, edit: (ProtoMessage) -> Unit): ByteArray =
    ProtoMessage.edit(bytes) { reply ->
        for (field in intArrayOf(MainListFields.REPLIES, *MainListFields.PINNED)) reply.messages(field).forEach { editThread(it, edit) }
    }

/** Runs [edit] on the root of a comment thread and on every reply under it. */
internal fun editDetailList(bytes: ByteArray, edit: (ProtoMessage) -> Unit): ByteArray =
    ProtoMessage.edit(bytes) { reply -> reply.message(DetailListFields.ROOT)?.let { editThread(it, edit) } }

/** Runs [edit] on every reply of a 查看对话 page. */
internal fun editDialogList(bytes: ByteArray, edit: (ProtoMessage) -> Unit): ByteArray =
    ProtoMessage.edit(bytes) { reply -> reply.messages(DialogListFields.REPLIES).forEach { editThread(it, edit) } }

/** Runs [edit] on every folded comment and on any 楼中楼 previews under it. */
internal fun editFoldList(bytes: ByteArray, edit: (ProtoMessage) -> Unit): ByteArray =
    ProtoMessage.edit(bytes) { reply -> reply.messages(FoldListFields.REPLIES).forEach { editThread(it, edit) } }

/** Runs [edit] on every hotspot comment and on any 楼中楼 previews under it. */
internal fun editHotspotPage(bytes: ByteArray, edit: (ProtoMessage) -> Unit): ByteArray =
    ProtoMessage.edit(bytes) { reply -> reply.messages(HotspotPageFields.REPLIES).forEach { editThread(it, edit) } }
