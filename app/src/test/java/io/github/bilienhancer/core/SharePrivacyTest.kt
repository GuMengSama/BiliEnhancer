package io.github.bilienhancer.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharePrivacyTest {
    /** Stands in for `android.os.Bundle`: the rules reach it only through `getString` and `putString`. */
    class FakeBundle(vararg entries: Pair<String, String>) {
        val map = linkedMapOf(*entries)

        fun getString(key: String): String? = map[key]

        fun putString(key: String, value: String?) {
            map[key] = value ?: ""
        }
    }

    private fun method(target: MethodRef) = sharePrivacy.rules.filterIsInstance<Rule.Method>().single { it.target == target }

    private fun Rule.Method.run(vararg args: Any?): Pair<Outcome, Long> = Blocked.tally { decide(Call(args.toList(), Void.TYPE)) }

    @Test
    fun trackingKeysGoAndFunctionalKeysStayInOrderWithTheirEncoding() {
        val url = "https://www.bilibili.com/video/BV1xx411c7mD?p=3&share_source=copy_link&t=95&share_medium=android" +
            "&bbid=XY0A1B2C&ts=1734000000000&share_session_id=7f3e&spm_id_from=333.1&q=%E4%BD%A0%20x#reply12345"

        assertEquals(
            "https://www.bilibili.com/video/BV1xx411c7mD?p=3&t=95&spm_id_from=333.1&q=%E4%BD%A0%20x#reply12345",
            cleanShareUrl(url),
        )
    }

    @Test
    fun commentAndProgressLinksKeepTheirTarget() {
        val url = "https://m.bilibili.com/video/BV1?comment_root_id=88&comment_secondary_id=99&start_progress=12000&unique_k=Ab12&share_plat=android"

        assertEquals("https://m.bilibili.com/video/BV1?comment_root_id=88&comment_secondary_id=99&start_progress=12000", cleanShareUrl(url))
    }

    @Test
    fun aLinkLeftWithNoQueryLosesTheQuestionMarkButKeepsItsFragment() {
        assertEquals("https://b23.tv/BV1xx411c7mD", cleanShareUrl("https://b23.tv/BV1xx411c7mD?share_medium=android&share_source=COPY"))
        assertEquals("https://www.bilibili.com/read/cv1#reply2", cleanShareUrl("https://www.bilibili.com/read/cv1?share_session_id=a#reply2"))
    }

    @Test
    fun aBareShareTimeStaysWithoutAShareKeyBesideIt() {
        val url = "https://live.bilibili.com/123?ts=1734000000&broadcast_type=0"

        assertEquals(url, cleanShareUrl(url))
    }

    @Test
    fun signedLinksOtherHostsAndShortCodesAreLeftAsTheyAre() {
        val signed = "https://www.bilibili.com/blackboard/x.html?share_source=copy&ts=1&sign=abcdef"
        val other = "https://example.com/v?share_source=copy_link&share_medium=android"
        val lookalike = "https://notbilibili.com/v?share_source=copy_link"
        val short = "https://b23.tv/aBcD123"

        listOf(signed, other, lookalike, short).forEach { assertEquals(it, cleanShareUrl(it)) }
    }

    @Test
    fun linksInsideShareTextAreCleanedAndTheSentenceAroundThemKept() {
        val text = "【好看的视频】 https://www.bilibili.com/video/BV1?p=2&share_source=weibo. 来自 https://b23.tv/x?share_medium=android）"

        assertEquals("【好看的视频】 https://www.bilibili.com/video/BV1?p=2. 来自 https://b23.tv/x）", cleanShareText(text))
    }

    @Test
    fun thirdPartyBundlesAreCleanedAndTheTrackerSkipped() {
        val bundle = FakeBundle(
            "params_target_url" to "https://www.bilibili.com/video/BV1?p=2&share_session_id=s1",
            "params_content" to "看 https://www.bilibili.com/video/BV1?share_source=copy_link",
            "params_title" to "title",
        )

        val (outcome, count) = method(SharePrivacy.bundleTrack).run("WEIXIN", bundle)

        assertEquals(Outcome.Return(null) to 1L, outcome to count)
        assertEquals("https://www.bilibili.com/video/BV1?p=2", bundle.map["params_target_url"])
        assertEquals("看 https://www.bilibili.com/video/BV1", bundle.map["params_content"])
        assertEquals("title", bundle.map["params_title"])
    }

    @Test
    fun sharesInsideBilibiliKeepTheirTracker() {
        val bundle = FakeBundle("params_target_url" to "https://www.bilibili.com/video/BV1?share_session_id=s1")

        assertEquals(Outcome.Proceed to 0L, method(SharePrivacy.bundleTrack).run("biliDynamic", bundle))
        assertEquals("https://www.bilibili.com/video/BV1?share_session_id=s1", bundle.map["params_target_url"])
        assertFalse(cleanShareBundle(FakeBundle("params_target_url" to "https://www.bilibili.com/video/BV1?p=1")))
    }

    @Test
    fun theTrackedLinkOfAThirdPartyChannelComesBackClean() {
        val rule = method(SharePrivacy.linkTrack)
        val signed = "https://www.bilibili.com/h5?a=a%26b&sign=abc"
        assertEquals(Outcome.Return(signed), rule.run("COPY", signed).first)
        assertEquals(Outcome.Return(signed), method(SharePrivacy.appendUri).run(signed, "share_session_id=test").first)
        assertEquals(Outcome.Proceed, method(SharePrivacy.appendUri).run(signed, "p=2").first)
        assertEquals(
            Outcome.Return("https://www.bilibili.com/h5/popular?navhide=1"),
            rule.run("COPY", "https://www.bilibili.com/h5/popular?navhide=1&share_medium=android&share_source=copy_link&bbid=B&ts=1").first,
        )
        assertEquals(Outcome.Proceed, rule.run("biliIm", "https://www.bilibili.com/h5/popular").first)
    }

    @Test
    fun theKmpCopyPutsTheCleanTextOnTheClipboardAndCountsOnlyAChange() {
        val copy = method(SharePrivacy.kmpCopy)

        assertEquals(
            Outcome.Rewrite(listOf("https://www.bilibili.com/video/BV1?t=30")) to 1L,
            copy.run("https://www.bilibili.com/video/BV1?t=30&unique_k=K&share_tag=s_i"),
        )
        val continuation = Any()
        assertEquals(
            Outcome.Rewrite(listOf("https://www.bilibili.com/video/BV1", continuation)) to 1L,
            copy.run("https://www.bilibili.com/video/BV1?unique_k=K", continuation),
        )
        assertEquals(Outcome.Proceed to 0L, copy.run("plain text"))
        assertEquals(Outcome.Proceed to 0L, copy.run(null))
    }

    @Test
    fun theKmpClickReplyLosesTrackingInLinkAndContent() {
        val result = JSONObject()
            .put("link", "https://www.bilibili.com/video/BV1?share_source=COPY&share_session_id=s&p=1")
            .put("content", "标题 https://www.bilibili.com/video/BV1?vd_source=abc")
            .put("program_path", "pages/video/video?bvid=BV1&share_source=weixin")

        val (_, count) = Blocked.tally { cleanShareClickJson(result) }

        assertEquals("https://www.bilibili.com/video/BV1?p=1", result.getString("link"))
        assertEquals("标题 https://www.bilibili.com/video/BV1", result.getString("content"))
        assertEquals("pages/video/video?bvid=BV1&share_source=weixin", result.getString("program_path"))
        assertEquals(1L, count)
        assertTrue(sharePrivacy.rules.any { it is Rule.Kx && it.serialName == SharePrivacy.KMP_CLICK_RESULT })
    }
}
