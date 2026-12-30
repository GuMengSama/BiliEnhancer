package io.github.bilienhancer.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoEntriesTest {
    private val feature = Features.byKey(Features.VIDEO_TOOLS)!!
    private val config = Config(listOf(feature)).apply { reload(flags(Features.VIDEO_TOOLS to true)) }
    private val router = Router(listOf(feature), config, RecordingLogger())

    @After
    fun forget() {
        VideoEntriesHost.entries = null
    }

    private fun setText(text: CharSequence?): Outcome = router.decide(
        SET_TEXT,
        Call(listOf(text, "NORMAL"), Void.TYPE, listOf(CharSequence::class.java, Any::class.java), javaClass.classLoader!!, javaClass, "view"),
    )

    @Test
    fun onlyATextTheEntriesWantIsRewritten() {
        assertEquals(Outcome.Proceed, setText("desc"))
        VideoEntriesHost.entries = object : FakeEntries() {
            override fun rewrite(view: Any, text: CharSequence) = if (text == "desc") "$text + links in $view" else null
        }
        assertEquals(Outcome.Rewrite(listOf("desc + links in view", "NORMAL")), setText("desc"))
        assertEquals(Outcome.Proceed, setText("other"))
        assertEquals(Outcome.Proceed, setText(null))
    }

    @Test
    fun theEntriesAreAddedToThePanelOnceItIsFilled() {
        val menus = ArrayList<Any>()
        VideoEntriesHost.entries = object : FakeEntries() {
            override fun addTo(menu: Any) {
                menus += menu
            }
        }
        fun fill(args: List<Any?>, receiver: Any?) {
            val before = menus.size
            val filled = router.decide(NewPage.menu, Call(args, Void.TYPE, args.map { Any::class.java }, receiver = receiver)) as Outcome.After
            assertEquals(before, menus.size)
            filled.action()
        }
        fill(emptyList(), receiver = "9.25 menu")
        fill(listOf("9.26 menu", "reply", "share"), receiver = null)
        assertEquals(listOf<Any>("9.25 menu", "9.26 menu"), menus)
    }

    @Test
    fun theFullScreenPanelGetsWhatTheEntriesPutInIt() {
        fun layOut(content: Any) = router.decide(
            NewPage.fullMenuLayout,
            Call(listOf(true, "modifier", content, "composer", 0), Void.TYPE, List(5) { Any::class.java }, owner = javaClass),
        )
        assertEquals(Outcome.Proceed, layOut("rows"))
        VideoEntriesHost.entries = object : FakeEntries() {
            override fun fullMenuContent(layout: Class<*>, content: Any) = if (content == "rows") "$content + entries" else null
        }
        assertEquals(Outcome.Rewrite(listOf(true, "modifier", "rows + entries", "composer", 0)), layOut("rows"))
        assertEquals(Outcome.Proceed, layOut("rows + entries"))
    }

    @Test
    fun aMissingDescriptionHookIsReportedLikeAnyOther() {
        val status = router.featureStatuses(installedPoints(*(router.methodTargets - SET_TEXT).toTypedArray())).single().status
        assertEquals(HookStatus.Unhooked(listOf(SET_TEXT.id)), status)
    }

    private abstract class FakeEntries : VideoEntries {
        override fun rewrite(view: Any, text: CharSequence): CharSequence? = null
        override fun addTo(menu: Any) = Unit
        override fun open(click: Any, item: Any) = false
        override fun fullMenu(settings: Any, close: Any) = Unit
        override fun fullMenuContent(layout: Class<*>, content: Any): Any? = null
    }
}
