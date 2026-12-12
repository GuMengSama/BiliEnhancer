package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MineLayoutTest {
    private val snapshot = MineSnapshot.defaultTemplate()
    private val offline = "item:bilibili://main/drawer/offline"

    private fun blocks(hidden: Set<String> = emptySet(), preview: Boolean = false) = MineLayout.of(snapshot, hidden, preview)

    private inline fun <reified T : MineCanvasBlock> List<MineCanvasBlock>.all(): List<T> = filterIsInstance<T>()

    private fun grids(list: List<MineCanvasBlock>) = list.all<MineCanvasBlock.Grid>()

    private fun titled(list: List<MineCanvasBlock>, title: String): MineCanvasBlock =
        list.first { (it as? MineCanvasBlock.Grid)?.title?.text == title || (it as? MineCanvasBlock.Rows)?.title?.text == title }

    @Test
    fun theEditViewMarksHiddenBlocksButKeepsThem() {
        val list = blocks(setOf(MineBlock.VIP_BANNER.token, MineBlock.SCAN.token, MineBlock.CREATOR.token, offline))
        assertTrue(list.all<MineCanvasBlock.VipBanner>().single().marked)
        assertTrue(list.all<MineCanvasBlock.CreatorBanner>().single().marked)
        val bar = list.all<MineCanvasBlock.TopBar>().single()
        assertEquals(snapshot.topBar, bar.buttons.map { it.block })
        assertEquals(listOf(MineBlock.SCAN), bar.buttons.filter { it.marked }.map { it.block })
        val tile = grids(list).first().rows.flatten().first { it.token == offline }
        assertTrue(tile.marked)
        assertTrue(tile.tappable)
    }

    @Test
    fun thePreviewDropsHiddenBlocksAndRefillsGridRowsOfFour() {
        val firstGrid = snapshot.groups.first { it.title == "我的服务" }
        val hiddenTokens = firstGrid.items.take(3).map { it.token!! }.toSet() + MineBlock.VIP_BANNER.token + MineBlock.CREATOR.token + MineBlock.SCAN.token
        val list = blocks(hiddenTokens, preview = true)
        assertTrue(list.all<MineCanvasBlock.VipBanner>().isEmpty())
        assertTrue(list.all<MineCanvasBlock.CreatorBanner>().isEmpty())
        assertEquals(
            listOf(MineBlock.CAST, MineBlock.THEME, MineBlock.DARK_MODE),
            list.all<MineCanvasBlock.TopBar>().single().buttons.map { it.block },
        )
        val services = titled(list, "我的服务") as MineCanvasBlock.Grid
        assertEquals(firstGrid.items.size - 3, services.rows.sumOf { it.size })
        assertEquals(listOf(4, 4, 4), services.rows.map { it.size })
        assertEquals(firstGrid.items[3].title, services.rows[0][0].title)
        assertTrue(services.rows.flatten().none { it.marked })
    }

    @Test
    fun protectedItemsAreNeverMarkedOrTappableAndNeverLeaveThePreview() {
        val protectedTokens = snapshot.groups.flatMap { it.items }.filter { MineLayout.isProtectedItem(it) }.map { "item:${it.uri}" }.toSet()
        assertEquals(2, protectedTokens.size)
        for (preview in listOf(false, true)) {
            val rows = (blocks(protectedTokens, preview).last() as MineCanvasBlock.Rows).items
            val protectedRows = rows.filter { it.title == "设置" || it.title == "BiliEnhancer" }
            assertEquals(2, protectedRows.size)
            assertTrue(protectedRows.none { it.marked || it.tappable })
        }
    }

    @Test
    fun aSectionWithNoHideableItemsOffersNoBulkToggle() {
        val only = snapshot.copy(
            groups = listOf(
                MineSnapshotGroup(
                    "更多服务", 2, 0, 0,
                    items = listOf(MineSnapshotItem(10L, "设置", SettingsPoints.MINE_PREFERENCE_URI, protected = true)),
                ),
            ),
        )
        val title = (MineLayout.of(only, emptySet(), false).last() as MineCanvasBlock.Rows).title!!
        assertFalse(title.bulk)
        assertFalse(title.allHidden)
    }

    @Test
    fun thePreviewDropsAGroupWithEveryHideableItemHiddenExceptTheOneHoldingSettings() {
        val grid = snapshot.groups.first { it.title == "我的服务" }
        val more = snapshot.groups.first { it.title == "更多服务" }
        val hidden = (grid.items + more.items).filterNot { MineLayout.isProtectedItem(it) }.map { it.token!! }.toSet()
        val preview = blocks(hidden, preview = true)
        assertTrue(preview.none { (it as? MineCanvasBlock.Grid)?.title?.text == "我的服务" })
        val rows = titled(preview, "更多服务") as MineCanvasBlock.Rows
        assertEquals(listOf("BiliEnhancer", "设置"), rows.items.map { it.title })
        val edit = blocks(hidden, preview = false)
        assertEquals(grid.items.size, (titled(edit, "我的服务") as MineCanvasBlock.Grid).rows.sumOf { it.size })
    }

    @Test
    fun aGroupKeepingAnItemWithoutATokenStaysInThePreview() {
        val shot = snapshot.copy(
            groups = snapshot.groups + MineSnapshotGroup(
                "杂项", 1, 0, 0,
                items = listOf(MineSnapshotItem(1L, "甲", "bilibili://a"), MineSnapshotItem(0L, "无名", "")),
            ),
        )
        val grid = titled(MineLayout.of(shot, setOf("item:bilibili://a"), preview = true), "杂项") as MineCanvasBlock.Grid
        assertEquals(listOf("无名"), grid.rows.flatten().map { it.title })
    }

    @Test
    fun cardsAndBannersFollowTheirBlockAndKeepTheirTitles() {
        val cards = MineSnapshot(
            topBar = emptyList(), hasVipBanner = false, hasLiveTip = true,
            groups = listOf(
                MineSnapshotGroup("", 0, 0, 1),
                MineSnapshotGroup("通知", 0, 3, 0),
                MineSnapshotGroup("创作中心", 1, 1, 0),
            ),
        )
        val edit = MineLayout.of(cards, setOf(MineBlock.NOTICE.token), preview = false)
        assertEquals(
            listOf(
                MineCanvasBlock.Card(MineBlock.COMPOSE, "推荐更新卡片", false),
                MineCanvasBlock.Card(MineBlock.NOTICE, "通知", true),
                MineCanvasBlock.CreatorBanner("发布你的第一个视频", "", "有奖发布", false),
            ),
            edit.filter { it is MineCanvasBlock.Card || it is MineCanvasBlock.CreatorBanner },
        )
        assertTrue(edit.any { it is MineCanvasBlock.LiveTip })
        val preview = MineLayout.of(cards, setOf(MineBlock.NOTICE.token, MineBlock.LIVE_TIP.token), preview = true)
        assertEquals(listOf(MineBlock.COMPOSE), preview.all<MineCanvasBlock.Card>().map { it.block })
        assertTrue(preview.none { it is MineCanvasBlock.LiveTip })
    }

    @Test
    fun anItemIsClickableOnlyWhenTheFrameworkIsConnectedAndTheItemCanBeHidden() {
        val hideable = MineCanvasItem("历史记录", "", "item:bilibili://main/drawer/history", marked = false, tappable = true)
        val fixed = hideable.copy(tappable = false)
        assertTrue(hideable.clickable(connected = true))
        assertFalse("a disconnected module cannot save, so no ripple", hideable.clickable(connected = false))
        assertFalse(fixed.clickable(connected = true))
        assertFalse(fixed.clickable(connected = false))
    }
}
