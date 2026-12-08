package io.github.bilienhancer.app

import io.github.bilienhancer.core.MineBlock
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.MineSnapshotCodec
import io.github.bilienhancer.core.MineSnapshotGroup
import io.github.bilienhancer.core.MineSnapshotItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MineSnapshotStoreTest {
    @Test
    fun writeToAndReadFrom_roundTripLiveSnapshot() {
        val dir = Files.createTempDirectory("mine-snapshot").toFile()
        val file = File(dir, "mine_snapshot.json")
        val live = MineSnapshot(
            topBar = listOf(MineBlock.CAST, MineBlock.SCAN),
            hasVipBanner = true,
            hasLiveTip = true,
            capturedAt = 1_700_000_000_000L,
            groups = listOf(
                MineSnapshotGroup(
                    title = "我的服务",
                    style = 1,
                    moduleType = 0,
                    gwType = 0,
                    items = listOf(MineSnapshotItem(1L, "历史记录", "bilibili://main/drawer/history")),
                ),
            ),
        )
        MineSnapshotStore.writeTo(file, live)
        val read = MineSnapshotStore.readFrom(file)
        assertEquals(live, read)
        assertEquals(live, MineSnapshotCodec.decode(MineSnapshotCodec.encode(live)))
    }

    @Test
    fun readFrom_missingOrCorrupt_returnsNull() {
        val dir = Files.createTempDirectory("mine-snapshot").toFile()
        assertNull(MineSnapshotStore.readFrom(File(dir, "missing.json")))
        val corrupt = File(dir, "bad.json")
        corrupt.writeText("{not json")
        assertNull(MineSnapshotStore.readFrom(corrupt))
    }

    @Test
    fun writeTo_overwritesAtomically() {
        val dir = Files.createTempDirectory("mine-snapshot").toFile()
        val file = File(dir, "mine_snapshot.json")
        val first = MineSnapshot.defaultTemplate()
        val second = first.copy(capturedAt = 42L, hasLiveTip = true)
        MineSnapshotStore.writeTo(file, first)
        assertEquals(first, MineSnapshotStore.readFrom(file))
        MineSnapshotStore.writeTo(file, second)
        assertEquals(second, MineSnapshotStore.readFrom(file))
        assertNull(File(dir, "mine_snapshot.json.tmp").takeIf { it.exists() })
    }
}