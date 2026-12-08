package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MinePurifyTest {
    private val offline = "item:bilibili://main/drawer/offline"
    private val history = "item:bilibili://main/drawer/history"
    private val wallet = "item:bilibili://bilipay/mine_wallet"

    @Test
    fun tokensAreBlockItemOrItemIdAndCarryTheirPrefix() {
        assertEquals("block:vip", MineBlock.VIP_BANNER.token)
        assertEquals("block:vip", MineTargets.blockToken(MineBlock.VIP_BANNER))
        assertEquals("item:bilibili://podcast", MineTargets.itemToken("  bilibili://podcast ", 5L))
        assertEquals("item_id:5", MineTargets.itemToken("", 5L))
        assertEquals("item_id:5", MineTargets.itemToken(null, 5L))
        assertNull(MineTargets.itemToken(" ", 0L))
        assertNull(MineTargets.itemToken(null, 0L))
        assertEquals(MineBlock.SCAN, MineBlock.byId("scan"))
        assertNull(MineBlock.byId("nope"))
    }

    @Test
    fun everyBlockHasAUniqueIdAndATopBarBlockHasAView() {
        assertEquals(MineBlock.entries.size, MineBlock.entries.map { it.id }.toSet().size)
        for (block in MineBlock.entries) {
            assertTrue(block.token, MineTargets.isValidToken(block.token))
            if (block.group != MineBlockGroup.SECTION) assertNotNull(block.id, block.viewIdName)
        }
    }

    @Test
    fun validityFollowsEachKindOfToken() {
        assertTrue(MineTargets.isValidToken("block:cast"))
        assertFalse(MineTargets.isValidToken("block:unknown"))
        assertTrue(MineTargets.isValidToken("item:bilibili://podcast"))
        assertFalse(MineTargets.isValidToken("item:"))
        assertTrue(MineTargets.isValidToken("item_id:-3"))
        assertFalse(MineTargets.isValidToken("item_id:x"))
        assertFalse(MineTargets.isValidToken("item_id:"))
        assertFalse(MineTargets.isValidToken("podcast"))
        assertFalse(MineTargets.isValidToken(""))
    }

    @Test
    fun parseKeepsOrderAndDropsBlankInvalidDuplicateAndProtectedTokens() {
        val raw = listOf(
            " block:vip ", "", "   ", "bogus", "block:nope", "item:", "item_id:abc",
            wallet, "block:vip",
            "item:${SettingsPoints.MINE_ENTRY_URI}", "item:${SettingsPoints.MINE_PREFERENCE_URI}",
            "item_id:12", "block:cast",
        ).joinToString("\r\n")
        assertEquals(listOf("block:vip", wallet, "item_id:12", "block:cast"), MineTargets.parse(raw).toList())
        assertEquals(emptySet<String>(), MineTargets.parse(null))
        assertEquals(emptySet<String>(), MineTargets.parse(""))
    }

    @Test
    fun encodeJoinsDistinctValidUnprotectedTokensAndRoundTripsThroughParse() {
        val encoded = MineTargets.encode(
            listOf("block:vip", "block:vip", "bogus", "item:${SettingsPoints.MINE_ENTRY_URI}", wallet, " item_id:7 "),
        )
        assertEquals("block:vip\n$wallet\nitem_id:7", encoded)
        assertEquals(listOf("block:vip", wallet, "item_id:7"), MineTargets.parse(encoded).toList())
        assertEquals("", MineTargets.encode(emptyList()))
    }

    @Test
    fun theProtectedUrisAreExactlyTheEntryAndThePreferencePage() {
        assertTrue(MineTargets.isProtectedUri(SettingsPoints.MINE_ENTRY_URI))
        assertTrue(MineTargets.isProtectedUri(" ${SettingsPoints.MINE_PREFERENCE_URI} "))
        assertFalse(MineTargets.isProtectedUri("bilibili://podcast"))
        assertFalse(MineTargets.isProtectedUri(null))
        assertTrue(MineTargets.isProtectedToken("item:${SettingsPoints.MINE_ENTRY_URI}"))
        assertFalse(MineTargets.isProtectedToken("block:vip"))
    }

    @Test
    fun theDefaultTemplateIsTheNineTwentyOnePageWithBothProtectedEntriesInTheLastGroup() {
        val template = MineSnapshot.defaultTemplate()
        assertFalse(template.isLive)
        assertEquals(listOf(MineBlock.CAST, MineBlock.SCAN, MineBlock.THEME, MineBlock.DARK_MODE), template.topBar)
        assertTrue(template.hasVipBanner)
        assertFalse(template.hasLiveTip)
        assertEquals(listOf("", "创作中心", "我的服务", "更多服务"), template.groups.map { it.title })
        assertEquals(listOf(4, 0, 15, 5), template.groups.map { it.items.size })
        assertEquals(1, template.groups[1].moduleType)
        assertEquals("有奖发布", template.groups[1].buttonText)
        val last = template.groups.last()
        assertEquals(listOf(SettingsPoints.MINE_ENTRY_URI, SettingsPoints.MINE_PREFERENCE_URI), last.items.filter { it.protected }.map { it.uri })
        assertTrue(template.groups.flatMap { it.items }.all { it.token != null })
    }

    @Test
    fun theCodecRoundTripsTheTemplateAndALiveSnapshot() {
        val template = MineSnapshot.defaultTemplate()
        assertEquals(template, MineSnapshotCodec.decode(MineSnapshotCodec.encode(template)))
        val live = MineSnapshot(
            topBar = listOf(MineBlock.MESSAGE, MineBlock.ANSWER),
            hasVipBanner = false,
            hasLiveTip = true,
            groups = listOf(
                MineSnapshotGroup("t \"q\" \n✓", 2, 3, 1, "b", "s", "go", listOf(MineSnapshotItem(-1L, "x", "", false), MineSnapshotItem(2L, "y", "u://v", true))),
            ),
            capturedAt = 1_700_000_000_000L,
        )
        val decoded = MineSnapshotCodec.decode(MineSnapshotCodec.encode(live))
        assertEquals(live, decoded)
        assertTrue(decoded!!.isLive)
    }

    @Test
    fun theCodecRejectsMalformedBlankAndWrongVersionText() {
        assertNull(MineSnapshotCodec.decode(null))
        assertNull(MineSnapshotCodec.decode(""))
        assertNull(MineSnapshotCodec.decode("   "))
        assertNull(MineSnapshotCodec.decode("{not json"))
        assertNull(MineSnapshotCodec.decode("[1,2]"))
        assertNull(MineSnapshotCodec.decode("{}"))
        assertNull(MineSnapshotCodec.decode("""{"v":2,"groups":[]}"""))
    }

    @Test
    fun theCodecToleratesUnknownAndMissingFields() {
        val raw = """
            {"v":1,"extra":{"a":1},"top":["scan","bogus","vip","scan",7],"groups":[
              {"title":"g","unknown":true,"items":[{"id":3,"title":"i","uri":"u://x","future":1},{"title":"no id"},"junk"]},
              "junk", {}
            ]}
        """.trimIndent()
        val snapshot = MineSnapshotCodec.decode(raw)!!
        assertEquals(listOf(MineBlock.SCAN), snapshot.topBar)
        assertFalse(snapshot.hasVipBanner)
        assertFalse(snapshot.hasLiveTip)
        assertFalse(snapshot.isLive)
        assertEquals(2, snapshot.groups.size)
        assertEquals(listOf(MineSnapshotItem(3L, "i", "u://x"), MineSnapshotItem(0L, "no id", "")), snapshot.groups[0].items)
        assertEquals(MineSnapshotGroup("", 0, 0, 0), snapshot.groups[1])
    }

    @Test
    fun aDecodedItemWithAProtectedUriIsMarkedProtected() {
        val raw = """{"v":1,"groups":[{"items":[{"id":1,"title":"s","uri":"${SettingsPoints.MINE_PREFERENCE_URI}"}]}]}"""
        assertTrue(MineSnapshotCodec.decode(raw)!!.groups.single().items.single().protected)
    }

    @Test
    fun theMinimalPresetHidesTheClutterAndKeepsLibraryPodcastAndProtectedEntries() {
        val template = MineSnapshot.defaultTemplate()
        val tokens = MinePurifyPreset.minimalTokens(template)
        for (block in listOf(MineBlock.CAST, MineBlock.THEME, MineBlock.VIP_BANNER, MineBlock.CREATOR)) {
            assertTrue(block.id, block.token in tokens)
        }
        for (block in listOf(MineBlock.SCAN, MineBlock.DARK_MODE, MineBlock.MESSAGE, MineBlock.ANSWER, MineBlock.LIVE_TIP, MineBlock.COMPOSE, MineBlock.NOTICE)) {
            assertFalse(block.id, block.token in tokens)
        }
        assertTrue(wallet in tokens)
        assertTrue("item:https://m.bilibili.com/cheese/home" in tokens)
        val kept = listOf(
            offline, history, "item:bilibili://user_center/favourite?version=2",
            "item:bilibili://user_center/watch_later_v2", "item:bilibili://podcast",
            "item:${SettingsPoints.MINE_ENTRY_URI}", "item:${SettingsPoints.MINE_PREFERENCE_URI}",
        )
        for (token in kept) assertFalse(token, token in tokens)
        assertTrue(tokens.all(MineTargets::isValidToken))
        assertTrue(tokens.none(MineTargets::isProtectedToken))
    }

    @Test
    fun theMinimalPresetKeepsAnEssentialItemByTitleWhenItsUriChanged() {
        val snapshot = MineSnapshot(
            emptyList(), false, false,
            listOf(MineSnapshotGroup("g", 1, 0, 0, items = listOf(MineSnapshotItem(1L, "历史记录", "x://new"), MineSnapshotItem(2L, "其他", "x://other")))),
        )
        assertEquals(setOf("item:x://other"), MinePurifyPreset.minimalTokens(snapshot))
        val rich = MineSnapshot(
            listOf(MineBlock.ANSWER),
            hasVipBanner = true,
            hasLiveTip = true,
            groups = listOf(
                MineSnapshotGroup("c", 1, 1, 0),
                MineSnapshotGroup("g", 1, 0, 1),
                MineSnapshotGroup("n", 1, 3, 0),
            ),
        )
        assertEquals(
            setOf(
                MineBlock.ANSWER.token,
                MineBlock.VIP_BANNER.token,
                MineBlock.LIVE_TIP.token,
                MineBlock.CREATOR.token,
                MineBlock.COMPOSE.token,
                MineBlock.NOTICE.token,
            ),
            MinePurifyPreset.minimalTokens(rich),
        )
    }

    private class G(val moduleType: Int = 0, val gwType: Int = 0, var items: List<I>? = emptyList())

    private class I(val id: Long, val uri: String?)

    private val adapter = object : MineGroupAdapter<G, I> {
        override fun itemsOf(group: G) = group.items
        override fun setItems(group: G, items: List<I>) { group.items = items }
        override fun uriOf(item: I) = item.uri
        override fun idOf(item: I) = item.id
        override fun moduleTypeOf(group: G) = group.moduleType
        override fun gwTypeOf(group: G) = group.gwType
    }

    private fun filter(groups: List<G>, vararg hidden: String) = MinePurifier.filterGroups(adapter, groups, hidden.toSet())

    private fun uris(group: G) = group.items!!.map { it.uri }

    private val settingsItem get() = I(10L, SettingsPoints.MINE_PREFERENCE_URI)
    private val entryItem get() = I(SettingsPoints.MINE_ENTRY_ID, SettingsPoints.MINE_ENTRY_URI)

    @Test
    fun filterDropsHiddenItemsByUriOrByIdWhenThereIsNoUri() {
        val services = G(items = listOf(I(1, "a://1"), I(2, "a://2"), I(3, null), I(4, "")))
        val anchor = G(items = listOf(I(5, "a://5"), settingsItem))
        val result = filter(listOf(services, anchor), "item:a://1", "item_id:3", "item_id:4")
        assertEquals(listOf(services, anchor), result.groups)
        assertEquals(listOf("a://2"), uris(services))
        assertEquals(0, result.removedGroups)
        assertEquals(3, result.removedItems)
    }

    @Test
    fun filterDropsANonAnchorGroupWhoseItemsAreAllHidden() {
        val gone = G(items = listOf(I(1, "a://1"), I(2, "a://2")))
        val kept = G(items = listOf(I(3, "a://3")))
        val anchor = G(items = listOf(settingsItem))
        val result = filter(listOf(gone, kept, anchor), "item:a://1", "item:a://2")
        assertEquals(listOf(kept, anchor), result.groups)
        assertEquals(1, result.removedGroups)
        assertEquals(2, result.removedItems)
    }

    @Test
    fun filterKeepsTheAnchorGroupEvenWhenEveryServerItemInItIsHidden() {
        val anchor = G(items = listOf(I(1, "a://1"), I(2, "a://2")))
        val before = G(items = listOf(I(3, "a://3")))
        val result = filter(listOf(before, anchor), "item:a://1", "item:a://2")
        assertEquals(listOf(before, anchor), result.groups)
        assertEquals(emptyList<I>(), anchor.items)
        assertEquals(0, result.removedGroups)
        assertEquals(2, result.removedItems)
    }

    @Test
    fun theAnchorIsTheGroupHoldingTheSettingsRowEvenWhenItIsNotLast() {
        val withSettings = G(items = listOf(I(1, "a://1"), settingsItem))
        val after = G(items = listOf(I(2, "a://2")))
        val result = filter(listOf(withSettings, after), "item:a://1", "item:a://2")
        assertEquals(listOf(withSettings), result.groups)
        assertEquals(listOf(SettingsPoints.MINE_PREFERENCE_URI), uris(withSettings))
        assertEquals(1, result.removedGroups)
    }

    @Test
    fun withoutASettingsRowTheAnchorIsTheLastGroupWithAListThatIsNotACard() {
        val first = G(items = listOf(I(1, "a://1")))
        val last = G(items = listOf(I(2, "a://2")))
        val creator = G(moduleType = 1, items = listOf(I(3, "a://3")))
        val banner = G(gwType = 1, items = null)
        val result = filter(listOf(first, last, creator, banner), "item:a://1", "item:a://2", "item:a://3")
        assertEquals(listOf(last, banner), result.groups)
        assertEquals(emptyList<I>(), last.items)
        assertEquals(2, result.removedGroups)
    }

    @Test
    fun withOnlyCardGroupsTheAnchorFallsBackToTheLastGroupWithAList() {
        val creator = G(moduleType = 1, items = listOf(I(1, "a://1")))
        val notice = G(moduleType = 3, items = listOf(I(2, "a://2")))
        val result = filter(listOf(creator, notice), "item:a://1", "item:a://2")
        assertEquals(listOf(notice), result.groups)
        assertEquals(emptyList<I>(), notice.items)
    }

    @Test
    fun filterNeverRemovesAProtectedItemEvenIfItsTokenIsHidden() {
        val anchor = G(items = listOf(I(1, "a://1"), entryItem, settingsItem))
        val result = filter(
            listOf(anchor),
            "item:a://1", "item:${SettingsPoints.MINE_ENTRY_URI}", "item:${SettingsPoints.MINE_PREFERENCE_URI}", "item_id:${SettingsPoints.MINE_ENTRY_ID}",
        )
        assertEquals(listOf(SettingsPoints.MINE_ENTRY_URI, SettingsPoints.MINE_PREFERENCE_URI), uris(anchor))
        assertEquals(1, result.removedItems)
    }

    @Test
    fun aNonAnchorGroupHoldingOnlyAProtectedItemSurvivesItsOwnHiding() {
        val odd = G(items = listOf(I(1, "a://1"), entryItem))
        val anchor = G(items = listOf(settingsItem))
        val result = filter(listOf(odd, anchor), "item:a://1", "item:${SettingsPoints.MINE_ENTRY_URI}")
        assertEquals(listOf(odd, anchor), result.groups)
        assertEquals(listOf(SettingsPoints.MINE_ENTRY_URI), uris(odd))
    }

    @Test
    fun filterHidesTheCreatorComposeAndNoticeCardsOnlyWhenTheirBlockIsHidden() {
        val creator = G(moduleType = 1, items = listOf(I(1, "a://1")))
        val compose = G(gwType = 1, items = null)
        val notice = G(moduleType = 3, items = listOf(I(2, "a://2")))
        val anchor = G(items = listOf(settingsItem))
        val all = listOf(creator, compose, notice, anchor)

        val untouched = filter(all, "block:vip", "block:cast")
        assertEquals(all, untouched.groups)
        assertEquals(0, untouched.removedGroups)

        assertEquals(listOf(compose, notice, anchor), filter(all, MineBlock.CREATOR.token).groups)
        assertEquals(listOf(creator, notice, anchor), filter(all, MineBlock.COMPOSE.token).groups)
        assertEquals(listOf(creator, compose, anchor), filter(all, MineBlock.NOTICE.token).groups)
        val everything = filter(all, MineBlock.CREATOR.token, MineBlock.COMPOSE.token, MineBlock.NOTICE.token)
        assertEquals(listOf(anchor), everything.groups)
        assertEquals(3, everything.removedGroups)
    }

    @Test
    fun filterLeavesGroupsWithoutAListAndEmptyListsAlone() {
        val banner = G(items = null)
        val empty = G(items = emptyList())
        val anchor = G(items = listOf(settingsItem))
        val result = filter(listOf(banner, empty, anchor), "item:a://1")
        assertEquals(listOf(banner, empty, anchor), result.groups)
        assertEquals(0, result.removedGroups)
        assertEquals(0, result.removedItems)
    }

    @Test
    fun filterWithNothingHiddenWritesFreshItemListsWithoutReportingChanges() {
        val a = G(items = listOf(I(1, "a://1")))
        val anchor = G(items = listOf(settingsItem))
        val result = filter(listOf(a, anchor))
        assertEquals(listOf(a, anchor), result.groups)
        assertEquals(listOf("a://1"), uris(a))
        assertFalse(result.changed)
        assertEquals(0, result.removedGroups + result.removedItems)
        assertTrue(filter(emptyList(), "block:vip").groups.isEmpty())
    }

    @Test
    fun theMinimalPresetOnTheTemplateKeepsTheLibraryAndTheAnchor() {
        val template = MineSnapshot.defaultTemplate()
        val hidden = MinePurifyPreset.minimalTokens(template)
        val groups = template.groups.map { group -> G(group.moduleType, group.gwType, group.items.map { I(it.id, it.uri) }) }
        val result = filter(groups, *hidden.toTypedArray())
        assertEquals(listOf(4, 3), result.groups.map { it.items!!.size })
        assertEquals(2, result.removedGroups)
        assertEquals(
            listOf("bilibili://podcast", SettingsPoints.MINE_ENTRY_URI, SettingsPoints.MINE_PREFERENCE_URI),
            uris(result.groups.last()),
        )
    }

    @Test
    fun theSummaryCountsOnlyValidUnprotectedTokens() {
        assertEquals("未隐藏任何模块", minePurifySummary(""))
        assertEquals("未隐藏任何模块", minePurifySummary("bogus\nitem:${SettingsPoints.MINE_ENTRY_URI}"))
        assertEquals("已隐藏 2 项", minePurifySummary("block:vip\nitem:a://1\nblock:vip\nbogus"))
        assertEquals(Features.MINE_PURIFY_HIDDEN, minePurifySetting.key)
        assertEquals("已隐藏 1 项", minePurifySetting.summary("block:cast"))
    }

    @Test
    fun theFeatureIsRegisteredOffByDefaultInTheMineCategoryAndHooksTheSectionsPoint() {
        val feature = Features.byKey(Features.MINE_PURIFY)!!
        assertFalse(feature.defaultOn)
        assertEquals(Category.MINE, feature.category)
        assertSame(minePurifySetting, feature.setting)
        val rule = feature.rules.single() as Rule.Method
        assertEquals(SettingsPoints.MINE_SECTIONS_UPDATE, rule.target)
    }

    @Test
    fun theRuleWatchesWhenSomethingIsHiddenAndProceedsWhenNothingIs() {
        val rule = Features.byKey(Features.MINE_PURIFY)!!.rules.single() as Rule.Method
        val call = Call(emptyList(), Void.TYPE)
        val config = Config(Features.all)
        config.reload(flags())
        assertEquals(Outcome.Proceed, rule.decide(call))
        config.reload(flags(strings = mapOf(Features.MINE_PURIFY_HIDDEN to "block:vip")))
        assertEquals(Outcome.Watched, rule.decide(call))
        config.reload(flags(strings = mapOf(Features.MINE_PURIFY_HIDDEN to "bogus\nitem:${SettingsPoints.MINE_ENTRY_URI}")))
        assertEquals(Outcome.Proceed, rule.decide(call))
        config.reload(flags())
        assertEquals(Outcome.Proceed, rule.decide(call))
    }
}
