package io.github.bilienhancer.core

private object DynAllReply {
    const val DYNAMIC_LIST = 1
}

private object DynamicList {
    const val LIST = 1
}

private object DynamicItem {
    const val CARD_TYPE = 1
    const val MODULES = 3
}

private object DynamicType {
    const val AD = 15L
    const val TOPIC_RCMD = 23L
}

private object DynamicModule {
    const val MODULE_ADDITIONAL = 8
    const val MODULE_AD = 14
    const val MODULE_SNEAKING_AD = 37
}

private object ModuleAdditional {
    const val TYPE = 1
}

private object AdditionalType {
    const val GOODS = 2L
}

private fun isAdItem(item: ProtoMessage): Boolean {
    val type = item.varint(DynamicItem.CARD_TYPE)
    return type == DynamicType.AD || type == DynamicType.TOPIC_RCMD ||
        item.messages(DynamicItem.MODULES).any { it.has(DynamicModule.MODULE_AD) }
}

private fun isAdAttachment(module: ProtoMessage): Boolean =
    module.has(DynamicModule.MODULE_SNEAKING_AD) ||
        module.message(DynamicModule.MODULE_ADDITIONAL)?.varint(ModuleAdditional.TYPE) == AdditionalType.GOODS

internal val dynamicAd = Feature(
    key = Features.DYNAMIC_AD,
    tally = Tally.ITEMS,
    title = "屏蔽动态广告",
    summary = "移除动态页广告、话题推广及动态下挂的商品附加卡。",
    category = Category.DYNAMIC,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("bilibili.app.dynamic.v2.Dynamic/DynAll") { bytes ->
            ProtoMessage.edit(bytes) { reply ->
                for (list in reply.messages(DynAllReply.DYNAMIC_LIST)) {
                    Blocked.add(list.removeIf(DynamicList.LIST, ::isAdItem))
                    list.messages(DynamicList.LIST).forEach { Blocked.add(it.removeIf(DynamicItem.MODULES, ::isAdAttachment)) }
                }
            }
        },
    ),
)
