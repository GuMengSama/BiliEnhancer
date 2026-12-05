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
    fun noScanHasRunSoNoneWasInterrupted() {
        assertFalse(marker().interrupted("k"))
    }

    @Test
    fun aScanThatBeganAndNeverEndedIsInterruptedForItsKeyOnly() {
        marker().begin("k")
        assertTrue(marker().interrupted("k"))
        assertFalse(marker().interrupted("other"))
    }

    @Test
    fun aScanThatEndedLeavesNothingBehind() {
        marker().apply {
            begin("k")
            end()
        }
        assertFalse(marker().interrupted("k"))
    }

    @Test
    fun endingWithoutBeginningIsFine() {
        marker().end()
        assertFalse(marker().interrupted("k"))
    }
}
