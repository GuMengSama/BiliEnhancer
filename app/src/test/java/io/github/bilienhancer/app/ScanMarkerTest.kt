package io.github.bilienhancer.app

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScanMarkerTest {
    @get:Rule val dir = TemporaryFolder()

    private fun marker() = ScanMarker(File(dir.root, "scan.marker"))

    @Test
    fun onlyAnUnfinishedScanWithTheSameKeyCountsAsInterrupted() {
        assertFalse(marker().interrupted("k"))
        marker().begin("k")
        assertTrue(marker().interrupted("k"))
        assertFalse(marker().interrupted("other"))
        marker().end()
        assertFalse(marker().interrupted("k"))
    }
}
