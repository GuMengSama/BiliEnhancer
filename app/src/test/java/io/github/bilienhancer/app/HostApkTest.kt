package io.github.bilienhancer.app

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HostApkTest {
    @get:Rule val dir = TemporaryFolder()

    private fun zip(name: String, vararg entries: Pair<String, String>): File =
        dir.newFile(name).also { file ->
            ZipOutputStream(file.outputStream()).use { out ->
                for ((entry, text) in entries) {
                    out.putNextEntry(ZipEntry(entry))
                    out.write(text.toByteArray())
                    out.closeEntry()
                }
            }
        }

    private val cache by lazy { dir.newFolder("cache") }

    @Test
    fun aReportedApkThisProcessCanReadIsScannedWhereItIs() {
        val reported = zip("base.apk", "classes.dex" to "dex")
        HostApk.open(reported.path, "/no/such/installed.apk", cache)!!.use {
            assertEquals(reported.path, it.path)
        }
        assertTrue(reported.exists())
    }

    @Test
    fun anApkItCannotReadIsTheOriginalInsideTheInstalledPatchedOneCopiedToTheCache() {
        val installed = zip("patched.apk", "classes.dex" to "loader", HostApk.NPATCH_ORIGIN to "the original")
        val apk = HostApk.open("/data/user/0/tv.danmaku.bili/cache/code_cache/1.apk", installed.path, cache)!!
        assertEquals(File(cache, "host-origin.apk").path, apk.path)
        assertEquals("the original", File(apk.path).readText())
        apk.close()
        assertFalse(File(apk.path).exists())
        assertTrue(installed.exists())
    }

    @Test
    fun withoutAnOriginalInsideOrWithoutAnInstalledApkThereIsNothingToRead() {
        val plain = zip("plain.apk", "classes.dex" to "dex")
        assertNull(HostApk.open("/unreadable.apk", plain.path, cache))
        assertNull(HostApk.open("/unreadable.apk", null, cache))
        assertEquals(emptyList<String>(), cache.list()!!.toList())
    }
}
