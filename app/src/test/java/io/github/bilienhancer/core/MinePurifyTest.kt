package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MinePurifyTest {
    private val wallet = "item:bilibili://bilipay/mine_wallet"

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
    fun theCodecRoundTripsTheTemplateAndALiveSnapshot() {
        val template = MineSnapshot.defaultTemplate()
        assertEquals(template, MineSnapshotCodec.decode(MineSnapshotCodec.encode(template)))
        val live = MineSnapshot(
            topBar = listOf(MineBlock.MESSAGE, MineBlock.ANSWER),
            hasVipBanner = false,
            hasLiveTip = true,
            groups = listOf(
                MineSnapshotGroup(
                    "t \"q\" \n✓", 2, 3, 1, "b", "s", "go",
                    listOf(
                        MineSnapshotItem(-1L, "x", "", false),
                        MineSnapshotItem(2L, "y", "u://v", true, icon = "local:2"),
                        MineSnapshotItem(3L, "z", "u://z", icon = "https://x/a.png"),
                    ),
                ),
            ),
            capturedAt = 1_700_000_000_000L,
        )
        val decoded = MineSnapshotCodec.decode(MineSnapshotCodec.encode(live))
        assertEquals(live, decoded)
        assertTrue(decoded!!.isLive)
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
    fun cardBlocksControlWholeCardsAndItemTokensControlCreatorItems() {
        val anchor = G(items = listOf(settingsItem))

        // Creator without items: controlled by block:creator.
        val creatorBanner = G(moduleType = 1, items = emptyList())
        assertEquals(listOf(anchor), filter(listOf(creatorBanner, anchor), MineBlock.CREATOR.token).groups)
        assertEquals(listOf(creatorBanner, anchor), filter(listOf(creatorBanner, anchor)).groups)

        // Creator with items: item tokens hide them one by one, block:creator hides them all.
        val creatorGrid = G(moduleType = 1, items = listOf(I(1, "a://c1"), I(2, "a://c2")))
        assertEquals(listOf(anchor), filter(listOf(creatorGrid, anchor), MineBlock.CREATOR.token).groups)
        val partial = filter(listOf(creatorGrid, anchor), "item:a://c2")
        assertEquals(listOf(creatorGrid, anchor), partial.groups)
        assertEquals(listOf("a://c1"), uris(creatorGrid))

        // Recommend and notice with items: controlled by block:compose / block:notice, ignoring item tokens.
        val composeWithItems = G(gwType = 1, items = listOf(I(3, "a://r1")))
        val noticeWithItems = G(moduleType = 3, items = listOf(I(4, "a://n1")))
        val keptCards = filter(listOf(composeWithItems, noticeWithItems, anchor), "item:a://r1", "item:a://n1")
        assertEquals(listOf(composeWithItems, noticeWithItems, anchor), keptCards.groups)
        assertEquals(listOf("a://r1"), uris(composeWithItems))
        assertEquals(listOf("a://n1"), uris(noticeWithItems))
        val droppedCards = filter(listOf(composeWithItems, noticeWithItems, anchor), MineBlock.COMPOSE.token, MineBlock.NOTICE.token)
        assertEquals(listOf(anchor), droppedCards.groups)
    }
}
