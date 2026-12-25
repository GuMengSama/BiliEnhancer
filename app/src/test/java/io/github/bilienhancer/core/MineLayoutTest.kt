package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MineLayoutTest {
    private val snapshot = MineSnapshot.defaultTemplate()

    private fun blocks(hidden: Set<String> = emptySet(), preview: Boolean = false) = MineLayout.of(snapshot, hidden, preview)

    private inline fun <reified T : MineCanvasBlock> List<MineCanvasBlock>.all(): List<T> = filterIsInstance<T>()

    private fun titled(list: List<MineCanvasBlock>, title: String): MineCanvasBlock =
        list.first { (it as? MineCanvasBlock.Grid)?.title?.text == title || (it as? MineCanvasBlock.Rows)?.title?.text == title }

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
    fun minimalPresetAndMixedSavedSetsAreRestorableAcrossEditorPreviewAndPurifierForAllSpecialGroups() {
        val anchor = MineSnapshotGroup(
            "更多服务", style = 2, moduleType = 0, gwType = 0,
            items = listOf(MineSnapshotItem(10L, "设置", SettingsPoints.MINE_PREFERENCE_URI, protected = true)),
        )
        val creatorItem = MineSnapshotItem(101L, "稿件管理", "bilibili://creator/archive")
        val creatorItem2 = MineSnapshotItem(102L, "数据中心", "bilibili://creator/data")
        val composeItem = MineSnapshotItem(201L, "推荐项", "bilibili://compose/item")
        val noticeItem = MineSnapshotItem(301L, "通知项", "bilibili://notice/item")

        data class Case(
            val name: String,
            val group: MineSnapshotGroup,
            val block: MineBlock,
            val restoreToken: String,
            val mixedTokens: Set<String>,
            val isCard: Boolean,
        )

        val cases = listOf(
            Case(
                "creator without items",
                MineSnapshotGroup("创作中心", style = 1, moduleType = 1, gwType = 0),
                MineBlock.CREATOR,
                MineBlock.CREATOR.token,
                setOf(MineBlock.CREATOR.token),
                isCard = true,
            ),
            Case(
                "creator with items",
                MineSnapshotGroup("创作中心", style = 1, moduleType = 1, gwType = 0, items = listOf(creatorItem, creatorItem2)),
                MineBlock.CREATOR,
                creatorItem.token!!,
                setOf(MineBlock.CREATOR.token, creatorItem.token!!, creatorItem2.token!!),
                isCard = false,
            ),
            Case(
                "recommend without items",
                MineSnapshotGroup("推荐", style = 1, moduleType = 0, gwType = 1),
                MineBlock.COMPOSE,
                MineBlock.COMPOSE.token,
                setOf(MineBlock.COMPOSE.token),
                isCard = true,
            ),
            Case(
                "recommend with items",
                MineSnapshotGroup("推荐", style = 1, moduleType = 0, gwType = 1, items = listOf(composeItem)),
                MineBlock.COMPOSE,
                MineBlock.COMPOSE.token,
                setOf(MineBlock.COMPOSE.token, composeItem.token!!),
                isCard = true,
            ),
            Case(
                "notice without items",
                MineSnapshotGroup("通知", style = 1, moduleType = 3, gwType = 0),
                MineBlock.NOTICE,
                MineBlock.NOTICE.token,
                setOf(MineBlock.NOTICE.token),
                isCard = true,
            ),
            Case(
                "notice with items",
                MineSnapshotGroup("通知", style = 1, moduleType = 3, gwType = 0, items = listOf(noticeItem)),
                MineBlock.NOTICE,
                MineBlock.NOTICE.token,
                setOf(MineBlock.NOTICE.token, noticeItem.token!!),
                isCard = true,
            ),
        )

        for (case in cases) {
            val page = MineSnapshot(topBar = emptyList(), hasVipBanner = false, hasLiveTip = false, groups = listOf(case.group, anchor))
            val minimal = MinePurifyPreset.minimalTokens(page)
            if (case.isCard) {
                assertEquals(case.name, setOf(case.block.token), minimal)
            } else {
                assertEquals(case.name, setOf(creatorItem.token!!, creatorItem2.token!!), minimal)
            }

            // Fresh minimal tokens, a saved set that holds both block and item tokens, and an older one that holds only the block.
            for (initial in listOf(minimal, case.mixedTokens, setOf(case.block.token))) {
                val controller = MineEditorController(page, initial)
                // Initially hidden in edit view, preview, and real purifier.
                val editBefore = controller.blocks()
                val previewBefore = MineLayout.of(page, controller.hidden, preview = true)
                assertTrue("${case.name}: hidden in preview", previewBefore.none { it is MineCanvasBlock.CreatorBanner || it is MineCanvasBlock.Card || it is MineCanvasBlock.Grid })
                if (case.isCard) {
                    val cardMarked = editBefore.filterIsInstance<MineCanvasBlock.CreatorBanner>().singleOrNull()?.marked
                        ?: editBefore.filterIsInstance<MineCanvasBlock.Card>().single().marked
                    assertTrue("${case.name}: marked in edit view", cardMarked)
                } else {
                    val grid = editBefore.filterIsInstance<MineCanvasBlock.Grid>().single()
                    assertTrue("${case.name}: all items marked", grid.rows.flatten().all { it.marked })
                    assertTrue("${case.name}: bulk button shows 全显", grid.title!!.allHidden)
                }

                // Restore using the control exposed in edit view.
                controller.toggle(case.restoreToken)!!
                val editAfter = controller.blocks()
                val previewAfter = MineLayout.of(page, controller.hidden, preview = true)
                if (case.isCard) {
                    val editMarked = editAfter.filterIsInstance<MineCanvasBlock.CreatorBanner>().singleOrNull()?.marked
                        ?: editAfter.filterIsInstance<MineCanvasBlock.Card>().single().marked
                    assertEquals("${case.name}: unmarked in edit view", false, editMarked)
                    assertTrue("${case.name}: restored in preview", previewAfter.any { it is MineCanvasBlock.CreatorBanner || it is MineCanvasBlock.Card })
                } else {
                    val editGrid = editAfter.filterIsInstance<MineCanvasBlock.Grid>().single()
                    assertEquals(listOf(false, true), editGrid.rows.flatten().map { it.marked })
                    val previewGrid = previewAfter.filterIsInstance<MineCanvasBlock.Grid>().single()
                    assertEquals(listOf(creatorItem.title), previewGrid.rows.flatten().map { it.title })

                    // Restoring the whole section via bulk toggle also works on mixed sets.
                    val bulkController = MineEditorController(page, initial)
                    val title = bulkController.blocks().filterIsInstance<MineCanvasBlock.Grid>().single().title!!
                    bulkController.bulk(title)!!
                    val previewBulk = MineLayout.of(page, bulkController.hidden, preview = true).filterIsInstance<MineCanvasBlock.Grid>().single()
                    assertEquals(listOf(creatorItem.title, creatorItem2.title), previewBulk.rows.flatten().map { it.title })
                }
            }
        }
    }

    @Test
    fun summaryCountsOnlyWhatTheEditorMarksAsHidden() {
        val anchor = MineSnapshotGroup(
            "更多服务", style = 2, moduleType = 0, gwType = 0,
            items = listOf(MineSnapshotItem(10L, "设置", SettingsPoints.MINE_PREFERENCE_URI, protected = true)),
        )
        val c1 = MineSnapshotItem(101L, "稿件管理", "bilibili://creator/archive")
        val c2 = MineSnapshotItem(102L, "数据中心", "bilibili://creator/data")
        val composeItem = MineSnapshotItem(201L, "推荐项", "bilibili://compose/item")
        val noticeItem = MineSnapshotItem(301L, "通知项", "bilibili://notice/item")
        val keptItem = MineSnapshotItem(401L, "我的钱包", "bilibili://bilipay/mine_wallet")

        val page = MineSnapshot(
            topBar = listOf(MineBlock.CAST),
            hasVipBanner = false,
            hasLiveTip = false,
            groups = listOf(
                MineSnapshotGroup("创作中心", style = 1, moduleType = 1, gwType = 0, items = listOf(c1, c2)),
                MineSnapshotGroup("推荐", style = 1, moduleType = 0, gwType = 1, items = listOf(composeItem)),
                MineSnapshotGroup("通知", style = 1, moduleType = 3, gwType = 0, items = listOf(noticeItem)),
                MineSnapshotGroup("我的服务", style = 1, moduleType = 4, gwType = 0, items = listOf(keptItem)),
                anchor,
            ),
            capturedAt = 1L,
        )

        // Bulk-hiding the creator grid also stores the token of the whole, which is not an item of its own.
        val controller = MineEditorController(page, emptySet())
        val creatorTitle = controller.blocks().filterIsInstance<MineCanvasBlock.Grid>().first { it.title?.text == "创作中心" }.title!!
        val hiddenAll = controller.bulk(creatorTitle)!!
        assertEquals(setOf(c1.token!!, c2.token!!, MineBlock.CREATOR.token), hiddenAll.after)
        assertEquals("已隐藏 2 项", minePurifySummary(MineTargets.encode(hiddenAll.after), page))

        // Mixed or block-only legacy sets for creator grid still count the 2 marked items.
        assertEquals("已隐藏 2 项", minePurifySummary("${MineBlock.CREATOR.token}\n${c1.token}\n${c2.token}", page))
        assertEquals("已隐藏 2 项", minePurifySummary(MineBlock.CREATOR.token, page))

        // The same before the page was ever seen, as after importing a config. The items of other groups do not count for it.
        assertEquals("已隐藏 2 项", minePurifySummary(MineTargets.encode(hiddenAll.after), null))
        assertEquals("已隐藏 2 项", minePurifySummary("${MineBlock.CREATOR.token}\n${keptItem.token}", null))

        // Creator as a banner counts 1 when hidden.
        val bannerPage = page.copy(groups = listOf(MineSnapshotGroup("创作中心", style = 1, moduleType = 1, gwType = 0), anchor))
        assertEquals("已隐藏 1 项", minePurifySummary(MineBlock.CREATOR.token, bannerPage))

        // Compose and notice cards with leftover item tokens count 1 per card, and 0 when only old item tokens remain.
        assertEquals(
            "已隐藏 2 项",
            minePurifySummary("${MineBlock.COMPOSE.token}\n${composeItem.token}\n${MineBlock.NOTICE.token}\n${noticeItem.token}", page),
        )
        assertEquals("未隐藏任何模块", minePurifySummary("${composeItem.token}\n${noticeItem.token}", page))

        // Items and blocks no longer present in the snapshot are not counted.
        assertEquals(
            "未隐藏任何模块",
            minePurifySummary("${MineBlock.VIP_BANNER.token}\n${MineBlock.ANSWER.token}\nitem:bilibili://gone", page),
        )
        assertEquals(
            "已隐藏 1 项",
            minePurifySummary("${MineBlock.VIP_BANNER.token}\nitem:bilibili://gone\n${keptItem.token}", page),
        )
    }

    @Test
    fun aCreatorCentreHiddenAsAWholeStaysHiddenWhenBilibiliChangesWhatItHolds() {
        val archive = MineSnapshotItem(1L, "稿件管理", "bilibili://creator/archive")
        val added = MineSnapshotItem(2L, "新工具", "bilibili://creator/new")
        fun page(vararg items: MineSnapshotItem) = MineSnapshot(
            emptyList(), hasVipBanner = false, hasLiveTip = false,
            groups = listOf(
                MineSnapshotGroup("创作中心", style = 1, moduleType = 1, gwType = 0, items = items.toList()),
                MineSnapshotGroup("更多服务", style = 2, moduleType = 0, gwType = 0, items = listOf(MineSnapshotItem(10L, "设置", SettingsPoints.MINE_PREFERENCE_URI, protected = true))),
            ),
            capturedAt = 1L,
        )
        val editor = MineEditorController(page(archive), emptySet())
        val hidden = editor.bulk(editor.blocks().filterIsInstance<MineCanvasBlock.Grid>().single().title!!)!!.after

        for ((label, next) in listOf("banner" to page(), "new tool" to page(archive, added))) {
            val shown = MineLayout.of(next, hidden, preview = true).filter { it is MineCanvasBlock.CreatorBanner || it is MineCanvasBlock.Grid }
            assertEquals(label, emptyList<MineCanvasBlock>(), shown)
        }
    }
}
