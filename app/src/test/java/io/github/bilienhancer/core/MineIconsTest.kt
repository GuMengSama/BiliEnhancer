package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MineIconsTest {
    @Test
    fun anItemKeyPrefersTheRemoteUrlThenTheLocalIconThenNothing() {
        assertEquals("https://x/a.png", MineIcons.itemKey("https://x/a.png", 7, 1L))
        assertEquals("http://x/a.png", MineIcons.itemKey(" http://x/a.png ", 0, 1L))
        assertEquals("https://x/a.png", MineIcons.itemKey("//x/a.png", 0, 1L))
        assertEquals("local:9", MineIcons.itemKey("", 7, 9L))
        assertEquals("local:9", MineIcons.itemKey("file:///etc/passwd", 7, 9L))
        assertEquals("local:9", MineIcons.itemKey(null, 7, 9L))
        assertEquals("", MineIcons.itemKey(null, 7, 0L))
        assertEquals("", MineIcons.itemKey("ftp://x/a.png", 0, 9L))
        assertEquals("", MineIcons.itemKey(null, 0, 9L))
    }

    @Test
    fun keysNameTheirSource() {
        assertEquals("top:cast", MineIcons.topKey(MineBlock.CAST))
        assertEquals(MineBlock.CAST, MineIcons.topBlock("top:cast"))
        assertNull(MineIcons.topBlock("top:nope"))
        assertEquals(12L, MineIcons.localId("local:12"))
        assertNull(MineIcons.localId("local:x"))
        assertNull(MineIcons.localId("https://x"))
        assertTrue(MineIcons.isLocal("local:1"))
        assertFalse(MineIcons.isTop("local:1"))
    }

    @Test
    fun fileNamesAreStableDistinctAndPathSafe() {
        val a = MineIcons.fileName("https://x/a.png")
        assertEquals(a, MineIcons.fileName("https://x/a.png"))
        assertNotEquals(a, MineIcons.fileName("https://x/b.png"))
        assertTrue(a.matches(Regex("[0-9a-f]{64}")))
    }

    @Test
    fun aSnapshotNamesTheKeysOfItsItemIconsAndItsTopBarButtons() {
        val snapshot = MineSnapshot(
            topBar = listOf(MineBlock.CAST, MineBlock.SCAN),
            hasVipBanner = true,
            hasLiveTip = false,
            groups = listOf(
                MineSnapshotGroup(
                    "a", 1, 0, 0,
                    items = listOf(
                        MineSnapshotItem(1L, "x", "bilibili://x", icon = "https://x/a.png"),
                        MineSnapshotItem(2L, "y", "bilibili://y", icon = "local:2"),
                        MineSnapshotItem(3L, "z", "bilibili://z"),
                    ),
                ),
            ),
            capturedAt = 5L,
        )
        assertEquals(setOf("https://x/a.png", "local:2", "top:cast", "top:scan"), MineIcons.keysOf(snapshot))
    }
}
