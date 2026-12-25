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
    fun aMissingDescriptionHookIsReportedLikeAnyOther() {
        val status = router.featureStatuses(installedPoints(*(router.methodTargets - SET_TEXT).toTypedArray())).single().status
        assertEquals(HookStatus.Unhooked(listOf(SET_TEXT.id)), status)
    }

    private abstract class FakeEntries : VideoEntries {
        override fun addTo(menu: Any) = Unit
        override fun open(click: Any, item: Any) = false
    }
}
