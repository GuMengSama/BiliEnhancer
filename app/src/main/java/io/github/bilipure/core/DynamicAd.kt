package io.github.bilipure.core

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
    const val BANNER = 19L
    const val TOPIC_RCMD = 23L
}

/** The `module_item` oneof member carries the payload, at the number its [DynModuleType] value has. */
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
    return type == DynamicType.AD || type == DynamicType.BANNER || type == DynamicType.TOPIC_RCMD ||
        item.messages(DynamicItem.MODULES).any { it.has(DynamicModule.MODULE_AD) || it.has(DynamicModule.MODULE_SNEAKING_AD) }
}

private fun isGoodsCard(module: ProtoMessage): Boolean =
    module.message(DynamicModule.MODULE_ADDITIONAL)?.varint(ModuleAdditional.TYPE) == AdditionalType.GOODS

internal val dynamicAd = Feature(
    key = Features.DYNAMIC_AD,
    title = "屏蔽动态广告",
    summary = "移除动态页里的广告、横幅（含「你可能感兴趣的UP主」推荐条）和话题推荐卡片，去掉动态下挂的商品卡片，关注的人发的动态照常显示。",
    category = Category.AD,
    defaultOn = true,
    rules = listOf(
        Rule.Moss("bilibili.app.dynamic.v2.Dynamic/DynAll") { bytes ->
            ProtoMessage.edit(bytes) { reply ->
                for (list in reply.messages(DynAllReply.DYNAMIC_LIST)) {
                    list.removeIf(DynamicList.LIST, ::isAdItem)
                    list.messages(DynamicList.LIST).forEach { it.removeIf(DynamicItem.MODULES, ::isGoodsCard) }
                }
            }
        },
    ),
)
