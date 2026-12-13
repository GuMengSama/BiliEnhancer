package io.github.bilienhancer.core

import org.json.JSONException
import org.json.JSONObject

internal object Danmaku {
    const val SERVICE = "bilibili.community.service.dm.v1.DM"

    object DmViewReply {
        const val ACTIVITY_META = 18
        const val COMMAND = 22
    }

    object Command {
        const val COMMAND_DMS = 1
    }

    object CommandDm {
        const val COMMAND = 4
    }
}

private const val YST_ACTIVITY_ID = 10011L

private fun isYstPaster(meta: String): Boolean {
    val obj = try {
        JSONObject(meta)
    } catch (_: JSONException) {
        return false
    }
    val id = obj.opt("id")
    return (id is Int || id is Long) && (id as Number).toLong() == YST_ACTIVITY_ID
}

private fun editDmView(reply: ProtoMessage) {
    Blocked.add(reply.removeStringIf(Danmaku.DmViewReply.ACTIVITY_META, ::isYstPaster))
}

internal val ystPaster = Feature(
    key = Features.YST_PASTER,
    tally = Tally.ITEMS,
    title = "屏蔽「云视听小电视」贴片",
    summary = "移除播放器左上角的「云视听小电视」同步播出贴片。",
    category = Category.PLAYER,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("${Danmaku.SERVICE}/DmView") { ProtoMessage.edit(it, ::editDmView) },
    ),
)
