package io.github.bilienhancer.hook

import io.github.bilienhancer.core.RecordingLogger
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestartNewsTest {
    private val file = File(Files.createTempDirectory("news").toFile(), "bilienhancer/started-with")

    private fun startWith(stamps: Map<String, String>?) = RestartNews(file, { stamps }, RecordingLogger())

    @Test
    fun aStartIsNewsUntilReportedAndAgainWhenItsSettingsChanged() {
        val first = startWith(mapOf("splash_ad" to "off"))
        assertTrue(first.pending())
        first.told()
        assertFalse(first.pending())
        assertFalse("the same settings again", startWith(mapOf("splash_ad" to "off")).pending())
        assertTrue(startWith(mapOf("splash_ad" to "on")).pending())
        assertFalse("nothing was read", startWith(null).pending())
    }
}
