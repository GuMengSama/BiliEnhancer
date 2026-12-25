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
private const val MODULE_DYNAMIC = 5
private const val MODULE_ADDITIONAL = 8
private const val MODULE_STAT = 9
private const val MODULE_AD = 14
private const val MODULE_SNEAKING_AD = 37
private const val DYN_FORWARD = 6
private const val FORWARD_ITEM = 1
private const val ADDITIONAL_TYPE = 1
private const val ADDITIONAL_GOODS = 2L
private const val TOPIC_LIST = 3

private const val TYPE_FORWARD = 1L
private const val TYPE_AV = 2L
private const val TYPE_AD = 15L

class DynamicAdTest {
    private val fixture = listFixture(RPC, "1")

    private fun edit(bytes: ByteArray) = dynamicAd.mossEdit(RPC, bytes)

    private fun lists(bytes: ByteArray) = ProtoMessage.parse(bytes).messages(DYNAMIC_LIST)

    private fun items(bytes: ByteArray) = lists(bytes).flatMap { it.messages(LIST) }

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
    fun aGoodsAdditionalModuleGoesAndTheCardAndItsOtherModulesStay() {
        val out = edit(reply(item(TYPE_AV, module(MODULE_AUTHOR), additional(ADDITIONAL_GOODS), module(MODULE_STAT))))
        val kept = items(out).single()
        assertEquals(TYPE_AV, kept.varint(CARD_TYPE))
        assertEquals(listOf(MODULE_AUTHOR.toLong(), MODULE_STAT.toLong()), moduleTypes(kept))
    }

    @Test
    fun forwardedDynamicAlsoLosesGoodsAndSneakingAdModules() {
        val original = item(
            TYPE_AV,
            module(MODULE_AUTHOR),
            additional(ADDITIONAL_GOODS),
            module(MODULE_SNEAKING_AD),
            module(MODULE_STAT),
        )
        val forwardModule = proto {
            varint(MODULE_TYPE, MODULE_DYNAMIC.toLong())
            message(MODULE_DYNAMIC) {
                varint(1, 4L)
                message(DYN_FORWARD) { message(FORWARD_ITEM, original) }
            }
        }
        val forwardCard = item(TYPE_FORWARD, module(MODULE_AUTHOR), forwardModule, module(MODULE_STAT))

        val (out, blocked) = Blocked.tally { edit(reply(forwardCard)) }
        val keptOuter = items(out).single()
        val keptInner = keptOuter.messages(MODULES)
            .firstNotNullOf { it.message(MODULE_DYNAMIC)?.message(DYN_FORWARD)?.message(FORWARD_ITEM) }

        assertEquals(2L, blocked)
        assertEquals(listOf(MODULE_AUTHOR.toLong(), MODULE_DYNAMIC.toLong(), MODULE_STAT.toLong()), moduleTypes(keptOuter))
        assertEquals(listOf(MODULE_AUTHOR.toLong(), MODULE_STAT.toLong()), moduleTypes(keptInner))
        assertSame(out, edit(out))
    }
}
