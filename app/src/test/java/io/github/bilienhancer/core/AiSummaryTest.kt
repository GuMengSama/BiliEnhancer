package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiSummaryTest {
    private fun reply(model: String) = """{"code":0,"data":{"code":0,"model_result":$model}}"""
    private fun failure(reply: String) = AiSummary.parse(reply).exceptionOrNull()!!.message!!

    @Test
    fun theOutlineListsEachChapterAndThenItsPoints() {
        val summary = AiSummary.parse(
            reply(
                """{"summary":" 讲架构。 ","outline":[
                    {"title":"背景","timestamp":12,"part_outline":[{"timestamp":15,"content":"现状"},{"timestamp":75,"content":" "}]},
                    {"title":"","timestamp":3600,"part_outline":[{"timestamp":3665,"content":"方案"}]},
                    {"title":"结尾","timestamp":4000}]}""",
            ),
        ).getOrThrow()

        assertEquals("讲架构。", summary.gist)
        assertEquals(
            listOf(
                AiSummary.Point(12, "背景", heading = true),
                AiSummary.Point(15, "现状", heading = false),
                AiSummary.Point(3665, "方案", heading = false),
                AiSummary.Point(4000, "结尾", heading = true),
            ),
            summary.outline,
        )
        assertEquals("讲架构。\n\n00:12 背景\n  00:15 现状\n  1:01:05 方案\n1:06:40 结尾", summary.plainText())
    }

    @Test
    fun aSummaryMayHaveOnlyOneHalf() {
        assertEquals("只有摘要", AiSummary.parse(reply("""{"summary":"只有摘要","outline":null}""")).getOrThrow().plainText())
        assertEquals("00:01 只有大纲", AiSummary.parse(reply("""{"summary":null,"outline":[{"title":"只有大纲","timestamp":1}]}""")).getOrThrow().plainText())
    }

    @Test
    fun aFailureSaysWhatIsWrong() {
        assertEquals("B 站返回 -403，访问权限不足", failure("""{"code":-403,"message":"访问权限不足"}"""))
        assertTrue("还没有" in failure("""{"code":0,"data":{"code":1,"model_result":{"summary":"","outline":[]}}}"""))
        assertTrue("不提供" in failure("""{"code":0,"data":{"code":-1}}"""))
        assertTrue("不提供" in failure("""{"code":0,"data":{"code":-1,"model_result":{"summary":"旧的"}}}"""))
        assertTrue("-403" in failure("""{"code":-403,"data":{"model_result":{"summary":"旧的"}}}"""))
        assertFalse("{" in failure("<html>"))
    }
}
