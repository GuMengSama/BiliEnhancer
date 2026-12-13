package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

private const val DM_ALLOW = 8
private const val DM_KV = 23

private const val YST_META =
    """{"id":10011,"start":0,"end":5,"raw_data":null,"picture":{"mime":"image","resource":"https://i0.hdslb.com/bfs/activity-plat/static/9bdd988aed64a23976d6d5494533a450/vBISHozSu0.png"}}"""
private const val EFFECT_META =
    """{"id":20028,"start":0,"end":60,"raw_data":null,"mime":"zip","resource":"i0.hdslb.com/bfs/dm/2db325eb0745b454a188b259d4210583959d427f.zip"}"""

class YstPasterTest {
    private val edit = (ystPaster.rules.single() as Rule.Moss).edit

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
}
