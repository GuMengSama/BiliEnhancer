package io.github.bilienhancer.app

import io.github.bilienhancer.core.Features
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsIconsTest {
    @Test
    fun everyFeatureHasAnIconOfItsOwnChoice() {
        val fallback = featureIcon("no such feature")
        assertEquals(listOf(Features.VIDEO_QUALITY), Features.all.map { it.key }.filter { featureIcon(it) === fallback })
    }
}
