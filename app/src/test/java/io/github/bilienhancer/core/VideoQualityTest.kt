package io.github.bilienhancer.core

import com.bilibili.ship.theseus2.united.page.screenstate.PlayerMode
import com.bilibili.ship.theseus2.united.page.screenstate.ScreenState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoQualityTest {
    private val config = Config(listOf(videoQuality, fakeWifi))
    private val router = Router(listOf(videoQuality, fakeWifi), config, RecordingLogger())
    private val unite = "${Playerunite.SERVICE}/PlayViewUnite"
    private val legacy = "${Playerunite.PLAYURL_SERVICE}/PlayView"

    @After fun reset() = config.useDefaults("test")

    private fun enable(vararg options: Pair<String, Boolean>, ints: Map<String, Int> = emptyMap()) {
        config.reload(flags(mapOf(Features.VIDEO_QUALITY to true, *options), ints))
    }

    private fun ProtoWriter.video(qn: Long, rate: Long, codec: Long = 7, url: String = "video") {
        message(5) {
            message(1) { varint(1, qn); varint(6, 1); string(2, "fmt$qn") }
            message(2) { string(1, url); varint(3, rate); varint(4, codec); string(9, "30"); varint(10, 1920); varint(11, 1080) }
        }
    }

    @Test fun legacyPreservesTeenModeAndAbWhileUniteOnlyChangesTheNestedVod() {
        enable(VideoQuality.trial.key to true)
        val request = proto { varint(3, 32); varint(5, 8192); varint(11, 0); varint(22, 42) }
        val old = ProtoMessage.parse(router.prepareMoss(legacy, request)!!.request)
        assertEquals(127L, old.varint(3))
        assertEquals(0L, old.varint(11))
        val modern = ProtoMessage.parse(router.prepareMoss(unite, proto { message(1, request); string(3, "detail") })!!.request)
        assertEquals("detail", modern.string(3))
        val vod = modern.message(1)!!
        assertEquals(127L, vod.varint(3))
        assertEquals(8192L or 4048L, vod.varint(5))
        assertEquals(true, vod.bool(8))
        assertEquals(true, vod.bool(11))
        assertEquals(42L, vod.varint(22))
        val reply = proto { message(1) { video(80, 1) }; message(7) { varint(1, 1) } }
        assertTrue(ProtoMessage.parse(router.applyMoss(legacy, reply)).has(7))
        assertFalse(ProtoMessage.parse(router.applyMoss(unite, reply)).has(7))
    }

    @Test fun trialSyncOnlyUnlocksActualStreamsAndTheirPanelEntries() {
        val reply = proto {
            message(7) { varint(1, 1) }
            message(1) {
                varint(4, 7)
                video(80, 500, codec = 12)
                video(127, 900, url = "")
                message(12) {
                    message(1) { message(1) { varint(1, 127); varint(6, 1) } }
                    message(1) { message(2) { varint(1, 1); message(6) { varint(1, 80); varint(6, 1) } } }
                }
            }
        }
        enable(VideoQuality.trial.key to true)
        val vod = ProtoMessage.parse(router.applyMoss(unite, reply)).message(1)!!
        assertEquals(80L, vod.varint(1))
        assertEquals("fmt80", vod.string(2))
        assertEquals(12L, vod.varint(4))
        val streams = vod.messages(5).map { it.message(1)!! }
        assertEquals(true, streams.first().bool(14))
        assertFalse(streams.first().has(6))
        assertEquals(true, streams.last().bool(6))
        val panel = vod.message(12)!!.messages(1)
        assertEquals(true, panel.first().message(1)!!.bool(6))
        val group = panel.last().message(2)!!
        assertFalse(group.has(1))
        assertEquals(true, group.bool(3))
        assertEquals(true, group.message(6)!!.bool(14))
        enable(VideoQuality.trial.key to true, VideoQuality.syncUi.key to false)
        val untouched = ProtoMessage.parse(router.applyMoss(unite, reply))
        assertFalse(untouched.has(7))
        assertEquals(true, untouched.message(1)!!.messages(5).first().message(1)!!.bool(6))
    }

    @Test fun choosesByTierAndSortsOnlyEquivalentDashRepresentations() {
        enable()
        val reply = proto {
            message(1) {
                varint(1, 32)
                video(112, 200)
                video(116, 900)
                video(112, 100, codec = 12)
                video(112, 600)
                message(5) {
                    message(1) { varint(1, 80) }
                    message(4) { for (rate in listOf(300L, 500L)) message(1) { varint(3, rate); string(1, "url") } }
                }
            }
        }
        val updated = router.applyMoss(unite, reply)
        val vod = ProtoMessage.parse(updated).message(1)!!
        assertEquals(112L, vod.varint(1))
        assertEquals(listOf(600L, 900L, 100L, 200L), vod.messages(5).mapNotNull { it.message(2)?.varint(3) })
        assertEquals(listOf(500L, 300L), vod.messages(5).last().message(4)!!.messages(1).map { it.varint(3) })
        assertSame(updated, router.applyMoss(unite, updated))
    }

    @Test fun highestAndSdrPolicyRespectExplicitScreenChoicesAndMissingTiers() {
        val available = listOf(80, 120, 125, 126, 127)
        enable()
        for (tier in listOf(127, 126, 125, 120, 80)) {
            assertEquals(tier, VideoQuality.select(available.filter { it <= tier }, 0, 32))
        }
        enable(VideoQuality.avoidHdr.key to true)
        assertEquals(127, VideoQuality.select(available, 0, 126))
        assertEquals(120, VideoQuality.select(available.dropLast(1), 0, 126))
        assertNull(VideoQuality.select(listOf(125, 126), 0, 126))
        enable(VideoQuality.highest.key to false, ints = mapOf(VideoQuality.half.key to 7, VideoQuality.full.key to 4))
        assertEquals(80, VideoQuality.target(false))
        assertEquals(120, VideoQuality.target(true))
        assertEquals(80, VideoQuality.select(available - 120, VideoQuality.target(true), 32))
        assertEquals(80L, ProtoMessage.parse(router.prepareMoss(legacy, proto { varint(3, 32) })!!.request).varint(3))
        enable(VideoQuality.highest.key to false, VideoQuality.avoidHdr.key to true)
        assertNull(VideoQuality.select(available, 0, 80))
        assertEquals(120, VideoQuality.select(available.dropLast(1), 0, 125))
    }

    private data class Quality(val qn: Int) : Comparable<Quality> {
        override fun compareTo(other: Quality) = qn.compareTo(other.qn)
    }

    private class Flow(var value: Any)

    private class Strategy(val screen: ScreenState, val reply: KPlayViewUniteReply)

    @Test fun theseusUsesPlayerModeForBothInitialQualityAndTheAutomaticRange() {
        enable(ints = mapOf(VideoQuality.half.key to 7, VideoQuality.full.key to 1))
        val screen = ScreenState(PlayerMode.HalfScreen)
        val vod = Vod(32, listOf(Track(80, "hd"), Track(120, "uhd"), Track(127, "")))
        val service = Strategy(screen, KPlayViewUniteReply(vod))
        val original = Quality(16)..Quality(32)
        fun transformed(target: MethodRef, type: Class<*>, value: Any): Any? {
            val call = Call(emptyList(), type, receiver = service)
            return (router.decide(target, call) as Outcome.Transform).result(value)
        }
        fun assertScreen(qn: Int) {
            assertEquals(qn, transformed(QualityRanges.initial, Int::class.javaPrimitiveType!!, 32))
            assertEquals(Quality(qn)..Quality(qn), transformed(QualityRanges.strategy, ClosedRange::class.java, original))
        }
        assertScreen(80)
        screen.mode = PlayerMode.Fullscreen
        assertScreen(120)
        screen.mode = PlayerMode.HalfScreen
        assertScreen(80)
        enable(VideoQuality.highest.key to false)
        assertSame(original, transformed(QualityRanges.strategy, ClosedRange::class.java, original))
    }

    @Test fun rangeUsesHostTypesAndFullScreenLeavesHalfScreenAlone() {
        enable(ints = mapOf(VideoQuality.half.key to 7, VideoQuality.full.key to 4))
        val original = Quality(16)..Quality(32)
        val half = Flow(original)
        val auto = Flow(original)
        val state = kotlin.jvm.internal.Ref.BooleanRef()
        val args = listOf(false, half, auto, state, null, null, null, null, 0f, false, false)
        fun update() = (router.decide(QualityRanges.legacy, Call(args, Void.TYPE)) as Outcome.After).action()
        update()
        assertEquals(Quality(80)..Quality(80), half.value)
        assertEquals(half.value, auto.value)
        state.element = true
        update()
        assertEquals(Quality(80)..Quality(80), half.value)
        assertEquals(Quality(120)..Quality(120), auto.value)
    }

    private enum class Network { MOBILE, WIFI, ViaWWAN, ViaWiFi, NotReachable, ETHERNET }

    @Test fun fakeWifiOnlyRemapsCellularAndUsesTheHostEnum() {
        val target = (fakeWifi.rules.first() as Rule.Method).target
        val call = Call(emptyList(), Network::class.java)
        assertSame(Outcome.Proceed, router.decide(target, call))
        config.reload(flags(Features.FAKE_WIFI to true))
        val change = router.decide(target, call) as Outcome.Transform
        assertSame(Network.WIFI, change.result(Network.MOBILE))
        assertSame(Network.ViaWiFi, change.result(Network.ViaWWAN))
        assertSame(Network.NotReachable, change.result(Network.NotReachable))
        assertSame(Network.ETHERNET, change.result(Network.ETHERNET))
    }
}

private class KPlayViewUniteReply(val vodInfo: Vod)
private class Vod(val quality: Int, val streamList: List<Track>)
private class Track(quality: Int, url: String) {
    val streamInfo = Info(quality)
    val content = Content(KDashVideo(url))
    class Info(val quality: Int) { val errCode = ErrorCode(0) }
    class ErrorCode(val value: Int)
    class Content(val value: KDashVideo)
    class KDashVideo(val baseUrl: String) { val backupUrl = emptyList<String>() }
}
