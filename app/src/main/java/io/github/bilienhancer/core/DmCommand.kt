package io.github.bilienhancer.core

/**
 * The kinds of interactive danmaku a person can have removed. Each arrives in the DmView reply as a CommandDm
 * whose command field is one of [commands]; a kind groups the commands that look and act alike on screen.
 */
internal enum class DmCommandKind(val key: String, val label: String, val commands: Set<String>) {
    VOTE("vote", "投票", setOf("#VOTE#")),
    GRADE("grade", "评分", setOf("#GRADE#", "#GRADESUMMARY#", "#S13GRADE#")),
    FOLLOW("follow", "关注提示", setOf("#ATTENTION#", "#ACTORFOLLOW#", "#MANAGERFOLLOW#")),
    LINK("link", "关联视频", setOf("#LINK#")),
    RESERVE("reserve", "预约", setOf("#RESERVE#")),
    CHECKIN("checkin", "打卡", setOf("#CHECKIN#", "#SSCHECKIN#")),
    QUIZ("quiz", "投币竞猜", setOf("#QUIZ#")),
    GOODS("goods", "商品种草", setOf("#GOODSLIKE#", "#GOODSLIKEVOTE#")),
    ENCOURAGE("encourage", "应援", setOf("#ENCOURAGE#")),
}

private val dmCommandTypes = MultiChoiceSetting(
    "dm_command_types",
    "屏蔽的类型",
    DmCommandKind.entries.map { ChoiceOption(it.key, it.label) },
)

private fun stripCommands(reply: ProtoMessage) {
    val selected = dmCommandTypes.value
    if (selected.isEmpty()) return
    val blocked = DmCommandKind.entries.filter { it.key in selected }.flatMapTo(HashSet()) { it.commands }
    val removed = reply.message(Danmaku.DmViewReply.COMMAND)?.removeIf(Danmaku.Command.COMMAND_DMS) {
        it.string(Danmaku.CommandDm.COMMAND) in blocked
    }
    Blocked.add(removed ?: 0)
}

internal val dmCommand = Feature(
    key = Features.DM_COMMAND,
    tally = Tally.ITEMS,
    title = "屏蔽互动弹幕",
    summary = "按类型移除 UP 主在视频里加的投票、评分、关注提示、关联视频等互动弹窗。",
    category = Category.PLAYER,
    defaultOn = false,
    setting = dmCommandTypes,
    rules = listOf(
        Rule.Moss("${Danmaku.SERVICE}/DmView") { ProtoMessage.edit(it, ::stripCommands) },
    ),
)
