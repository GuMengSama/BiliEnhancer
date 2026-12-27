package io.github.bilienhancer.hook

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDownloadExporterTest {
    private fun tempDir(): File = Files.createTempDirectory("bilienhancer-export-test").toFile()

    @Test
    fun interruptedDownloadMarkerReportsAndCleansLeftoverFiles() {
        val cache = tempDir()
        try {
            assertNull(VideoDownloadExporter.consumeInterruptedDownload(cache))

            VideoDownloadExporter.markDownloadStarted(cache, "测试视频 · P2 · 1080P 高清")
            File(cache, "video.m4s").writeText("partial-video")
            File(cache, "audio.m4s").writeText("partial-audio")

            val notice = VideoDownloadExporter.consumeInterruptedDownload(cache)
            assertNotNull(notice)
            assertTrue(notice!!.contains("测试视频 · P2 · 1080P 高清"))
            assertTrue(notice.contains("中断"))
            assertTrue("all temp files and marker should be cleaned", cache.listFiles().orEmpty().isEmpty())
            assertNull("second open must not re-report", VideoDownloadExporter.consumeInterruptedDownload(cache))

            // Normal finish clears marker so next open sees nothing interrupted.
            VideoDownloadExporter.markDownloadStarted(cache, "正常视频")
            VideoDownloadExporter.clearDownloadTemp(cache)
            assertNull(VideoDownloadExporter.consumeInterruptedDownload(cache))
        } finally {
            cache.deleteRecursively()
        }
    }
}
