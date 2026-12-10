package io.github.bilienhancer.app

import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.FeatureReport
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class HitsByCategoryTest {
    @Test
    fun traceIsLeftOutAndTheRestAddUpByCategory() {
        val features = listOf(
            FeatureReport(Features.TRACE, HookStatus.Active(112)),
            FeatureReport(Features.SPLASH_AD, HookStatus.Active(77)),
            FeatureReport(Features.VIEW_AD, HookStatus.Active(1)),
            FeatureReport(Features.RELATE_AD, HookStatus.Active(2)),
            FeatureReport(Features.FEED_AD, HookStatus.Off),
        )
        val hits = hitsByCategory(Diagnostics("p", null, null, "remote", null, emptyList(), features))
        assertEquals(listOf(Category.STARTUP to 77, Category.PLAYER to 3), hits)
    }
}
