package io.github.bilienhancer.hook

import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class VideoDownloadExporterTest {
    private fun tempDir(): File = Files.createTempDirectory("bilienhancer-export-test").toFile()

    @Test
    fun legacyExportWritesToTempInSameFolderAndRenamesOnCompletion() {
        val dir = tempDir()
        try {
            var tempSeenDuringWrite: File? = null
            val dest = VideoDownloadExporter.writeToDirAtomically(dir, "video.mp4") { temp ->
                tempSeenDuringWrite = temp
                assertEquals(dir, temp.parentFile)
                assertTrue("temp file should be hidden .tmp", temp.name.startsWith(".bilienhancer_") && temp.name.endsWith(".tmp"))
                assertFalse("final mp4 must not exist before write finishes", File(dir, "video.mp4").exists())
                temp.writeText("complete-mp4-bytes")
            }
            assertEquals(File(dir, "video.mp4"), dest)
            assertEquals("complete-mp4-bytes", dest.readText())
            assertFalse("temp file must be renamed away", tempSeenDuringWrite!!.exists())
            assertEquals(listOf("video.mp4"), dir.listFiles()!!.map { it.name })

            // A second export with the same name gets a unique name without overwriting the first.
            val second = VideoDownloadExporter.writeToDirAtomically(dir, "video.mp4") { it.writeText("second") }
            assertEquals("video_1.mp4", second.name)
            assertEquals("complete-mp4-bytes", dest.readText())
            assertEquals("second", second.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun failedLegacyExportLeavesNoFinalMp4OrTempFile() {
        val dir = tempDir()
        try {
            try {
                VideoDownloadExporter.writeToDirAtomically(dir, "broken.mp4") { temp ->
                    temp.writeText("partial")
                    throw IOException("simulated failure")
                }
                fail("expected IOException")
            } catch (_: IOException) {
            }
            assertFalse(File(dir, "broken.mp4").exists())
            assertTrue("dir should have no leftover temp files", dir.listFiles().orEmpty().isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun interruptedDownloadMarkerReportsAndCleansLeftoverFiles() {
        val cache = tempDir()
        val legacyDir = tempDir()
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

            // Stale hidden legacy temp files are cleaned while completed mp4 files stay intact.
            File(legacyDir, ".bilienhancer_12345.tmp").writeText("half")
            File(legacyDir, "done.mp4").writeText("good")
            VideoDownloadExporter.cleanStaleTempFiles(legacyDir)
            assertEquals(listOf("done.mp4"), legacyDir.listFiles()!!.map { it.name })
        } finally {
            cache.deleteRecursively()
            legacyDir.deleteRecursively()
        }
    }
}
