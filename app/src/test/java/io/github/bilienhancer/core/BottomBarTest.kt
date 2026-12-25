package io.github.bilienhancer.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class BottomBarTest {
    private val serialName = "tv.danmaku.bili.khomeapi.frame.HomeTabData"
    private val method = MethodRef("tv.danmaku.bili.ui.main2.resource.MainResourceManager", "e", listOf("int", "java.util.List"))
    private val all = listOf("home", "dynamic", "publish", "会员购Bottom", "我的Bottom")

    class FakeTab(private val id: String?) {
        fun getReporterId(): String? = id
    }

    private fun router(hidden: String, enabled: Boolean = true) = Router(
        Features.all,
        Config(Features.all).apply {
            reload(flags(booleans = mapOf(Features.HIDE_BOTTOM_BAR to enabled), strings = mapOf("hide_bottom_tabs" to hidden)), "test")
        },
        RecordingLogger(),
    )

    private fun envelope(ids: List<String>) =
        """{"code":0,"data":{"top":[{"tab_id":"publish"}],"bottom":[${ids.joinToString(",") { """{"tab_id":"$it"}""" }}]}}"""

    private fun Router.json(ids: List<String> = all): List<String> {
        val data = JSONObject(applyKx(serialName, envelope(ids), "data")).getJSONObject("data")
        assertEquals("the top bar is left alone", 1, data.getJSONArray("top").length())
        val bottom = data.getJSONArray("bottom")
        return List(bottom.length()) { bottom.getJSONObject(it).getString("tab_id") }
    }

    private fun Router.legacy(tabs: List<Any?>) =
        decide(method, Call(listOf(0, tabs), List::class.java, listOf(Int::class.javaPrimitiveType!!, List::class.java)))

    @Test
    fun bothPathsDropTheChosenTabsAndKeepTheOrder() {
        val router = router("publish,会员购Bottom")
        assertEquals(listOf("home", "dynamic", "我的Bottom"), router.json())
        val tabs = all.map(::FakeTab)
        assertEquals(Outcome.Rewrite(listOf(0, listOf(tabs[0], tabs[1], tabs[4]))), router.legacy(tabs))
    }

    @Test
    fun theLegacyPathHandsOverAMutableCopyBecauseTheHostSortsItAndCachesTheOriginal() {
        val tabs = all.mapTo(ArrayList(), ::FakeTab)
        val kept = (router("publish").legacy(tabs) as Outcome.Rewrite).args[1] as MutableList<*>
        kept.clear()
        assertEquals(5, tabs.size)
    }

    @Test
    fun nothingChosenEverythingChosenOrSwitchedOffLeavesTheBarAlone() {
        for ((hidden, enabled) in listOf("" to true, all.joinToString(",") to true, "publish" to false)) {
            val router = router(hidden, enabled)
            for (tabs in listOf(all, all + "activity")) {
                assertEquals(tabs, router.json(tabs))
                assertEquals(Outcome.Proceed, router.legacy(tabs.map(::FakeTab)))
            }
        }
    }

    @Test
    fun tabsItDoesNotKnowStay() {
        val router = router("publish")
        assertEquals(listOf("activity"), router.json(listOf("activity", "publish")))
        val unknown = listOf(FakeTab("activity"), FakeTab(null))
        assertEquals(Outcome.Rewrite(listOf(0, unknown)), router.legacy(unknown + FakeTab("publish")))
        assertEquals(Outcome.Proceed, router.legacy(emptyList()))
    }
}
