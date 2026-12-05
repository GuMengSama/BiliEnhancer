package io.github.bilienhancer.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GameCenterTest {
    private val serialName = "tv.danmaku.bili.khomeapi.frame.HomeTabData"
    private val legacyMethod = MethodRef("tv.danmaku.bili.ui.main2.resource.MainResourceManager", "d", listOf("int", "java.util.List"))

    class FakeTab(private val uri: String?) {
        fun getUri(): String? = uri
    }

    private fun router(enabled: Boolean = true): Router {
        val config = Config(Features.all).apply {
            reload(flags(Features.HIDE_GAME_CENTER to enabled), "test")
        }
        return Router(Features.all, config, RecordingLogger())
    }

    private fun sampleEnvelope(vararg uris: String): String {
        val top = uris.mapIndexed { idx, uri ->
            """{"id":${100 + idx},"name":"item$idx","uri":"$uri","tab_id":"tab$idx","pos":${idx + 1}}"""
        }.joinToString(",")
        return """{"code":0,"message":"OK","data":{"top":[$top],"tab":[{"id":24,"name":"推荐","uri":"bilibili://pegasus/promo"}]}}"""
    }

    @Test
    fun kxRuleRemovesGameCenterFromEnvelopeTopAndKeepsOthers() {
        val r = router(enabled = true)
        val input = sampleEnvelope(
            "bilibili://game_center/home",
            "bilibili://user_center/download",
            "bilibili://link/im_home",
        )
        val out = r.applyKx(serialName, input, "data")
        val top = JSONObject(out).getJSONObject("data").getJSONArray("top")
        assertEquals(2, top.length())
        assertEquals("bilibili://user_center/download", top.getJSONObject(0).getString("uri"))
        assertEquals("bilibili://link/im_home", top.getJSONObject(1).getString("uri"))
    }

    @Test
    fun kxRuleMatchesQueryParamsAndActionUri() {
        val r = router(enabled = true)
        val input = sampleEnvelope(
            "bilibili://game_center/home?source=home_top",
            "action://game_center/home/menu",
            "bilibili://link/im_home",
        )
        val out = r.applyKx(serialName, input, "data")
        val top = JSONObject(out).getJSONObject("data").getJSONArray("top")
        assertEquals(1, top.length())
        assertEquals("bilibili://link/im_home", top.getJSONObject(0).getString("uri"))
    }

    @Test
    fun kxRuleLeavesResponseUntouchedWhenDisabledOrNoGameCenter() {
        val disabled = router(enabled = false)
        val withGame = sampleEnvelope("bilibili://game_center/home", "bilibili://link/im_home")
        assertSame(withGame, disabled.applyKx(serialName, withGame, "data"))

        val enabled = router(enabled = true)
        val withoutGame = sampleEnvelope("bilibili://user_center/download", "bilibili://link/im_home")
        val out = enabled.applyKx(serialName, withoutGame, "data")
        val top = JSONObject(out).getJSONObject("data").getJSONArray("top")
        assertEquals(2, top.length())
    }

    @Test
    fun legacyRuleRewritesMutableListWithoutGameCenter() {
        val r = router(enabled = true)
        val game = FakeTab("bilibili://game_center/home")
        val download = FakeTab("bilibili://user_center/download")
        val msg = FakeTab("bilibili://link/im_home")
        val call = Call(
            args = listOf(0, listOf(game, download, msg)),
            returnType = List::class.java,
            params = listOf(Int::class.javaPrimitiveType!!, List::class.java),
        )
        val outcome = r.decide(legacyMethod, call)
        assertTrue(outcome is Outcome.Rewrite)
        val rewritten = (outcome as Outcome.Rewrite).args
        assertEquals(0, rewritten[0])
        val kept = rewritten[1] as MutableList<*>
        assertEquals(listOf(download, msg), kept)
        // MainResourceManager.d sorts the list in place, so the rewritten list must be mutable.
        kept.clear()
        assertTrue(kept.isEmpty())
    }

    @Test
    fun legacyRuleProceedsWhenNoGameCenterOrNullList() {
        val r = router(enabled = true)
        val msg = FakeTab("bilibili://link/im_home")
        val noGameCall = Call(
            args = listOf(0, listOf(msg)),
            returnType = List::class.java,
            params = listOf(Int::class.javaPrimitiveType!!, List::class.java),
        )
        assertEquals(Outcome.Proceed, r.decide(legacyMethod, noGameCall))

        val nullCall = Call(
            args = listOf(0, null),
            returnType = List::class.java,
            params = listOf(Int::class.javaPrimitiveType!!, List::class.java),
        )
        assertEquals(Outcome.Proceed, r.decide(legacyMethod, nullCall))

        val disabled = router(enabled = false)
        assertFalse(disabled.live(Features.HIDE_GAME_CENTER))
    }
}
