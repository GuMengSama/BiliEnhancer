package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WbiTest {
    /** The worked example of the public API docs (SocialSisterYi/bilibili-API-collect, `docs/misc/sign/wbi.md`). */
    private val nav = """{"code":-101,"data":{"wbi_img":{
        "img_url":"https://i0.hdslb.com/bfs/wbi/7cd084941338484aae1ad9425b84077c.png",
        "sub_url":"https://i0.hdslb.com/bfs/wbi/4932caff0ff746eab6f01bf08b70ac45.png"}}}"""

    private fun sign(vararg query: Pair<String, String>) = WbiKey.fromNav(nav)!!.sign(mapOf(*query), 1702204169)

    @Test
    fun signsTheDocumentedExample() {
        assertEquals(
            "bar=514&foo=114&wts=1702204169&zab=1919810&w_rid=8f6f2b5b3d485fe1886cec6a0be8c5d4",
            sign("foo" to "114", "bar" to "514", "zab" to "1919810"),
        )
    }

    @Test
    fun valuesAreEscapedLikeInABrowser() {
        val signed = sign("q" to "a~b c(1)+你")
        assertTrue(signed, signed.startsWith("q=a~b%20c1%2B%E4%BD%A0&wts=1702204169&w_rid="))
    }

    @Test
    fun aReplyWithoutAKeyGivesNone() {
        for (reply in listOf("not json", "{}", """{"data":{"wbi_img":{"img_url":"","sub_url":""}}}""", """{"data":{"wbi_img":{"img_url":"a/b.png"}}}""")) {
            assertNull(reply, WbiKey.fromNav(reply))
        }
    }

    @Test
    fun onlyTheTwoSignatureCodesAreARefusal() {
        for (code in listOf(-352, -403)) assertTrue(WbiKey.isRefusal("""{"code":$code}"""))
        for (reply in listOf("""{"code":0,"message":"-403"}""", """{"code":-404}""", "{}", "not json")) assertFalse(reply, WbiKey.isRefusal(reply))
    }
}
