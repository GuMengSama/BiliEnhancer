package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoryPrivacyTest {
    private val rule = storyPrivacy.rules.single() as Rule.Method

    @Test
    fun onlyTheExposureGetterIsHookedAndItIsRequired() {
        assertEquals("com.bilibili.adcommon.utils.AdStoryExposedManager\$Companion.getExposedIds()", rule.target.id)
        assertEquals(false, rule.optional)
    }

    @Test
    fun theHistoryReadsAsEmptySoBothAdExtrasOmitTheField() {
        val config = Config(Features.all)
        val counts = BlockCounts()
        config.reload(flags(Features.STORY_PRIVACY to false))
        val router = Router(Features.all, config, RecordingLogger(), counts = counts)
        val call = Call(emptyList(), String::class.java)
        assertEquals(Outcome.Proceed, router.decide(rule.target, call))
        config.reload(flags(Features.STORY_PRIVACY to true))
        fun read(value: String?) = (router.decide(rule.target, call) as Outcome.Transform).result(value)
        assertNull(read(null))
        assertEquals(0L, counts[Features.STORY_PRIVACY])
        assertNull(read("1_170001_1765900000000,0_170002_1765900001000"))
        assertEquals(1L, counts[Features.STORY_PRIVACY])
    }
}
