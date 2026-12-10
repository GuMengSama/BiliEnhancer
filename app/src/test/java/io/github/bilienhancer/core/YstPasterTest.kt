package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val DM_SUBTITLE = 3
private const val DM_AI_FLAG = 5
private const val DM_PLAYER_CONFIG = 6
private const val DM_ALLOW = 8
private const val DM_EXPRESSIONS = 16
private const val DM_COMMAND = 22
private const val DM_KV = 23

private const val YST_META =
    """{"id":10011,"start":0,"end":5,"raw_data":null,"picture":{"mime":"image","resource":"https://i0.hdslb.com/bfs/activity-plat/static/9bdd988aed64a23976d6d5494533a450/vBISHozSu0.png"}}"""
private const val EFFECT_META =
    """{"id":20028,"start":0,"end":60,"raw_data":null,"mime":"zip","resource":"i0.hdslb.com/bfs/dm/2db325eb0745b454a188b259d4210583959d427f.zip"}"""

class YstPasterTest {
    private val rpc = "${Danmaku.SERVICE}/DmView"
    private val edit = (ystPaster.rules.single() as Rule.Moss).edit

    private fun fixture(name: String): ByteArray =
        requireNotNull(javaClass.getResourceAsStream("/moss/bilibili.community.service.dm.v1.DM_DmView/$name")) {
            "missing DmView fixture $name"
        }.use { it.readBytes() }

    @Test
    fun isOffByDefaultInPlayerCategoryAndRoutesDmView() {
        assertSame(ystPaster, Features.byKey(Features.YST_PASTER))
        assertEquals(Category.PLAYER, ystPaster.category)
        assertFalse(ystPaster.defaultOn)
        assertEquals(listOf(rpc), ystPaster.rules.map { it.route })
    }

    @Test
    fun removesYstPasterFromRealDmViewAndKeepsOtherFieldsByteForByte() {
        val before = fixture("yst.bin")
        val original = ProtoMessage.parse(before)
        assertEquals(listOf(YST_META), original.strings(Danmaku.DmViewReply.ACTIVITY_META))

        val after = edit(before)
        val parsed = ProtoMessage.parse(after)

        assertFalse(parsed.has(Danmaku.DmViewReply.ACTIVITY_META))
        assertEquals(original.varint(DM_ALLOW), parsed.varint(DM_ALLOW))
        assertEquals(original.string(DM_KV), parsed.string(DM_KV))
        for (field in listOf(DM_SUBTITLE, DM_AI_FLAG, DM_PLAYER_CONFIG, DM_EXPRESSIONS, DM_COMMAND)) {
            assertArrayEquals("field $field", original.message(field)!!.toByteArray(), parsed.message(field)!!.toByteArray())
        }
        assertSame(after, edit(after))
    }

    @Test
    fun keepsRealDanmakuSpecialEffectsAndPlainRepliesUntouched() {
        val effect = fixture("effect.bin")
        assertEquals(listOf(EFFECT_META), ProtoMessage.parse(effect).strings(Danmaku.DmViewReply.ACTIVITY_META))
        assertSame(effect, edit(effect))

        val plain = fixture("plain.bin")
        assertFalse(ProtoMessage.parse(plain).has(Danmaku.DmViewReply.ACTIVITY_META))
        assertSame(plain, edit(plain))

        val empty = ByteArray(0)
        assertSame(empty, edit(empty))
    }

    @Test
    fun dropsOnlyYstEntriesFromMixedActivityMetaAndToleratesMalformedStrings() {
        val malformed = "{not json"
        val stringId = """{"id":"10011","start":0,"end":5}"""
        val input = proto {
            varint(DM_ALLOW, 1)
            string(Danmaku.DmViewReply.ACTIVITY_META, YST_META)
            string(Danmaku.DmViewReply.ACTIVITY_META, EFFECT_META)
            string(Danmaku.DmViewReply.ACTIVITY_META, malformed)
            string(Danmaku.DmViewReply.ACTIVITY_META, stringId)
            string(Danmaku.DmViewReply.ACTIVITY_META, """{"id":10011,"start":1,"end":6}""")
            string(DM_KV, "{}")
        }

        val edited = edit(input)
        val parsed = ProtoMessage.parse(edited)

        assertEquals(listOf(EFFECT_META, malformed, stringId), parsed.strings(Danmaku.DmViewReply.ACTIVITY_META))
        assertEquals(1L, parsed.varint(DM_ALLOW))
        assertEquals("{}", parsed.string(DM_KV))
    }

    private fun router(enabled: Boolean): Router {
        val config = Config(listOf(ystPaster))
        config.reload(flags(Features.YST_PASTER to enabled))
        return Router(listOf(ystPaster), config, RecordingLogger())
    }

    private fun status(router: Router) = router.featureStatuses(installedPoints()).first { it.key == Features.YST_PASTER }.status

    @Test
    fun routerStripsYstPasterWhenEnabledAndLeavesReplyAloneWhenDisabled() {
        val before = fixture("yst.bin")

        val off = router(enabled = false)
        assertSame(before, off.applyMoss(rpc, before))
        assertEquals(HookStatus.Off, status(off))

        val on = router(enabled = true)
        assertTrue(on.mossWanted(rpc))
        val after = on.applyMoss(rpc, before)
        assertFalse(ProtoMessage.parse(after).has(Danmaku.DmViewReply.ACTIVITY_META))
        assertEquals(HookStatus.Active(1), status(on))
    }
}
