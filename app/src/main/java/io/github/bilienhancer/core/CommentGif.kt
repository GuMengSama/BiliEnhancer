package io.github.bilienhancer.core

private object PictureFields {
    const val TOP_RIGHT_ICON = 5
    const val PLAY_GIF_THUMBNAIL = 6
}

/**
 * Lets every picture of [comment] play as a GIF in the list and drops its top-right icon, the 「大会员专属」 badge.
 * The server marks every picture a 大会员 posted with both, static ones too, and a GIF only a 大会员 can post, so
 * the badge is what a viewer sees change; the flag covers a GIF the server leaves unmarked. A static picture
 * stays still either way. `picture_badge`, such as 「长图」, stays.
 */
internal fun playCommentGifs(comment: ProtoMessage) {
    for (field in intArrayOf(CommentFields.CONTENT, CommentFields.TRANSLATED_CONTENT)) {
        comment.message(field)?.messages(ContentFields.PICTURES)?.forEach { picture ->
            picture.setVarint(PictureFields.PLAY_GIF_THUMBNAIL, 1)
            picture.remove(PictureFields.TOP_RIGHT_ICON)
        }
    }
}

internal val commentGif = Feature(
    key = Features.COMMENT_GIF,
    title = "解锁评论区动图",
    category = Category.COMMENTS,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("bilibili.main.community.reply.v1.Reply/MainList") { editMainList(it, ::playCommentGifs) },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/DetailList") { editDetailList(it, ::playCommentGifs) },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/DialogList") { editDialogList(it, ::playCommentGifs) },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/FoldList") { editFoldList(it, ::playCommentGifs) },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/HotspotPage") { editHotspotPage(it, ::playCommentGifs) },
    ),
)
