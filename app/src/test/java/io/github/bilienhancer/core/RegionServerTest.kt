package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val SEASON = 5L

class RegionServerTest {
    @Test
    fun aServerAddressIsStoredAsSchemeHostAndPort() {
        val accepted = mapOf(
            "example.com" to "https://example.com",
            "example.com:8443" to "https://example.com:8443",
            "https://example.com/" to "https://example.com",
            "  HTTPS://Example.COM  " to "https://example.com",
            "192.168.1.2" to "https://192.168.1.2",
            "http://localhost:8080" to "http://localhost:8080",
            "http://127.0.0.1" to "http://127.0.0.1",
            "http://10.0.2.2:5000/" to "http://10.0.2.2:5000",
            "http://172.16.0.1" to "http://172.16.0.1",
            "http://172.31.255.255" to "http://172.31.255.255",
            "http://192.168.0.10" to "http://192.168.0.10",
        )
        for ((typed, stored) in accepted) assertEquals(typed, stored, serverAddress(typed))
    }

    @Test
    fun anAddressThatCouldLeakTheCredentialOrIsNotABareServerIsRefused() {
        val refused = listOf(
            "http://example.com", "http://8.8.8.8", "http://172.32.0.1", "http://192.169.1.1", "http://10.example.com", "http://010.0.0.1",
            "https://user@example.com", "https://user:password@example.com", "example.com/path", "https://example.com/?a=1",
            "example.com?a=1", "example.com#x", "exam ple.com", "ftp://example.com", "example", "example.com:0",
            "example.com:65536", "example.com:", "1.2.3", "256.1.1.1", "https://", "",
        )
        for (typed in refused) assertNull(typed, serverAddress(typed))
    }

    @Test
    fun aTextSettingIsStoredNormalizedAndReadsAsUnsetWhenItNoLongerNormalizes() {
        val setting = Region.HK.server
        val features = listOf(regionUnlock)
        assertEquals(Write.Text(setting.key, "https://example.com"), Write.parse(features, setting.key, " example.com/ "))
        assertEquals(Write.Text(setting.key, ""), Write.parse(features, setting.key, "  "))
        assertNull(Write.parse(features, setting.key, "http://example.com"))
        assertNull(Write.parse(features, setting.key, 1))

        val config = Config(features)
        try {
            config.reload(flags(strings = mapOf(setting.key to "example.com")))
            assertEquals("https://example.com", setting.value)
            assertEquals("https://example.com", textSummary(setting, "example.com"))

            config.reload(flags(strings = mapOf(setting.key to "http://example.com")))
            assertEquals("", setting.value)
            assertEquals("未设置", textSummary(setting, "http://example.com"))
        } finally {
            config.reload(flags())
        }
    }

    @Test
    fun theSettingsPageListsServersAndTheirTestThenHowTheyAreUsedThenCdnsAndTheirTest() {
        val rows = section(Features.all, Category.REGION)!!.rows
        val test = rows.filterIsInstance<Row.ServerCheck>().single()
        val cdnTest = rows.filterIsInstance<Row.CdnTest>().single()
        assertEquals(
            listOf(Row.Toggle(regionUnlock)) + Region.entries.map { Row.Text(regionUnlock, it.server) } + test +
                Row.Choice(regionUnlock, regionDefault) + Row.Bool(regionUnlock, regionCredential) +
                Region.entries.map { Row.Text(regionUnlock, it.cdn) } + Row.Bool(regionUnlock, regionCdnAuto) + cdnTest,
            rows,
        )
        assertEquals(listOf("不指定", "香港/澳门", "台湾", "东南亚", "中国大陆"), regionDefault.values.map(regionDefault.label))
        assertEquals(false, regionCredential.default)
    }

    @Test
    fun aCdnIsOneOfTheListedNodesOrAnotherHost() {
        val cdn = Region.HK.cdn
        for (node in cdn.presets) assertEquals("the row can store it", node.key, cdn.accept(node.key))
        val labels = presetLabels(cdn)
        assertEquals(labels.size, labels.toSet().size)
        assertEquals("不指定", labels.first())
        assertEquals("自定义…", labels.last())

        assertEquals("不指定", textSummary(cdn, null))
        assertEquals("腾讯云（cos）", textSummary(cdn, "upos-sz-mirrorcos.bilivideo.com"))
        assertEquals("a.example.com", textSummary(cdn, "a.example.com"))
        assertEquals("腾讯云（cos）", labels[presetIndex(cdn, "upos-sz-mirrorcos.bilivideo.com")])
        assertEquals("自定义…", labels[presetIndex(cdn, "a.example.com")])
        assertEquals("不指定", labels[presetIndex(cdn, "")])
    }

    @Test
    fun aCdnHostIsABareHostName() {
        assertEquals("upos-sz-mirrorali.bilivideo.com", cdnHost(" https://UPOS-sz-mirrorali.bilivideo.com/ "))
        for (typed in listOf("http://192.168.0.2", "https://a.com/upgcxcode", "mirror", "")) assertNull(typed, cdnHost(typed))
    }

    @Test
    fun theRegionThatPlayedAnEpisodeIsAskedFirstNextTimeThenThatOfItsSeasonThenTheDefaultOne() {
        val config = Config(listOf(regionUnlock))
        fun first(episodeId: Long, seasonId: Long, regions: Set<Region> = Region.entries.toSet()) = RegionUnlock.firstFor(episodeId, seasonId, regions)
        try {
            assertNull(first(1, SEASON))
            config.reload(flags(ints = mapOf(regionDefault.key to 2)))
            assertEquals(Region.TW, first(1, SEASON))

            RegionUnlock.remember(cid = 10, Unlocked(Region.HK, episodeId = 1, SEASON))
            assertEquals(Region.HK, first(1, SEASON))
            assertEquals("another episode of the season", Region.HK, first(2, SEASON))
            assertEquals("another season", Region.TW, first(2, 6))
            assertEquals(Unlocked(Region.HK, 1, SEASON), RegionUnlock.unlocked(10))
            assertNull(RegionUnlock.unlocked(11))
            RegionUnlock.remember(cid = 12, Unlocked(Region.CN, episodeId = 2, SEASON))
            assertEquals("the episode's own region", Region.HK, first(1, SEASON))
            assertEquals("the season's latest", Region.CN, first(3, SEASON))
            RegionUnlock.remember(cid = 13, Unlocked(Region.CN, episodeId = 1, SEASON))
            assertEquals("the episode's latest", Region.CN, first(1, SEASON))
            assertEquals("the latest that can be asked", Region.HK, first(1, SEASON, setOf(Region.HK, Region.TW)))
            assertEquals("the default when none of them can", Region.TW, first(1, SEASON, setOf(Region.TW, Region.TH)))
            assertNull("nor the default", first(1, SEASON, setOf(Region.TH)))

            RegionUnlock.remember(cid = 14, Unlocked(Region.HK, episodeId = 4, seasonId = 0))
            assertEquals("an unknown season is not one they share", Region.TW, first(5, 0))

            for (cid in 100L..299L) RegionUnlock.remember(cid, Unlocked(Region.TW, cid, seasonId = 6))
            assertNull("only the newest are kept", RegionUnlock.unlocked(10))
        } finally {
            RegionUnlock.forget()
            config.reload(flags())
        }
    }

    @Test
    fun aReplyIsRefusedForItsCodeThenItsStatusThenItsShape() {
        fun reason(status: Int, text: String) = (RegionReply.of(status, text) as RegionReply.Refused).reason
        assertEquals("地区限制！", reason(200, """{"code":-10403,"message":"地区限制！"}"""))
        assertEquals("地区限制！", reason(403, """{"code":-10403,"message":"地区限制！"}"""))
        assertEquals("错误码 -412", reason(200, """{"code":-412}"""))
        assertEquals("HTTP 502", reason(502, "<html>"))
        assertEquals("HTTP 404", reason(404, "{}"))
        assertEquals("响应无效", reason(200, "<html>"))

        fun body(text: String) = (RegionReply.of(200, text) as RegionReply.Ok).body
        assertEquals(1, body("""{"code":0,"result":{"quality":1}}""").getInt("quality"))
        assertEquals(2, body("""{"code":0,"result":"suee","quality":2}""").getInt("quality"))
    }
}
