package io.github.bilienhancer.core

import java.util.Collections
import java.util.WeakHashMap

/**
 * Each live room has one method that every trigger of its follow card goes through, such as staying a while or sending a
 * comment. The old room also has an older card, which the server sends where the room came without the first one.
 */
internal class LiveFollowCard {
    /** The rooms' own objects whose card was counted: triggers repeat, but Bilibili shows a card once in a room. */
    private val counted = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())

    fun block(room: Any): Outcome {
        if (counted.add(room)) Blocked.add(1)
        return Outcome.Return(null)
    }

    companion object {
        val oldRoom = MethodRef("com.bilibili.bililive.room.ui.matchcard.LiveRoomMatchCardViewModel", "w0", listOf("int"))
        val newRoom = MethodRef(
            "com.bilibili.live.functioncard.followcard.service.LiveFollowCardServiceImpl", "cg", listOf("com.bilibili.live.room.c1", "int"),
        )

        /** Sets one flag about the older card, and shows the card when [CARD_WAITING] is the only one set. */
        val sentCard = MethodRef("com.bilibili.bililive.room.ui.roomv3.user.card.LiveRoomCardViewModel", "p0", listOf("int", "boolean"))

        /** The flag that a card is waiting. The others say what else is on screen. */
        const val CARD_WAITING = 0
    }
}

private val cards = LiveFollowCard()

internal val liveFollowCard = Feature(
    key = Features.LIVE_FOLLOW_CARD,
    tally = Tally.BLOCKS,
    title = "屏蔽关注卡片",
    category = Category.LIVE,
    defaultOn = false,
    rules = listOf(
        Rule.Method(LiveFollowCard.oldRoom) { call -> cards.block(call.receiver!!) },
        Rule.Method(LiveFollowCard.newRoom) { call -> cards.block(call.receiver!!) },
        Rule.Method(LiveFollowCard.sentCard) { call ->
            if (call.args[0] == LiveFollowCard.CARD_WAITING) cards.block(call.receiver!!) else Outcome.Proceed
        },
    ),
)
