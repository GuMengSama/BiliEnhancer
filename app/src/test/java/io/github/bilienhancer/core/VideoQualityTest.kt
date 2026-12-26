package io.github.bilienhancer.core

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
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
    private val config = Config(listOf(videoQuality))
    private val router = Router(listOf(videoQuality), config, RecordingLogger())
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

    private fun uniteRequest(
        spmid: String = "",
        fromSpmid: String = "",
        fromScene: String = "",
        extra: Map<String, String> = emptyMap(),
    ): ByteArray = proto {
        message(1) { varint(3, 32) }
        if (spmid.isNotEmpty()) string(2, spmid)
        if (fromSpmid.isNotEmpty()) string(3, fromSpmid)
        for ((k, v) in extra) {
            message(4) { string(1, k); string(2, v) }
        }
        if (fromScene.isNotEmpty()) string(8, fromScene)
    }

    @Test fun historyAndNormalEntriesFromStoryAreSteeredWhileVerticalStoryRequestsAreSkipped() {
        enable()
        val reply = proto { message(1) { varint(1, 32); video(32, 100); video(80, 500) } }
        // History spmid ("main.my-history.0.0") must not be mistaken for vertical story playback.
        for (req in listOf(
            uniteRequest(spmid = "united.player-video-detail.0.0", fromSpmid = "main.my-history.0.0", fromScene = "normal"),
            uniteRequest(fromSpmid = "main.my-history.0.0"),
            uniteRequest(
                spmid = "united.player-video-detail.0.0",
                fromSpmid = "main.ugc-video-detail-vertical.0.0",
                fromScene = "normal",
                extra = mapOf("from_spmid" to "main.ugc-video-detail-vertical.0.0", "ads_info" to "a story", "history_id" to "42"),
            ),
        )) {
            val prepared = router.prepareMoss(unite, req)!!
            assertEquals(127L, ProtoMessage.parse(prepared.request).message(1)!!.varint(3))
            assertEquals(80L, ProtoMessage.parse(prepared.reply(reply)).message(1)!!.varint(1))
        }
        val legacyHistory = proto { varint(3, 32); string(9, "main.ugc-video-detail.0.0"); string(10, "main.my-history.0.0") }
        assertEquals(127L, ProtoMessage.parse(router.prepareMoss(legacy, legacyHistory)!!.request).varint(3))

        // Real 9.21/9.25 vertical video sources stay excluded.
        for (storyReq in listOf(
            uniteRequest(spmid = "main.ugc-video-detail-vertical.0.0", fromSpmid = "main.my-history.0.0", fromScene = "story"),
            uniteRequest(spmid = "main.ugc-video-detail-verticalspace.0.0", fromScene = "story"),
            uniteRequest(spmid = "ad.ugc-video-detail-vertical.0.0"),
            uniteRequest(spmid = "main.ugc-video-detail-vertical.0.0", extra = mapOf("story_video_bg_play_listen" to "1")),
            uniteRequest(extra = mapOf("story_video_bg_play_listen" to "")),
            uniteRequest(extra = mapOf("from_scene" to "story")),
            uniteRequest(spmid = "main.story-feed.0.0"),
            uniteRequest(fromScene = "story"),
            uniteRequest(fromSpmid = "main.ugc-video-detail-vertical.multi-p.0"),
        )) {
            val call = router.prepareMoss(unite, storyReq)!!
            // VideoQuality sat out the call, leaving both request and reply untouched.
            assertEquals(32L, ProtoMessage.parse(call.request).message(1)!!.varint(3))
            assertEquals(32L, ProtoMessage.parse(call.reply(reply)).message(1)!!.varint(1))
        }
        val legacyStory = proto { varint(3, 32); string(9, "main.ugc-video-detail-vertical.0.0") }
        assertEquals(32L, ProtoMessage.parse(router.prepareMoss(legacy, legacyStory)!!.request).varint(3))
        val legacyStoryNamed = proto { varint(3, 32); string(9, "main.story-feed.0.0") }
        assertEquals(32L, ProtoMessage.parse(router.prepareMoss(legacy, legacyStoryNamed)!!.request).varint(3))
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
        // Without highest, avoiding HDR drops to 4K SDR (120) rather than jumping up to 8K (127).
        assertEquals(120, VideoQuality.select(available, 0, 126))
        assertEquals(80, VideoQuality.select(available - 120, 0, 126))
        assertEquals(127, VideoQuality.select(listOf(125, 126, 127), 0, 126))
        assertEquals(120, VideoQuality.select(available.dropLast(1), 0, 125))
    }

    private data class Quality(val qn: Int) : Comparable<Quality> {
        override fun compareTo(other: Quality) = qn.compareTo(other.qn)
    }

    private class Flow(var value: Any?)

    private class Strategy(
        val screen: ScreenState,
        val reply: KPlayViewUniteReply,
        val auto: MutableState<Any?> = mutableStateOf(null),
    )

    private fun Strategy.range(original: Any?) =
        (router.decide(QualityRanges.strategy, Call(emptyList(), ClosedRange::class.java, receiver = this)) as Outcome.Transform).result(original)

    private fun Strategy.switchByHand() {
        val _ = router.decide(QualityRanges.switching, Call(listOf(true), Void.TYPE, receiver = this))
    }

    private fun Strategy.setTrialing(active: Boolean) {
        val _ = router.decide(QualityRanges.trialing, Call(listOf(active), Void.TYPE, receiver = this))
    }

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
        assertSame(Outcome.Proceed, router.decide(QualityRanges.strategy, Call(emptyList(), ClosedRange::class.java, receiver = service)))
        assertSame(Outcome.Proceed, router.decide(QualityRanges.initial, Call(emptyList(), Int::class.javaPrimitiveType!!, receiver = service)))
    }

    @Test fun screenLocksSurviveTheExplicitQualityLatchAfterFullScreen() {
        enable(VideoQuality.highest.key to false, ints = mapOf(VideoQuality.half.key to 10, VideoQuality.full.key to 9))
        val screen = ScreenState(PlayerMode.HalfScreen)
        val vod = Vod(32, listOf(Track(32, "sd"), Track(64, "hd"), Track(80, "fhd")))
        val service = Strategy(screen, KPlayViewUniteReply(vod), mutableStateOf(Quality(16)..Quality(80)))
        assertEquals(Quality(32)..Quality(32), service.range(Quality(16)..Quality(64)))
        screen.mode = PlayerMode.Fullscreen
        assertEquals(Quality(64)..Quality(64), service.range(null))
        screen.mode = PlayerMode.HalfScreen
        assertEquals(Quality(32)..Quality(32), service.range(null))
        enable(VideoQuality.highest.key to false)
        assertSame(Outcome.Proceed, router.decide(QualityRanges.strategy, Call(emptyList(), ClosedRange::class.java, receiver = service)))
    }

    @Test fun aHandPickHoldsUntilTheScreenModeChanges() {
        enable(ints = mapOf(VideoQuality.half.key to 10, VideoQuality.full.key to 9))
        val screen = ScreenState(PlayerMode.HalfScreen)
        val vod = Vod(32, listOf(Track(32, "sd"), Track(64, "hd"), Track(127, "8k")))
        val service = Strategy(screen, KPlayViewUniteReply(vod), mutableStateOf(Quality(16)..Quality(80)))
        val explicit = Quality(16)..Quality(80)
        service.switchByHand()
        assertNull(service.range(null))
        assertSame(explicit, service.range(explicit))
        screen.mode = PlayerMode.Fullscreen
        assertEquals(Quality(64)..Quality(64), service.range(null))
        service.switchByHand()
        assertNull(service.range(null))
        assertSame(explicit, service.range(explicit))
        screen.mode = PlayerMode.HalfScreen
        assertEquals(Quality(32)..Quality(32), service.range(null))
        val _ = router.decide(QualityRanges.switching, Call(listOf(false), Void.TYPE, receiver = service))
        assertEquals(Quality(32)..Quality(32), service.range(null))
    }

    /** Bilibili's controls of one player, with the quality that plays. */
    private class Controls(var qn: Int) {
        fun f() = Quality(qn)
        fun g() = 1f
    }

    private class PlayingStrategy(val screen: ScreenState, val reply: KPlayViewUniteReply, val controls: Controls)

    @Test fun theMenuMarksWhatPlaysUnlessThePersonPicked() {
        enable()
        val screen = ScreenState(PlayerMode.HalfScreen)
        val controls = Controls(80)
        val service = PlayingStrategy(screen, KPlayViewUniteReply(Vod(64, listOf(Track(64, "hd"), Track(80, "fhd")))), controls)
        val saved = Quality(64)
        fun marked(player: Any = controls): Any? =
            when (val outcome = router.decide(QualityRanges.marked, Call(listOf(player), Quality::class.java))) {
                is Outcome.Transform -> outcome.result(saved)
                else -> saved
            }
        fun range() = (router.decide(QualityRanges.strategy, Call(emptyList(), ClosedRange::class.java, receiver = service)) as Outcome.Transform)
            .result(Quality(16)..Quality(64))
        assertEquals(saved, marked())
        range()
        assertEquals(Quality(80), marked())
        assertEquals(saved, marked(Controls(80)))
        val _ = router.decide(QualityRanges.switching, Call(listOf(true), Void.TYPE, receiver = service))
        assertEquals(saved, marked())
        range()
        assertEquals(saved, marked())
        screen.mode = PlayerMode.Fullscreen
        range()
        assertEquals(Quality(80), marked())
        enable(VideoQuality.highest.key to false)
        assertEquals(saved, marked())
        enable(VideoQuality.highest.key to false, ints = mapOf(VideoQuality.full.key to 9))
        controls.qn = 64
        range()
        assertEquals(Quality(64), marked())
    }

    @Test fun strategyAvoidHdrAloneClampsHdrAutoRangesTo4kSdr() {
        enable(VideoQuality.highest.key to false, VideoQuality.avoidHdr.key to true)
        val screen = ScreenState(PlayerMode.HalfScreen)
        val vod = Vod(80, listOf(Track(80, "fhd"), Track(120, "4k"), Track(129, "hdr")))
        val service = Strategy(screen, KPlayViewUniteReply(vod))
        assertEquals(Quality(16)..Quality(120), service.range(Quality(16)..Quality(129)))
        assertEquals(Quality(120)..Quality(120), service.range(Quality(125)..Quality(129)))
        val sdr = Quality(16)..Quality(80)
        assertSame(sdr, service.range(sdr))
        assertNull(service.range(null))
    }

    private class StrategyWithDecoyRange(
        val screen: ScreenState,
        val reply: KPlayViewUniteReply,
        val decoy: MutableState<Any?> = mutableStateOf(0f..1f),
        val auto: MutableState<Any?> = mutableStateOf(null),
    )

    @Test fun templateRangeSkipsNonQualityClosedRangesAndSelectedTreatsNullErrCodeAsZero() {
        enable(VideoQuality.highest.key to false, ints = mapOf(VideoQuality.half.key to 9))
        val screen = ScreenState(PlayerMode.HalfScreen)
        val vod = Vod(32, listOf(Track(64, "hd", errCode = null), Track(80, "fhd", errCode = Track.ErrorCode(1))))
        val service = StrategyWithDecoyRange(screen, KPlayViewUniteReply(vod), auto = mutableStateOf(Quality(16)..Quality(80)))
        val range = (router.decide(QualityRanges.strategy, Call(emptyList(), ClosedRange::class.java, receiver = service)) as Outcome.Transform).result(null)
        assertEquals(Quality(64)..Quality(64), range)

        enable(VideoQuality.highest.key to true)
        val maxRange = (router.decide(QualityRanges.strategy, Call(emptyList(), ClosedRange::class.java, receiver = service)) as Outcome.Transform).result(null)
        assertEquals(Quality(64)..Quality(64), maxRange)
    }

    @Test fun highestOutlastsBilibiliTrialModeOnlyWhileInfiniteTrialIsOn() {
        val screen = ScreenState(PlayerMode.HalfScreen)
        val vod = Vod(80, listOf(Track(80, "fhd"), Track(120, "4k")))
        val service = Strategy(screen, KPlayViewUniteReply(vod), mutableStateOf(Quality(16)..Quality(80)))
        enable()
        service.setTrialing(true)
        assertNull(service.range(null))
        enable(VideoQuality.trial.key to true)
        assertEquals(Quality(120)..Quality(120), service.range(null))
        assertEquals(Quality(120)..Quality(120), service.range(Quality(16)..Quality(80)))
        enable(VideoQuality.trial.key to false)
        service.setTrialing(false)
        assertEquals(Quality(120)..Quality(120), service.range(null))
        assertNull(Strategy(screen, KPlayViewUniteReply(vod)).range(null))
    }

    @Test fun hdrVividCountsAsHdrAndSelectionFollowsTierRank() {
        enable()
        assertEquals(129, VideoQuality.select(listOf(120, 125, 129), 0, 80))
        assertEquals(129, VideoQuality.select(listOf(129, 80), 127, 32))
        assertEquals(129, VideoQuality.select(listOf(129, 125, 120), 126, 32))
        assertEquals(116, VideoQuality.select(listOf(116, 80), 112, 32))
        assertEquals(80, VideoQuality.select(listOf(112, 80), 116, 32))
        enable(VideoQuality.avoidHdr.key to true)
        assertEquals(120, VideoQuality.select(listOf(120, 125, 129), 0, 129))
        assertNull(VideoQuality.select(listOf(129), 0, 129))
        enable(VideoQuality.highest.key to false, VideoQuality.avoidHdr.key to true)
        assertEquals(120, VideoQuality.select(listOf(80, 120, 129), 0, 129))
        assertEquals(120L, ProtoMessage.parse(router.prepareMoss(legacy, proto { varint(3, 129) })!!.request).varint(3))
        enable()
        val reply = proto { message(1) { varint(1, 80); video(80, 1); video(129, 1) } }
        assertEquals(129L, ProtoMessage.parse(router.applyMoss(unite, reply)).message(1)!!.varint(1))
        assertEquals("HDR Vivid", VideoToolsCodec.qualityLabel(129))
        val downloadJson = """
            {"code":0,"data":{"dash":{"duration":10,
              "video":[
                {"id":125,"codecid":12,"bandwidth":12000000,"baseUrl":"https://v125.m4s"},
                {"id":129,"codecid":12,"bandwidth":15000000,"baseUrl":"https://v129.m4s"},
                {"id":126,"codecid":12,"bandwidth":18000000,"baseUrl":"https://v126.m4s"},
                {"id":127,"codecid":12,"bandwidth":26000000,"baseUrl":"https://v127.m4s"}
              ],
              "audio":[{"id":30280,"bandwidth":192000,"baseUrl":"https://a.m4s"}]}}}
        """.trimIndent()
        assertEquals(listOf(127, 126, 129, 125), VideoToolsCodec.parsePlayUrlOptions(downloadJson).getOrThrow().map { it.qn })
    }

    private class LegacyScreen(var fullscreen: Boolean) {
        class State(@JvmField val b: Boolean)
        fun f() = State(fullscreen)
    }

    private class RenamedLegacyScreen(var fullscreen: Boolean) {
        class RenamedState(@JvmField val x: Boolean, @JvmField val y: Boolean, @JvmField val z: Boolean) {
            override fun toString() = "ScreenState(isPortrait=$x, isFullscreen=$y, isReversed=$z)"
        }
        fun g() = RenamedState(!fullscreen, fullscreen, false)
    }

    @Test fun legacyUsesLiveScreenStateAcrossFullscreenReturnAndAppliesHighest() {
        enable(VideoQuality.highest.key to false, ints = mapOf(VideoQuality.half.key to 10, VideoQuality.full.key to 9))
        val original = Quality(16)..Quality(32)
        val half = Flow(original)
        val auto = Flow(original)
        val latch = kotlin.jvm.internal.Ref.BooleanRef()
        val screen = LegacyScreen(false)
        val args = listOf(false, half, auto, latch, null, null, null, screen, 0f, false, false)
        fun update() = (router.decide(QualityRanges.legacy, Call(args, Void.TYPE)) as Outcome.After).action()
        update()
        assertEquals(Quality(32)..Quality(32), half.value)
        assertEquals(Quality(32)..Quality(32), auto.value)
        latch.element = true
        screen.fullscreen = true
        update()
        // Explicit-preference users only collect args[1], so fullscreen overrides must update both flows.
        assertEquals(Quality(64)..Quality(64), half.value)
        assertEquals(Quality(64)..Quality(64), auto.value)
        // Exiting fullscreen leaves the host's hasFullscreen latch true, while live screen state returns false.
        screen.fullscreen = false
        update()
        assertEquals(Quality(32)..Quality(32), half.value)
        assertEquals(Quality(32)..Quality(32), auto.value)

        // Fullscreen lock with half-screen unlocked updates both flows in fullscreen and unpins both on return.
        enable(VideoQuality.highest.key to false, ints = mapOf(VideoQuality.full.key to 9))
        half.value = original
        auto.value = original
        screen.fullscreen = true
        update()
        assertEquals(Quality(64)..Quality(64), half.value)
        assertEquals(Quality(64)..Quality(64), auto.value)
        screen.fullscreen = false
        assertSame(Outcome.Proceed, router.decide(QualityRanges.legacy, Call(args, Void.TYPE)))
        assertEquals(original, half.value)
        assertEquals(original, auto.value)

        // Unlocked half/full with highest enabled lifts legacy range to 129 (or 4K when avoiding HDR) and unpins on toggle-off.
        enable(VideoQuality.highest.key to true, VideoQuality.avoidHdr.key to false)
        half.value = Quality(32)..Quality(80)
        auto.value = Quality(32)..Quality(80)
        update()
        assertEquals(Quality(129)..Quality(129), half.value)
        assertEquals(Quality(129)..Quality(129), auto.value)
        // Repeated calls while pinned preserve the original host value for later unpinning.
        update()
        assertEquals(Quality(129)..Quality(129), auto.value)
        enable(VideoQuality.highest.key to false, VideoQuality.avoidHdr.key to false)
        assertSame(Outcome.Proceed, router.decide(QualityRanges.legacy, Call(args, Void.TYPE)))
        assertEquals(Quality(32)..Quality(80), half.value)
        assertEquals(Quality(32)..Quality(80), auto.value)

        enable(VideoQuality.highest.key to true, VideoQuality.avoidHdr.key to true)
        half.value = Quality(32)..Quality(129)
        auto.value = Quality(32)..Quality(129)
        update()
        assertEquals(Quality(120)..Quality(120), half.value)
        assertEquals(Quality(120)..Quality(120), auto.value)
        // Toggling highest off while keeping avoidHdr unpins 120..120 before clamping to 32..120.
        enable(VideoQuality.highest.key to false, VideoQuality.avoidHdr.key to true)
        update()
        assertEquals(Quality(32)..Quality(120), half.value)
        assertEquals(Quality(32)..Quality(120), auto.value)

        // Avoid HDR alone clamps HDR ranges (including partial clamps and start > 120) without altering sentinel MAX_VALUE.
        half.value = Quality(125)..Quality(129)
        auto.value = Quality(0)..Quality(Int.MAX_VALUE)
        update()
        assertEquals(Quality(120)..Quality(120), half.value)
        assertEquals(Quality(0)..Quality(Int.MAX_VALUE), auto.value)

        half.value = Quality(32)..Quality(129)
        auto.value = Quality(64)..Quality(126)
        update()
        assertEquals(Quality(32)..Quality(120), half.value)
        assertEquals(Quality(64)..Quality(120), auto.value)

        // Missing live screen repo yields Proceed rather than reading the one-way fullscreen latch.
        val missingScreen = listOf(false, half, auto, latch, null, null, null, null, 0f, false, false)
        assertSame(Outcome.Proceed, router.decide(QualityRanges.legacy, Call(missingScreen, Void.TYPE)))
    }

    @Test fun aLegacyFlowThatRefusesLeavesTheOthersAlone() {
        class Refusing(private val held: Any) {
            fun getValue() = held
            fun setValue(value: Any) = check(value == held)
        }
        val original = Quality(16)..Quality(32)
        val first = Flow(original)
        fun update() = (router.decide(QualityRanges.legacy, Call(listOf(false, first, Refusing(original), null, null, null, null, LegacyScreen(false), 0f, false, false), Void.TYPE)) as Outcome.After).action()
        enable(VideoQuality.highest.key to false, ints = mapOf(VideoQuality.half.key to 10))
        update()
        assertEquals(original, first.value)
    }

    @Test fun legacyReadsRenamedScreenStateAndUpdatesRemainingFlowWhenOneIsNull() {
        enable(VideoQuality.highest.key to false, ints = mapOf(VideoQuality.half.key to 10, VideoQuality.full.key to 9))
        val nullFlow = Flow(null)
        val auto = Flow(Quality(16)..Quality(32))
        val latch = kotlin.jvm.internal.Ref.BooleanRef()
        val screen = RenamedLegacyScreen(true)
        val args = listOf(false, nullFlow, auto, latch, null, null, null, screen, 0f, false, false)
        (router.decide(QualityRanges.legacy, Call(args, Void.TYPE)) as Outcome.After).action()
        assertNull(nullFlow.value)
        assertEquals(Quality(64)..Quality(64), auto.value)
        screen.fullscreen = false
        (router.decide(QualityRanges.legacy, Call(args, Void.TYPE)) as Outcome.After).action()
        assertEquals(Quality(32)..Quality(32), auto.value)
    }
}

private class KPlayViewUniteReply(val vodInfo: Vod)
private class Vod(val quality: Int, val streamList: List<Track>)
private class Track(quality: Int, url: String, errCode: ErrorCode? = ErrorCode(0)) {
    val streamInfo = Info(quality, errCode)
    val content = Content(KDashVideo(url))
    class Info(val quality: Int, val errCode: ErrorCode?)
    class ErrorCode(val value: Int)
    class Content(val value: KDashVideo)
    class KDashVideo(val baseUrl: String) { val backupUrl = emptyList<String>() }
}
