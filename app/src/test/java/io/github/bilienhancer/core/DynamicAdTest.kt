package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

private const val RPC = "bilibili.app.dynamic.v2.Dynamic/DynAll"
private const val DYNAMIC_LIST = 1
private const val LIST = 1
private const val HAS_MORE = 5
private const val CARD_TYPE = 1
private const val ITEM_TYPE = 2
private const val MODULES = 3
private const val MODULE_TYPE = 1
private const val MODULE_AUTHOR = 2
private const val MODULE_ADDITIONAL = 8
private const val MODULE_STAT = 9
private const val MODULE_AD = 14
private const val MODULE_SNEAKING_AD = 37
private const val ADDITIONAL_TYPE = 1
private const val ADDITIONAL_GOODS = 2L
private const val TOPIC_LIST = 3

private const val TYPE_AV = 2L
private const val TYPE_WORD = 6L
private const val TYPE_AD = 15L
private const val TYPE_TOPIC_RCMD = 23L

class DynamicAdTest {
    private val fixture = listFixture(RPC, "1")

    private fun edit(bytes: ByteArray) = dynamicAd.mossEdit(RPC, bytes)

    private fun lists(bytes: ByteArray) = ProtoMessage.parse(bytes).messages(DYNAMIC_LIST)

    private fun items(bytes: ByteArray) = lists(bytes).flatMap { it.messages(LIST) }

    private fun types(bytes: ByteArray) = items(bytes).map { it.varint(CARD_TYPE) }

    private fun moduleTypes(item: ProtoMessage) = item.messages(MODULES).map { it.varint(MODULE_TYPE) }

    private fun item(type: Long, vararg modules: ByteArray) = proto {
        varint(CARD_TYPE, type)
        varint(ITEM_TYPE, type)
        modules.forEach { message(MODULES, it) }
    }

    private fun module(type: Int) = proto {
        varint(MODULE_TYPE, type.toLong())
        message(type) { varint(1, 1) }
    }

    private fun additional(type: Long?) = proto {
        varint(MODULE_TYPE, MODULE_ADDITIONAL.toLong())
        message(MODULE_ADDITIONAL) { if (type != null) varint(ADDITIONAL_TYPE, type) }
    }

    private fun reply(vararg items: ByteArray) = proto {
        message(DYNAMIC_LIST) {
            items.forEach { message(LIST, it) }
            varint(HAS_MORE, 1)
        }
        message(TOPIC_LIST) { varint(1, 1) }
    }

    @Test
    fun anAdCardAppendedToTheRealFeedIsTheOnlyThingRemoved() {
        val withAd = fixture + proto { message(DYNAMIC_LIST) { message(LIST, item(TYPE_AD, module(MODULE_AD))) } }
        assertSame(fixture, edit(fixture))
        assertArrayEquals(fixture + byteArrayOf(0x0a, 0x00), edit(withAd))
    }

    @Test
    fun adAndTopicRecommendationCardsGoWhateverTheirModules() {
        for (type in listOf(TYPE_AD, TYPE_TOPIC_RCMD)) {
            assertEquals(type.toString(), listOf(TYPE_WORD), types(edit(reply(item(type), item(TYPE_WORD, module(MODULE_AUTHOR))))))
        }
    }

    @Test
    fun aCardHoldingAnAdModuleGoesWhateverItsType() {
        val out = edit(reply(item(TYPE_AV, module(MODULE_AUTHOR), module(MODULE_AD)), item(TYPE_WORD, module(MODULE_AUTHOR))))
        assertEquals(listOf(TYPE_WORD), types(out))
    }

    @Test
    fun aSneakingAdModuleGoesAndThePostItHangsOnStays() {
        val out = edit(reply(item(TYPE_AV, module(MODULE_AUTHOR), module(MODULE_SNEAKING_AD), module(MODULE_STAT))))
        val kept = items(out).single()
        assertEquals(TYPE_AV, kept.varint(CARD_TYPE))
        assertEquals(listOf(MODULE_AUTHOR.toLong(), MODULE_STAT.toLong()), moduleTypes(kept))
    }

    @Test
    fun aGoodsAdditionalModuleGoesAndTheCardAndItsOtherModulesStay() {
        val out = edit(reply(item(TYPE_AV, module(MODULE_AUTHOR), additional(ADDITIONAL_GOODS), module(MODULE_STAT))))
        val kept = items(out).single()
        assertEquals(TYPE_AV, kept.varint(CARD_TYPE))
        assertEquals(listOf(MODULE_AUTHOR.toLong(), MODULE_STAT.toLong()), moduleTypes(kept))
    }

    @Test
    fun anAdditionalModuleOfAnotherTypeOrWithoutOneStays() {
        val others = listOf(1L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 16L, null)
        val reply = reply(item(TYPE_AV, *others.map(::additional).toTypedArray()))
        assertSame(reply, edit(reply))
    }
}
