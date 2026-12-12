package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

private class FakeGroup(val items: MutableList<String>?)

private object FakeMineMenu : MineMenu<FakeGroup, String> {
    override fun itemsOf(group: FakeGroup) = group.items
    override fun uriOf(item: String) = item
}

class MineMenuInjectorTest {
    @Test
    fun appendsToLastGroupWithListWhenAnchorIsAbsent() {
        val first = mutableListOf("help")
        val last = mutableListOf("wallet")
        val groups = listOf(FakeGroup(first), FakeGroup(last), FakeGroup(null))
        val result = MineMenuInjector.insertBeforePreference(FakeMineMenu, groups, "settings", "entry") { "entry" }

        assertEquals(MineInjection.INSERTED, result)
        assertEquals(listOf("help"), first)
        assertEquals(listOf("wallet", "entry"), last)
    }

    @Test
    fun returnsNoTargetOnEmptyGroupsOrNullLists() {
        for (groups in listOf(emptyList(), listOf(FakeGroup(null)))) {
            val result = MineMenuInjector.insertBeforePreference(FakeMineMenu, groups, "settings", "entry") {
                error("No entry should be created without a target")
            }
            assertEquals(MineInjection.NO_TARGET, result)
        }
    }
}
