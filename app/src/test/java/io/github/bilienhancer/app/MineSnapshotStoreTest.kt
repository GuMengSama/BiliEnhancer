package io.github.bilienhancer.app

import io.github.bilienhancer.core.MineSnapshot
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MineSnapshotStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun readFrom_missingOrCorrupt_returnsNull() {
        val file = File(folder.root, "mine_snapshot.json")
        assertNull(MineSnapshotStore.readFrom(file))
        file.writeText("{not json")
        assertNull(MineSnapshotStore.readFrom(file))
    }

    @Test
    fun aNewSnapshotReplacesTheOldOneWithoutLeavingATemporaryFile() {
        val file = File(folder.root, "mine_snapshot.json")
        val first = MineSnapshot.defaultTemplate()
        val second = first.copy(capturedAt = 42L, hasLiveTip = true)
        MineSnapshotStore.writeTo(file, first)
        assertEquals(first, MineSnapshotStore.readFrom(file))
        MineSnapshotStore.writeTo(file, second)
        assertEquals(second, MineSnapshotStore.readFrom(file))
        assertFalse(File(folder.root, "mine_snapshot.json.tmp").exists())
    }
}
