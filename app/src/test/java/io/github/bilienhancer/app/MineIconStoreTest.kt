package io.github.bilienhancer.app

import io.github.bilienhancer.core.MineBlock
import io.github.bilienhancer.core.MineIcons
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.MineSnapshotGroup
import io.github.bilienhancer.core.MineSnapshotItem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MineIconStoreTest {
    private fun dir(): File = Files.createTempDirectory("mine-icons").toFile().resolve("mine_icons")

    @Test
    fun anIconComesBackByteForByte() {
        val dir = dir()
        val bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 1, 2, 3)
        MineIconStore.writeTo(dir, "https://i0.hdslb.com/a.png", bytes)
        assertArrayEquals(bytes, MineIconStore.readFrom(dir, "https://i0.hdslb.com/a.png"))
    }

    @Test
    fun aKeyThatWasNeverSentReadsAsNothing() {
        val dir = dir()
        assertNull(MineIconStore.readFrom(dir, "local:1"))
        MineIconStore.writeTo(dir, "local:2", byteArrayOf(1))
        assertNull(MineIconStore.readFrom(dir, "local:1"))
    }

    @Test
    fun keysDoNotShareAFileAndANewSendReplacesTheOld() {
        val dir = dir()
        MineIconStore.writeTo(dir, MineIcons.topKey(io.github.bilienhancer.core.MineBlock.CAST), byteArrayOf(1))
        MineIconStore.writeTo(dir, "local:7", byteArrayOf(2))
        MineIconStore.writeTo(dir, "local:7", byteArrayOf(3, 3))
        assertArrayEquals(byteArrayOf(1), MineIconStore.readFrom(dir, "top:cast"))
        assertArrayEquals(byteArrayOf(3, 3), MineIconStore.readFrom(dir, "local:7"))
        assertEquals(2, dir.listFiles()!!.size)
    }

    private fun snapshot(live: Boolean, top: List<MineBlock>, vararg icons: String) = MineSnapshot(
        topBar = top,
        hasVipBanner = true,
        hasLiveTip = false,
        groups = listOf(
            MineSnapshotGroup(
                "g", 1, 0, 0,
                items = icons.mapIndexed { i, icon -> MineSnapshotItem(i + 1L, "项$i", "bilibili://x/$i", icon = icon) },
            ),
        ),
        capturedAt = if (live) 9L else 0L,
    )

    private fun stored(dir: File, key: String) = MineIconStore.readFrom(dir, key) != null

    @Test
    fun aLiveSnapshotKeepsTheIconsItDrawsAndDeletesTheRest() {
        val dir = dir()
        val keep = listOf("https://x/a.png", "local:2", "top:cast")
        val drop = listOf("https://x/old.png", "local:9", "top:scan")
        (keep + drop).forEach { MineIconStore.writeTo(dir, it, byteArrayOf(1)) }
        MineIconStore.pruneTo(dir, snapshot(live = true, top = listOf(MineBlock.CAST), "https://x/a.png", "local:2", ""))
        assertTrue(keep.all { stored(dir, it) })
        assertTrue(drop.none { stored(dir, it) })
    }

    @Test
    fun theBuiltInLayoutNeverPrunesAndAMissingFolderIsFine() {
        val dir = dir()
        MineIconStore.writeTo(dir, "local:1", byteArrayOf(1))
        MineIconStore.pruneTo(dir, snapshot(live = false, top = emptyList()))
        assertTrue(stored(dir, "local:1"))
        MineIconStore.pruneTo(dir().resolve("nowhere"), snapshot(live = true, top = emptyList()))
    }

    @Test
    fun pruningLeavesAnUnfinishedWriteAndForeignFilesAlone() {
        val dir = dir()
        MineIconStore.writeTo(dir, "local:1", byteArrayOf(1))
        val tmp = File(dir, "${MineIcons.fileName("local:2")}.tmp").also { it.writeBytes(byteArrayOf(2)) }
        val foreign = File(dir, "notes.txt").also { it.writeText("x") }
        MineIconStore.pruneTo(dir, snapshot(live = true, top = emptyList()))
        assertFalse(stored(dir, "local:1"))
        assertTrue(tmp.isFile)
        assertTrue(foreign.isFile)
    }
}
