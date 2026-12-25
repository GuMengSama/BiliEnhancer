package io.github.bilienhancer.hook

import androidx.compose.runtime.mutableStateOf
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.fakehost.FakeMenu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

class NewPageMenuTest {
    private var downloads = true
    private val entries = listOf(
        DescLinkEntry("视频数据", "data@500", { true }) {},
        DescLinkEntry("下载视频", "down@500", { downloads }) {},
    )
    private val log = RecordingLogger()
    private val menu = NewPageMenu(log, entries)

    private val hostItem = FakeMenu.Item(
        "report", FakeMenu.KSettingItemType(), FakeMenu.KSettingItemStyle(), "举报", "", false, emptyMap(), 0, FakeMenu.Badge(),
    )
    private val hostGroup = FakeMenu.Group(FakeMenu.KGroupStyle(), listOf(hostItem))

    private fun page(vararg groups: Any) = FakeMenu(mutableStateOf(FakeMenu.Panel(groups.toList())))

    private fun FakeMenu.groups() = (r.value as FakeMenu.Panel).a.map { it as FakeMenu.Group }

    private fun FakeMenu.titles() = groups().map { group -> group.b.map { (it as FakeMenu.Item).d } }

    @Test
    fun theEntriesFollowTheHostsGroupsOnce() {
        val page = page(hostGroup)
        menu.addTo(page)
        menu.addTo(page)
        assertEquals(listOf(listOf("举报"), listOf("视频数据", "下载视频")), page.titles())
        assertSame(hostGroup, page.groups().first())
        val item = page.groups().last().b.first() as FakeMenu.Item
        assertEquals("data@500", item.e)
        assertFalse(item.f)
        assertEquals(emptyList<String>(), log.warns)
    }

    @Test
    fun anEntrySwitchedOffIsLeftOut() {
        downloads = false
        val page = page(hostGroup)
        menu.addTo(page)
        assertEquals(listOf(listOf("举报"), listOf("视频数据")), page.titles())
    }

    @Test
    fun anEmptyOrUnknownPanelStaysAsItIs() {
        val empty = page()
        menu.addTo(empty)
        assertEquals(emptyList<Any>(), empty.groups())
        val unknown = FakeMenu(mutableStateOf(listOf("x")))
        menu.addTo(unknown)
        assertEquals(listOf("x"), unknown.r.value)
    }

    @Test
    fun aTapOnAnItemOfTheHostStaysWithTheHost() {
        assertFalse(menu.open(Any(), hostItem))
    }
}
