package io.github.bilienhancer.core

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

internal object CommentFields {
    const val REPLIES = 1
    const val MID = 5
    const val CONTENT = 12
    const val MEMBER = 13
}

internal object ContentFields {
    const val MESSAGE = 1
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

private fun dropSubReplies(comment: ProtoMessage, filter: CommentFilter, upMid: Long?) {
    comment.removeIf(CommentFields.REPLIES) { !filter.keeps(it, upMid) }
}

/**
 * Drops the root comments [filter] refuses from `replies`, and from the four pinned lists when [pinnedRoots], and from
 * every kept comment in all five lists the 楼中楼 previews it refuses.
 */
internal fun filterMainList(bytes: ByteArray, filter: CommentFilter, pinnedRoots: Boolean): ByteArray =
    ProtoMessage.edit(bytes) { reply ->
        val upMid = reply.upMid(MainListFields.SUBJECT_CONTROL)
        val rootLists = if (pinnedRoots) intArrayOf(MainListFields.REPLIES, *MainListFields.PINNED) else intArrayOf(MainListFields.REPLIES)
        for (field in rootLists) reply.removeIf(field) { !filter.keeps(it, upMid) }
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
        reply.removeIf(DialogListFields.REPLIES) { !filter.keeps(it, upMid) }
    }
