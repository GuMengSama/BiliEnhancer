package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Application
import io.github.bilienhancer.core.RecordingLogger
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DescLinkEntryTest {
    @Test
    fun anEntryWhoseDialogCannotBeBuiltSaysSoAndDoesNotReachTheHost() {
        val activity = Robolectric.buildActivity(Activity::class.java).get()
        val log = RecordingLogger()
        descLinkEntry("下载视频", "icon", log, { true }) {}.onClick(activity)
        assertEquals(0, ShadowToast.shownToastCount())
        descLinkEntry("下载视频", "icon", log, { true }) { error("no such view") }.onClick(activity)
        assertEquals("「下载视频」打开失败", ShadowToast.getTextOfLatestToast())
        assertEquals(1, log.warns.size)
    }
}
