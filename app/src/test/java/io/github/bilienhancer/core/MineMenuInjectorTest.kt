package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

private class FakeItem(val title: String, val uri: String?)

private class FakeGroup(val items: MutableList<FakeItem>?)

private object FakeMineMenu : MineMenu<FakeGroup, FakeItem> {
    override fun itemsOf(group: FakeGroup): MutableList<FakeItem>? = group.items
    override fun uriOf(item: FakeItem): String? = item.uri
}

class MineMenuInjectorTest {
    @Test
    fun insertsRightBeforePreferenceAnchorWhenPresent() {
        val g1 = FakeGroup(mutableListOf(FakeItem("历史记录", "activity://history")))
        val g2 = FakeGroup(mutableListOf(FakeItem("联系客服", "activity://help"), FakeItem("设置", SettingsPoints.MINE_PREFERENCE_URI)))

        val result = MineMenuInjector.insertBeforePreference(
            FakeMineMenu,
            listOf(g1, g2),
            SettingsPoints.MINE_PREFERENCE_URI,
            SettingsPoints.MINE_ENTRY_URI,
        ) { FakeItem("BiliEnhancer", SettingsPoints.MINE_ENTRY_URI) }

        assertEquals(MineInjection.INSERTED, result)
        assertEquals(listOf("历史记录"), g1.items!!.map { it.title })
        assertEquals(listOf("联系客服", "BiliEnhancer", "设置"), g2.items!!.map { it.title })
    }

    @Test
    fun appendsToLastGroupWithListWhenAnchorIsAbsent() {
        val g1 = FakeGroup(mutableListOf(FakeItem("联系客服", "activity://help")))
        val g2 = FakeGroup(mutableListOf(FakeItem("我的钱包", "activity://wallet")))
        val g3 = FakeGroup(null)

        val result = MineMenuInjector.insertBeforePreference(
            FakeMineMenu,
            listOf(g1, g2, g3),
            SettingsPoints.MINE_PREFERENCE_URI,
            SettingsPoints.MINE_ENTRY_URI,
        ) { FakeItem("BiliEnhancer", SettingsPoints.MINE_ENTRY_URI) }

        assertEquals(MineInjection.INSERTED, result)
        assertEquals(listOf("联系客服"), g1.items!!.map { it.title })
        assertEquals(listOf("我的钱包", "BiliEnhancer"), g2.items!!.map { it.title })
    }

    @Test
    fun isIdempotentWhenEntryAlreadyExists() {
        val g1 = FakeGroup(mutableListOf(FakeItem("BiliEnhancer", SettingsPoints.MINE_ENTRY_URI)))
        val g2 = FakeGroup(mutableListOf(FakeItem("设置", SettingsPoints.MINE_PREFERENCE_URI)))
        var created = 0

        val result = MineMenuInjector.insertBeforePreference(
            FakeMineMenu,
            listOf(g1, g2),
            SettingsPoints.MINE_PREFERENCE_URI,
            SettingsPoints.MINE_ENTRY_URI,
        ) {
            created++
            FakeItem("BiliEnhancer", SettingsPoints.MINE_ENTRY_URI)
        }

        assertEquals(MineInjection.ALREADY_THERE, result)
        assertEquals(0, created)
        assertEquals(listOf("BiliEnhancer"), g1.items!!.map { it.title })
        assertEquals(listOf("设置"), g2.items!!.map { it.title })
    }

    @Test
    fun returnsNoTargetOnEmptyGroupsOrNullLists() {
        var created = 0
        val create = {
            created++
            FakeItem("BiliEnhancer", SettingsPoints.MINE_ENTRY_URI)
        }

        assertEquals(
            MineInjection.NO_TARGET,
            MineMenuInjector.insertBeforePreference(
                FakeMineMenu,
                emptyList(),
                SettingsPoints.MINE_PREFERENCE_URI,
                SettingsPoints.MINE_ENTRY_URI,
                create,
            ),
        )
        assertEquals(
            MineInjection.NO_TARGET,
            MineMenuInjector.insertBeforePreference(
                FakeMineMenu,
                listOf(FakeGroup(null), FakeGroup(null)),
                SettingsPoints.MINE_PREFERENCE_URI,
                SettingsPoints.MINE_ENTRY_URI,
                create,
            ),
        )
        assertEquals(0, created)
    }
}
