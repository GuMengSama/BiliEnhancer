package io.github.bilienhancer.app

import io.github.bilienhancer.core.MineIcons
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
