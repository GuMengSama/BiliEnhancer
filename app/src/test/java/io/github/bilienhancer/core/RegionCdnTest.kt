package io.github.bilienhancer.core

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val PLAY = "bilibili.app.playerunite.v1.Player/PlayViewUnite"
private const val ALI = "upos-sz-mirrorali.bilivideo.com"
private const val COS = "upos-sz-mirrorcos.bilivideo.com"
private const val COSB = "upos-sz-mirrorcosb.bilivideo.com"
private const val FILE = "/upgcxcode/43/31/13073143/13073143_p1-1-30032.m4s"

private fun host(url: String) = url.substringAfter("://").substringBefore('/')

class RegionCdnTest : RegionTest() {
    /** Lets [winner] win every race it is in, once [go] is open. */
    private class FakeProbe(@Volatile var winner: String?, val go: CountDownLatch = CountDownLatch(0)) : CdnProbe {
        val races = CopyOnWriteArrayList<List<String>>()

        /** Races between more than one host. The others only check the known winner. */
        val measurements get() = races.filter { it.size > 1 }

        override fun fastest(urls: List<String>, bytes: Int, timeoutMs: Long): String? {
            races += urls
            go.await(20, TimeUnit.SECONDS)
            return urls.firstOrNull { host(it) == winner }
        }
    }

    private var elapsed = 0L

    @After
    fun forgetNodes() {
        RegionCdn.nodes = null
    }

    private fun measureWith(probe: FakeProbe) {
        RegionCdn.nodes = CdnNodes(probe) { System.nanoTime() + elapsed }
    }

    private fun automatic(vararg cdn: Pair<Region, String>) =
        router(booleans = mapOf(regionCdnAuto.key to true), strings = cdn.associate { (region, host) -> region.cdn.key to host })

    private fun stream(base: String, vararg backups: String) = JSONObject().put("base_url", base).put("backup_url", JSONArray(backups.toList()))

    private fun cosStream() = stream("https://$COS$FILE?os=cosbv&upsig=1", "https://$COSB$FILE?os=cosbbv&upsig=2")

    private fun JSONObject.urls() = listOf(getString("base_url")) + getJSONArray("backup_url").let { list -> (0 until list.length()).map(list::getString) }

    private fun played(region: Region = Region.HK, stream: JSONObject = cosStream()): List<String> {
        RegionCdn.apply(region, listOf(stream))
        return stream.urls()
    }

    @Test
    fun thePlayerGetsEveryStreamFromTheChosenHostAndTheOriginalAsFirstBackup() {
        val body = JSONObject(resourceText("region/playurl.json"))
        val dash = JSONObject(body.toString()).getJSONObject("dash")
        serve(Region.HK to RegionReply.Ok(body))
        val request = proto {
            message(1) {
                varint(2, 120453316)
                varint(3, 80)
            }
        }

        val reply = router(Region.HK, strings = mapOf(Region.HK.cdn.key to ALI)).prepareMoss(PLAY, request)!!.reply(fixture(playViewDir, "area-limit.bin"))

        val vod = ProtoMessage.parse(reply).message(1)!!
        val videos = vod.messages(5).mapNotNull { it.message(2) }.map { listOf(it.string(1)!!) + it.strings(2) }
        val audios = vod.messages(6).map { listOf(it.string(2)!!) + it.strings(3) }
        val originals = listOf("video", "audio").flatMap { kind -> dash.getJSONArray(kind).let { list -> (0 until list.length()).map(list::getJSONObject) } }
            .map { it.urls() }
        assertEquals(5, (videos + audios).size)
        for (urls in videos + audios) {
            val original = originals.single { it.first().substringAfter("/upgcxcode") == urls.first().substringAfter("/upgcxcode") }
            assertEquals("https://$ALI/upgcxcode${original.first().substringAfter("/upgcxcode")}", urls.first())
            assertEquals(original, urls.drop(1))
        }
    }

    @Test
    fun aUrlTheServerIssuedForTheHostIsUsedAsItIs() {
        router(strings = mapOf(Region.HK.cdn.key to COSB))
        assertEquals(listOf("https://$COSB$FILE?os=cosbbv&upsig=2", "https://$COS$FILE?os=cosbv&upsig=1"), played())
    }

    @Test
    fun aP2pBaseIsReplacedThroughItsMirrorBackupAndKeepsThatScheme() {
        router(strings = mapOf(Region.CN.cdn.key to ALI))
        val file = "/upgcxcode/66/32/44499993266/44499993266-1-30077.m4s?os=coso1bv"
        val node = "http://180.103.160.161:8000/v1/resource$file"
        val other = "https://xy116x196x140x6xy.edge.mountaintoys.cn:8082/v1/resource$file"
        val mirror = "http://upos-sz-mirrorcoso1.bilivideo.com$file"

        assertEquals(listOf("http://$ALI$file", node, mirror), played(Region.CN, stream(node, mirror)))
        assertEquals("P2P nodes only", listOf(node, other), played(Region.CN, stream(node, other)))
    }

    @Test
    fun anAkamaiUrlIsNotTheOneToMoveWhenThereIsAnother() {
        router(strings = mapOf(Region.HK.cdn.key to ALI))
        val akamai = "https://upos-hz-mirrorakam.akamaized.net$FILE?os=akam&hdnts=1"
        val overseas = "https://upos-sz-mirrorcosov.bilivideo.com$FILE?os=cosovbv"
        assertEquals(listOf("https://$ALI$FILE?os=cosovbv", akamai, overseas), played(stream = stream(akamai, overseas)))
    }

    @Test
    fun withNoHostSetAndTheAutomaticChoiceOffNothingChangesAndNothingIsAsked() {
        val probe = FakeProbe(ALI).also(::measureWith)
        router(strings = mapOf(Region.TW.cdn.key to ALI))
        assertEquals(cosStream().urls(), played(Region.HK))
        assertTrue(probe.races.isEmpty())
    }

    @Test
    fun aHostTheUserSetIsNotMeasured() {
        val probe = FakeProbe(COSB).also(::measureWith)
        automatic(Region.HK to ALI)
        assertEquals(ALI, host(played().first()))
        assertTrue(probe.races.isEmpty())
    }

    @Test
    fun theFastestNodeIsMeasuredOncePerRegionWithTheStreamItself() {
        val probe = FakeProbe(ALI).also(::measureWith)
        automatic()

        assertEquals(listOf("https://$ALI$FILE?os=cosbv&upsig=1") + cosStream().urls(), played())
        assertEquals(ALI, host(played().first()))

        val measured = probe.measurements.single()
        assertTrue("the server's own nodes take part", measured.containsAll(cosStream().urls()))
        assertTrue(measured.all { it.substringAfter("/upgcxcode").startsWith(FILE.substringAfter("/upgcxcode")) })
        assertEquals("one race per node", measured.size, measured.map(::host).distinct().size)

        played(Region.TW)
        assertEquals(2, probe.measurements.size)
    }

    @Test
    fun southeastAsiaIsMeasuredOnTheMainlandMirrorsToo() {
        val probe = FakeProbe(ALI).also(::measureWith)
        automatic()
        val file = "/iupxcodeboss/9t/l7/n240514er10b8kr6m0hcb21coj8ql79t-1-231210110000.m4s"

        val urls = played(Region.TH, stream("http://upos-sz-mirrorcosbstar1.bilivideo.com$file"))

        assertEquals("http://$ALI$file", urls.first())
        assertTrue(probe.measurements.single().map(::host).containsAll(listOf("upos-sz-mirrorcosbstar1.bilivideo.com", ALI)))
    }

    @Test
    fun aWinnerThatFailsIsMeasuredAnew() {
        val probe = FakeProbe(ALI).also(::measureWith)
        automatic()
        played()

        probe.winner = COSB
        assertEquals(COSB, host(played().first()))
        assertEquals(2, probe.measurements.size)
    }

    @Test
    fun aResultIsMeasuredAnewAfterAWhile() {
        val probe = FakeProbe(ALI).also(::measureWith)
        automatic()
        played()

        elapsed = TimeUnit.MINUTES.toNanos(30)
        played()
        assertEquals(1, probe.measurements.size)

        elapsed = TimeUnit.MINUTES.toNanos(60)
        played()
        assertEquals(2, probe.measurements.size)
    }

    @Test
    fun withNoNodeAnsweringTheStreamsStayAndTheNextPlaybackMeasuresAgain() {
        val probe = FakeProbe(null).also(::measureWith)
        automatic()
        assertEquals(cosStream().urls(), played())

        probe.winner = ALI
        assertEquals(ALI, host(played().first()))
    }

    @Test
    fun playbackDoesNotWaitForASlowMeasurementAndTheNextOneUsesIt() {
        val probe = FakeProbe(ALI, CountDownLatch(1)).also(::measureWith)
        automatic()

        val started = System.nanoTime()
        assertEquals(cosStream().urls(), played())
        assertTrue("it gives the measurement a chance", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) >= 1_000)

        probe.go.countDown()
        assertEquals(ALI, host(played().first()))
        assertEquals(1, probe.measurements.size)
    }

    @Test
    fun twoPlaybacksAtOnceShareOneMeasurement() {
        val probe = FakeProbe(ALI, CountDownLatch(1)).also(::measureWith)
        automatic()
        val players = Executors.newFixedThreadPool(4)
        try {
            val playing = (1..4).map { players.submit<List<String>> { played() } }
            while (probe.measurements.isEmpty()) Thread.sleep(5)
            Thread.sleep(200)
            probe.go.countDown()
            for (player in playing) assertEquals(ALI, host(player.get(10, TimeUnit.SECONDS).first()))
        } finally {
            players.shutdownNow()
        }
        assertEquals(1, probe.measurements.size)
    }

    @Test
    fun southeastAsiaCanUseAMainlandMirrorToo() {
        router(strings = mapOf(Region.TH.cdn.key to ALI))
        val file = "/iupxcodeboss/9t/l7/n240514er10b8kr6m0hcb21coj8ql79t-1-231210110000.m4s"
        assertEquals("http://$ALI$file", played(Region.TH, stream("http://upos-sz-mirrorcosbstar1.bilivideo.com$file")).first())
    }

    @Test
    fun theSampleIsTheBestStreamThatAMirrorServes() {
        fun video(bandwidth: Int, url: String) = stream(url).put("bandwidth", bandwidth)
        fun reply(vararg videos: JSONObject) = JSONObject().put("data", JSONObject().put("dash", JSONObject().put("video", JSONArray(videos.toList()))))

        val sample = sampleIn(reply(video(1, "https://$COS/upgcxcode/1.m4s"), video(3, "https://1.2.3.4:8082/v1/resource/upgcxcode/3.m4s"), video(2, "https://$COS/upgcxcode/2.m4s?upsig=1")))

        assertEquals("https://$ALI/upgcxcode/2.m4s?upsig=1", sample!!.on(ALI))
        assertNull(sampleIn(reply(video(3, "https://1.2.3.4:8082/v1/resource/upgcxcode/3.m4s"))))
        assertNull("a refused video has no data", sampleIn(JSONObject("""{"code":-404,"message":"啥都木有"}""")))
    }

    @Test
    fun aSpeedReadsInTheUnitThatFitsIt() {
        val node = CDN_NODES.first()
        assertEquals(listOf("…", "失败", "1023 KB/s", "1.0 MB/s", "11.5 MB/s"), listOf(null, 0, 1023, 1024, 11_776).map { NodeSpeed(node, it).label })
    }

    @Test
    fun aStreamWithoutBackupsOrWithOddValuesIsHandled() {
        router(strings = mapOf(Region.HK.cdn.key to ALI))
        val bare = JSONObject().put("base_url", "https://$COS$FILE")
        val empty = JSONObject().put("base_url", JSONObject.NULL).put("backup_url", JSONArray(listOf(1, "")))
        RegionCdn.apply(Region.HK, listOf(bare, empty))
        assertEquals(listOf("https://$ALI$FILE", "https://$COS$FILE"), bare.urls())
        assertNull(StreamUrls(empty).on(ALI))
    }
}
