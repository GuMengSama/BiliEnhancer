package io.github.bilipure.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RPC = "bilibili.app.dynamic.v2.Dynamic/DynAll"
private const val DYNAMIC_LIST = 1
private const val LIST = 1
private const val HISTORY_OFFSET = 3
private const val UPDATE_BASELINE = 4
private const val HAS_MORE = 5
private const val CARD_TYPE = 1
private const val ITEM_TYPE = 2
private const val MODULES = 3
private const val MODULE_TYPE = 1
private const val MODULE_AUTHOR = 2
private const val MODULE_ADDITIONAL = 8
private const val MODULE_STAT = 9
private const val MODULE_AD = 14
private const val MODULE_BANNER = 15
private const val MODULE_SNEAKING_AD = 37
private const val ADDITIONAL_TYPE = 1
private const val ADDITIONAL_GOODS = 2L
private const val TOPIC_LIST = 3

private const val TYPE_FORWARD = 1L
private const val TYPE_AV = 2L
private const val TYPE_WORD = 6L
private const val TYPE_AD = 15L
private const val TYPE_LIVE_RCMD = 18L
private const val TYPE_BANNER = 19L
private const val TYPE_TOPIC_RCMD = 23L
private const val TYPE_NOTICE = 26L
private const val TYPE_ONETIME_NOTICE = 28L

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
    fun theRealFeedLosesItsBannerCardAndKeepsThePostAndTheListFields() {
        val before = items(fixture)
        assertEquals(listOf(TYPE_BANNER, TYPE_WORD), before.map { it.varint(CARD_TYPE) })
        assertEquals(listOf(MODULE_BANNER.toLong()), moduleTypes(before[0]))
        val out = edit(fixture)
        val after = items(out)
        assertEquals(listOf(TYPE_WORD), after.map { it.varint(CARD_TYPE) })
        assertArrayEquals(before[1].toByteArray(), after.single().toByteArray())
        val listBefore = lists(fixture).single()
        val listAfter = lists(out).single()
        for (field in intArrayOf(HISTORY_OFFSET, UPDATE_BASELINE)) assertEquals(listBefore.string(field), listAfter.string(field))
        assertEquals(listBefore.varint(HAS_MORE), listAfter.varint(HAS_MORE))
    }

    @Test
    fun theRealFeedHoldsNoAdCardAdModuleOrGoodsCard() {
        val real = items(fixture)
        assertTrue(real.none { it.varint(CARD_TYPE) == TYPE_AD })
        assertTrue(real.none { item -> item.messages(MODULES).any { it.has(MODULE_AD) || it.has(MODULE_SNEAKING_AD) || it.has(MODULE_ADDITIONAL) } })
    }

    @Test
    fun anAdCardAppendedToTheRealFeedIsTheOnlyThingRemoved() {
        val withAd = fixture + proto { message(DYNAMIC_LIST) { message(LIST, item(TYPE_AD, module(MODULE_AD))) } }
        assertEquals(listOf(TYPE_BANNER, TYPE_WORD, TYPE_AD), types(withAd))
        assertArrayEquals(edit(fixture) + byteArrayOf(0x0a, 0x00), edit(withAd))
    }

    @Test
    fun adBannerAndTopicRecommendationCardsGoWhateverTheirModules() {
        for (type in listOf(TYPE_AD, TYPE_BANNER, TYPE_TOPIC_RCMD)) {
            assertEquals(type.toString(), listOf(TYPE_WORD), types(edit(reply(item(type), item(TYPE_WORD, module(MODULE_AUTHOR))))))
        }
    }

    @Test
    fun otherCardTypesStayInOrder() {
        val kept = listOf(TYPE_FORWARD, TYPE_AV, TYPE_WORD, TYPE_LIVE_RCMD, TYPE_NOTICE, TYPE_ONETIME_NOTICE)
        val mixed = kept.flatMap { listOf(item(TYPE_AD), item(it)) }.toTypedArray()
        assertEquals(kept, types(edit(reply(*mixed))))
    }

    @Test
    fun aCardHoldingAnAdOrSneakingAdModuleGoesWhateverItsType() {
        for (adModule in listOf(MODULE_AD, MODULE_SNEAKING_AD)) {
            val out = edit(reply(item(TYPE_AV, module(MODULE_AUTHOR), module(adModule)), item(TYPE_WORD, module(MODULE_AUTHOR))))
            assertEquals(adModule.toString(), listOf(TYPE_WORD), types(out))
        }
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

    @Test
    fun aGoodsModuleOfACardThatGoesAnywayDoesNotKeepItAlive() {
        assertEquals(emptyList<Long?>(), types(edit(reply(item(TYPE_BANNER, additional(ADDITIONAL_GOODS))))))
    }

    @Test
    fun aReplyWithoutAListOrWithNothingToRemoveComesBackAsTheSameArray() {
        val noList = proto { message(TOPIC_LIST) { varint(1, 1) } }
        assertSame(noList, edit(noList))
        val organic = reply(item(TYPE_WORD, module(MODULE_AUTHOR)), item(TYPE_AV))
        assertSame(organic, edit(organic))
        val empty = reply()
        assertSame(empty, edit(empty))
    }

    @Test
    fun otherFieldsOfTheReplyAndTheListSurvive() {
        val out = edit(reply(item(TYPE_AD), item(TYPE_WORD)))
        assertEquals(1L, ProtoMessage.parse(out).message(TOPIC_LIST)!!.varint(1))
        assertEquals(1L, lists(out).single().varint(HAS_MORE))
    }

    @Test
    fun theEnabledFeatureEditsTheRealFeedAndCountsAHitTheDisabledOneLeavesItAlone() {
        val on = routerFor(dynamicAd, enabled = true)
        assertEquals(listOf(TYPE_WORD), types(on.applyMoss(RPC, fixture)))
        assertEquals(HookStatus.Active(1), on.statusOf(dynamicAd))
        val off = routerFor(dynamicAd, enabled = false)
        assertSame(fixture, off.applyMoss(RPC, fixture))
        assertEquals(HookStatus.Off, off.statusOf(dynamicAd))
    }

    @Test
    fun theFeatureIsAnAdFeatureOnByDefault() {
        assertSame(dynamicAd, Features.byKey(Features.DYNAMIC_AD))
        assertEquals(Category.AD, dynamicAd.category)
        assertTrue(dynamicAd.defaultOn)
        assertEquals(listOf(RPC), dynamicAd.rules.map { it.route })
    }
}
