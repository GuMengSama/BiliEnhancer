package io.github.bilienhancer.hook

import android.app.Application
import android.widget.ProgressBar
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class VideoDownloadProgressTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val text = TextView(app)
    private val bar = ProgressBar(app, null, android.R.attr.progressBarStyleHorizontal)

    @Test
    fun barFollowsVideoAloneAndWaitsForBothStreamsWhenAudioIsPresent() {
        VideoToolsDialogs.downloadProgress(42, null).render(text, bar)
        assertEquals("下载中：视频 42%", text.text)
        assertEquals(42, bar.progress)

        VideoToolsDialogs.downloadProgress(65, 90).render(text, bar)
        assertEquals("下载中：视频 65% / 音频 90%", text.text)
        assertEquals(65, bar.progress)
        VideoToolsDialogs.downloadProgress(100, 92).render(text, bar)
        assertEquals(92, bar.progress)
        VideoToolsDialogs.downloadProgress(100, 100).render(text, bar)
        assertEquals(100, bar.progress)
    }

    @Test
    fun unknownStreamLengthOrMuxingShowsIndeterminateProgress() {
        VideoToolsDialogs.downloadProgress(-1, null).render(text, bar)
        assertTrue(bar.isIndeterminate)
        VideoToolsDialogs.downloadProgress(35, -1).render(text, bar)
        assertEquals("下载中：视频 35% / 音频 下载中", text.text)
        assertTrue(bar.isIndeterminate)
        VideoToolsDialogs.downloadProgress(36, 40).render(text, bar)
        assertFalse(bar.isIndeterminate)
        assertEquals(36, bar.progress)
        VideoToolsDialogs.DownloadStatus("正在混流合成 MP4…").render(text, bar)
        assertTrue(bar.isIndeterminate)
    }
}
