package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    private fun newer(version: String, installed: String) = Release(version, "", "", null).isNewerThan(installed)

    @Test
    fun versionsCompareByNumber() {
        assertTrue(newer("1.0.1", "1.0.0"))
        assertTrue(newer("1.10.0", "1.9.0"))
        assertTrue(newer("2.0", "1.9.9"))
        assertFalse(newer("1.0.0", "1.0.0"))
        assertFalse(newer("1.0", "1.0.0"))
        assertFalse("a build ahead of the release", newer("1.0.0", "1.1.0"))
    }

    @Test
    fun aPreReleaseIsOlderThanItsRelease() {
        assertTrue(newer("1.1.0", "1.1.0-beta"))
        assertFalse(newer("1.1.0-beta", "1.1.0"))
        assertTrue(newer("1.1.0-beta", "1.0.0"))
        val inOrder = listOf("1.1.0-1", "1.1.0-alpha", "1.1.0-beta", "1.1.0-beta.2", "1.1.0-beta.10", "1.1.0-rc.1", "1.1.0")
        for ((i, older) in inOrder.withIndex()) for ((j, later) in inOrder.withIndex()) assertEquals("$later over $older", j > i, newer(later, older))
    }

    @Test
    fun theApkIsPickedOverTheMapping() {
        val release = Release.parse(
            """{"tag_name":"v1.2.0","html_url":"https://example.com/page","body":"## 修复\r\n\r\n- **崩溃**：见 [WIKI](https://example.com/w)\r\n  * `a_b`",
            "assets":[{"name":"M-mapping.zip","size":1,"browser_download_url":"https://example.com/m.zip"},{"name":"M.apk","size":42,"digest":"sha256:ab12","browser_download_url":"https://example.com/m.apk"}]}""",
        )
        assertEquals(Release("1.2.0", "修复\n\n• 崩溃：见 WIKI\n  • a_b", "https://example.com/page", Apk("https://example.com/m.apk", 42, "ab12")), release)
    }

    @Test
    fun anApkMayComeWithoutADigest() {
        for (digest in listOf("", """"digest":null,""")) {
            val release = Release.parse(
                """{"tag_name":"v1.2.0","html_url":"p","body":"","assets":[{"name":"M.apk","size":42,$digest"browser_download_url":"u"}]}""",
            )
            assertEquals(Apk("u", 42, null), release.apk)
        }
    }

    @Test
    fun aReleaseWithoutAnApkOrNotesLeadsToItsPage() {
        val release = Release.parse("""{"tag_name":"v1.2.0","html_url":"https://example.com/page","body":null,"assets":[]}""")
        assertEquals(Release("1.2.0", "", "https://example.com/page", null), release)
    }
}
