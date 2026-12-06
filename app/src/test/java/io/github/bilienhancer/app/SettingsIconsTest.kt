package io.github.bilienhancer.app

import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.Features
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SettingsIconsTest {
    @Test
    fun everyCategoryHasADistinctIcon() {
        val names = Category.entries.map { it.icon().name }
        assertEquals(Category.entries.size, names.toSet().size)
    }

    @Test
    fun everyFeatureHasADedicatedIcon() {
        val fallback = featureIcon("unknown_key")
        val icons = Features.all.map { featureIcon(it.key) }
        for ((feature, icon) in Features.all.zip(icons)) {
            assertNotEquals("missing dedicated icon for ${feature.key}", fallback.name, icon.name)
        }
        assertEquals(Features.all.size, icons.map { it.name }.toSet().size)
    }
}
