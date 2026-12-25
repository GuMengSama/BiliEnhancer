package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoToolsTest {
    private fun fixture(path: String): ByteArray =
        checkNotNull(javaClass.classLoader?.getResourceAsStream(path)) { "missing fixture $path" }.use { it.readBytes() }

    @Test
    fun playViewUniteRulePassesWireBytesThroughUntouchedEvenWithoutVodInfo() {
        for (name in listOf("plain.bin", "copyright.bin")) {
            val raw = fixture("moss/bilibili.app.playerunite.v1.Player_PlayViewUnite/$name")
            assertNull("$name fixture only carries play_arc_conf", VideoToolsCodec.parsePlayViewUnite(raw))
            val rule = videoTools.rules.filterIsInstance<Rule.Moss>().first { it.rpc.endsWith("/PlayViewUnite") }
            assertArrayEquals(raw, rule.edit(raw))
        }
    }

    @Test
    fun parsesRealCapturedViewReplyFixturesForMetaAndCover() {
        for (name in listOf("plain-1.bin", "plain-2.bin", "ad-video.bin")) {
            val raw = fixture("moss/bilibili.app.viewunite.v1.View_View/$name")
            val meta = VideoToolsCodec.parseViewReply(raw)
            assertNotNull("should parse $name", meta)
            meta!!
            assertTrue("$name should have bvid", meta.bvid.startsWith("BV1"))
            assertTrue("$name should have aid", meta.aid > 0L)
            assertTrue("$name should have https cover url", meta.coverUrl.startsWith("https://"))
            assertTrue("$name should have title", meta.title.isNotEmpty())
            assertTrue("$name should have owner mid", meta.upMid > 0L)
        }
    }

    @Test
    fun parsesSyntheticMultiDashDolbyAndLosslessStreams() {
        val bytes = ProtoMessage.build { reply ->
            reply.addMessage(
                Playerunite.PlayViewUniteReply.PLAY_ARC,
                ProtoMessage.build { arc ->
                    arc.setVarint(Playerunite.PlayArc.AID, 170001L)
                    arc.setVarint(Playerunite.PlayArc.CID, 279786L)
                    arc.setVarint(Playerunite.PlayArc.DURATION_MS, 180_000L)
                },
            )
            reply.addMessage(
                Playerunite.PlayViewUniteReply.VOD_INFO,
                ProtoMessage.build { vod ->
                    vod.setVarint(Playerunite.VodInfo.QUALITY, 127L)
                    vod.setString(Playerunite.VodInfo.FORMAT, "hdflv2_8k")
                    vod.setVarint(Playerunite.VodInfo.TIMELENGTH, 180_000L)
                    vod.setVarint(Playerunite.VodInfo.VIDEO_CODECID, 12L)
                    vod.addMessage(
                        Playerunite.VodInfo.STREAM_LIST,
                        ProtoMessage.build { stream ->
                            stream.addMessage(
                                Playerunite.Stream.STREAM_INFO,
                                ProtoMessage.build { info ->
                                    info.setVarint(Playerunite.StreamInfo.QUALITY, 127L)
                                    info.setString(Playerunite.StreamInfo.NEW_DESCRIPTION, "8K 超高清")
                                },
                            )
                            stream.addMessage(
                                Playerunite.Stream.MULTI_DASH_VIDEO,
                                ProtoMessage.build { multi ->
                                    multi.addMessage(
                                        Playerunite.MultiDashVideo.DASH_VIDEOS,
                                        ProtoMessage.build { dash ->
                                            dash.setString(Playerunite.DashVideo.BASE_URL, "https://cdn.example/8k.m4s")
                                            dash.setVarint(Playerunite.DashVideo.BANDWIDTH, 28_000_000L)
                                            dash.setVarint(Playerunite.DashVideo.CODECID, 12L)
                                            dash.setVarint(Playerunite.DashVideo.WIDTH, 7680L)
                                            dash.setVarint(Playerunite.DashVideo.HEIGHT, 4320L)
                                            dash.setString(Playerunite.DashVideo.FRAME_RATE, "60")
                                            dash.setVarint(Playerunite.DashVideo.AUDIO_ID, 30280L)
                                        },
                                    )
                                },
                            )
                        },
                    )
                    vod.addMessage(
                        Playerunite.VodInfo.DASH_AUDIO,
                        ProtoMessage.build { audio ->
                            audio.setVarint(Playerunite.DashItem.ID, 30280L)
                            audio.setString(Playerunite.DashItem.BASE_URL, "https://cdn.example/a192.m4s")
                            audio.setVarint(Playerunite.DashItem.BANDWIDTH, 192_000L)
                        },
                    )
                    vod.addMessage(
                        Playerunite.VodInfo.LOSS_LESS_ITEM,
                        ProtoMessage.build { ll ->
                            ll.addMessage(
                                Playerunite.LossLessItem.AUDIO,
                                ProtoMessage.build { audio ->
                                    audio.setVarint(Playerunite.DashItem.ID, 30251L)
                                    audio.setString(Playerunite.DashItem.BASE_URL, "https://cdn.example/flac.m4s")
                                    audio.setVarint(Playerunite.DashItem.BANDWIDTH, 1_400_000L)
                                },
                            )
                        },
                    )
                },
            )
        }

        val info = VideoToolsCodec.parsePlayViewUnite(bytes)!!
        assertEquals(170001L, info.aid)
        assertEquals(279786L, info.cid)
        assertEquals(127, info.selectedQuality)
        assertEquals(7680, info.selectedVideo?.width)
        assertEquals(4320, info.selectedVideo?.height)
        assertEquals(30280, info.selectedAudio?.id)
        assertEquals(2, info.audios.size)

        // Fallback download options should prefer standard AAC (30280) over FLAC for MP4 MediaMuxer compatibility.
        val opts = VideoToolsCodec.optionsFromCaptured(info)
        assertEquals(1, opts.size)
        assertEquals(127, opts[0].qn)
        assertEquals(listOf("https://cdn.example/a192.m4s"), opts[0].audioUrls)

        // Verify the PlayViewUnite Moss rule notifies the observer without modifying a single wire byte.
        var observed: CapturedPlayInfo? = null
        VideoTools.observer = object : VideoObserver {
            override fun onPlayView(info: CapturedPlayInfo) {
                observed = info
            }

            override fun onViewMeta(meta: CapturedVideoMeta) = Unit
            override fun onSeekBar(bar: Any, container: Any) = Unit
            override fun onProgress(step: Any) = Unit
        }
        try {
            val rule = videoTools.rules.filterIsInstance<Rule.Moss>().first { it.rpc.endsWith("/PlayViewUnite") }
            assertArrayEquals(bytes, rule.edit(bytes))
            assertEquals(info, observed)
        } finally {
            VideoTools.observer = null
        }
    }

    @Test
    fun wbiSignerMatchesDocumentedBilibiliVector() {
        val imgUrl = "https://i0.hdslb.com/bfs/wbi/7cd084941338484aae1ad9425b84077c.png"
        val subUrl = "https://i0.hdslb.com/bfs/wbi/4932caff0ff746eab6f01bf08b70ac45.png"
        val mixin = WbiSigner.mixinKey(imgUrl, subUrl)
        assertEquals("ea1db124af3c7062474693fa704f4ff8", mixin)

        val navJson = """{"code":0,"data":{"wbi_img":{"img_url":"$imgUrl","sub_url":"$subUrl"}}}"""
        assertEquals(mixin, WbiSigner.parseMixinKeyFromNav(navJson))

        val signed = WbiSigner.signQuery(
            params = mapOf("foo" to "114", "bar" to "514", "zab" to "1919810"),
            mixinKey = mixin!!,
            wtsSec = 1702204169L,
        )
        assertEquals("bar=514&foo=114&wts=1702204169&zab=1919810&w_rid=8f6f2b5b3d485fe1886cec6a0be8c5d4", signed)
    }

    @Test
    fun parsesPlayUrlOptionsSortedByQualityAndCodecWithBackupUrls() {
        val json = """
            {
              "code": 0,
              "data": {
                "timelength": 100000,
                "accept_quality": [127, 120, 80],
                "accept_description": ["8K 超高清", "4K 超清", "1080P 高清"],
                "dash": {
                  "duration": 100,
                  "video": [
                    {"id": 80, "codecid": 7, "bandwidth": 3000000, "width": 1920, "height": 1080, "frameRate": "30", "baseUrl": "https://v80.m4s", "backupUrl": ["https://v80b.m4s"]},
                    {"id": 127, "codecid": 13, "bandwidth": 18000000, "width": 7680, "height": 4320, "frameRate": "60", "baseUrl": "https://v127av1.m4s"},
                    {"id": 127, "codecid": 12, "bandwidth": 26000000, "width": 7680, "height": 4320, "frameRate": "60", "baseUrl": "https://v127hevc.m4s", "backupUrl": ["https://v127hevc2.m4s"]},
                    {"id": 120, "codecid": 12, "bandwidth": 10000000, "width": 3840, "height": 2160, "frameRate": "60", "baseUrl": "https://v120.m4s"}
                  ],
                  "audio": [
                    {"id": 30216, "bandwidth": 64000, "baseUrl": "https://a64.m4s"},
                    {"id": 30280, "bandwidth": 192000, "baseUrl": "https://a192.m4s", "backupUrl": ["https://a192b.m4s"]}
                  ]
                }
              }
            }
        """.trimIndent()

        val options = VideoToolsCodec.parsePlayUrlOptions(json).getOrThrow()
        assertEquals(4, options.size)
        assertEquals(127, options[0].qn)
        assertEquals(12, options[0].codecId)
        assertEquals("8K 超高清", options[0].description)
        assertEquals(listOf("https://v127hevc.m4s", "https://v127hevc2.m4s"), options[0].videoUrls)
        assertEquals(listOf("https://a192.m4s", "https://a192b.m4s"), options[0].audioUrls)
        assertEquals(127, options[1].qn)
        assertEquals(13, options[1].codecId)
        assertEquals(120, options[2].qn)
        assertEquals(80, options[3].qn)
    }

    @Test
    fun parsesAiSummarySuccessUnavailableAndErrorAndFormatsPlainText() {
        val okJson = """
            {
              "code": 0,
              "data": {
                "code": 0,
                "model_result": {
                  "summary": "本期视频介绍核心架构。",
                  "outline": [
                    {
                      "title": "背景与目标",
                      "timestamp": 12,
                      "part_outline": [
                        {"timestamp": 15, "content": "梳理现状"},
                        {"timestamp": 75, "content": "给出方案"}
                      ]
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val outcome = VideoToolsCodec.parseAiSummary(okJson)
        assertTrue(outcome is AiSummaryOutcome.Success)
        val res = (outcome as AiSummaryOutcome.Success).result
        assertEquals("本期视频介绍核心架构。", res.summary)
        assertEquals(1, res.sections.size)
        assertEquals(2, res.sections[0].parts.size)

        val formatted = VideoToolsCodec.formatAiSummaryText(res)
        assertTrue(formatted.contains("【内容摘要】"))
        assertTrue(formatted.contains("[00:12] 背景与目标"))
        assertTrue(formatted.contains("· [01:15] 给出方案"))

        val unavail = VideoToolsCodec.parseAiSummary("""{"code":0,"data":{"code":1}}""")
        assertTrue(unavail is AiSummaryOutcome.Unavailable)

        val err = VideoToolsCodec.parseAiSummary("""{"code":-403,"message":"访问权限不足"}""")
        assertTrue(err is AiSummaryOutcome.Error)
        assertTrue((err as AiSummaryOutcome.Error).message.contains("-403"))
    }

    private fun mossRule(suffix: String): Rule.Moss =
        videoTools.rules.filterIsInstance<Rule.Moss>().first { it.rpc.endsWith(suffix) }

    private fun withObserver(observer: VideoObserver, block: () -> Unit) {
        VideoTools.observer = observer
        try {
            block()
        } finally {
            VideoTools.observer = null
        }
    }

    private fun playInfo(videos: List<VideoStreamInfo>, audios: List<AudioStreamInfo>) = CapturedPlayInfo(
        aid = 1L,
        cid = 2L,
        selectedQuality = 0,
        selectedCodecId = 0,
        format = "",
        durationMs = 60_000L,
        selectedVideo = null,
        selectedAudio = null,
        videos = videos,
        audios = audios,
    )

    private fun video(qn: Int, vararg urls: String) = VideoStreamInfo(
        quality = qn,
        description = "",
        format = "",
        bandwidth = 1_000_000L,
        width = 1920,
        height = 1080,
        codecId = 12,
        frameRate = "30",
        sizeBytes = 0L,
        baseUrl = urls.first(),
        backupUrls = urls.drop(1),
    )

    @Test
    fun malformedNestedProtobufYieldsNullAndMossRulesPassBytesUntouched() {
        // The outer frame is valid; the nested VodInfo / Arc payload is a truncated varint that only fails on access.
        val bytes = ProtoMessage.build { reply ->
            reply.addMessage(Playerunite.PlayViewUniteReply.VOD_INFO, byteArrayOf(0x08, 0x80.toByte()))
        }
        val viewBytes = ProtoMessage.build { reply ->
            reply.addMessage(Viewunite.ViewReply.ARC, byteArrayOf(0x08, 0x80.toByte()))
        }
        assertNull(VideoToolsCodec.parsePlayViewUnite(bytes))
        assertNull(VideoToolsCodec.parseLegacyPlayView(bytes))
        assertNull(VideoToolsCodec.parseViewReply(viewBytes))

        var notified = false
        withObserver(object : VideoObserver {
            override fun onPlayView(info: CapturedPlayInfo) {
                notified = true
            }

            override fun onViewMeta(meta: CapturedVideoMeta) {
                notified = true
            }

            override fun onSeekBar(bar: Any, container: Any) = Unit
            override fun onProgress(step: Any) = Unit
        }) {
            assertArrayEquals(bytes, mossRule("/PlayViewUnite").edit(bytes))
            assertArrayEquals(bytes, mossRule("/PlayView").edit(bytes))
            assertArrayEquals(viewBytes, mossRule("/View").edit(viewBytes))
        }
        assertFalse(notified)
    }

    @Test
    fun throwingObserverNeverFailsMossRule() {
        val bytes = ProtoMessage.build { reply ->
            reply.addMessage(
                Playerunite.PlayViewUniteReply.VOD_INFO,
                ProtoMessage.build { vod ->
                    vod.addMessage(
                        Playerunite.VodInfo.DASH_AUDIO,
                        ProtoMessage.build { audio ->
                            audio.setVarint(Playerunite.DashItem.ID, 30280L)
                            audio.setString(Playerunite.DashItem.BASE_URL, "https://cdn.example/a.m4s")
                        },
                    )
                },
            )
        }
        withObserver(object : VideoObserver {
            override fun onPlayView(info: CapturedPlayInfo): Unit = error("observer bug")
            override fun onViewMeta(meta: CapturedVideoMeta) = Unit
            override fun onSeekBar(bar: Any, container: Any) = Unit
            override fun onProgress(step: Any) = Unit
        }) {
            assertArrayEquals(bytes, mossRule("/PlayViewUnite").edit(bytes))
        }
    }

    @Test
    fun legacyPlayViewBindsRequestAidCidAndIgnoresField6Event() {
        val request = ProtoMessage.build { req ->
            req.setVarint(Playerunite.VideoVod.AID, 170001L)
            req.setVarint(Playerunite.VideoVod.CID, 279786L)
        }
        val bytes = ProtoMessage.build { reply ->
            reply.addMessage(
                Playerunite.PlayViewUniteReply.VOD_INFO,
                ProtoMessage.build { vod ->
                    vod.setVarint(Playerunite.VodInfo.TIMELENGTH, 90_000L)
                    vod.addMessage(
                        Playerunite.VodInfo.DASH_AUDIO,
                        ProtoMessage.build { audio ->
                            audio.setVarint(Playerunite.DashItem.ID, 30280L)
                            audio.setString(Playerunite.DashItem.BASE_URL, "https://cdn.example/a.m4s")
                        },
                    )
                },
            )
            reply.addMessage(
                Playerunite.PlayViewUniteReply.PLAY_ARC,
                ProtoMessage.build { event ->
                    event.setVarint(Playerunite.PlayArc.AID, 999L)
                    event.setVarint(Playerunite.PlayArc.CID, 888L)
                },
            )
        }
        val legacy = VideoToolsCodec.parseLegacyPlayView(bytes)!!
        assertEquals(0L, legacy.aid)
        assertEquals(0L, legacy.cid)
        assertEquals(90_000L, legacy.durationMs)
        assertEquals(999L, VideoToolsCodec.parsePlayViewUnite(bytes)?.aid)

        val config = Config(listOf(videoTools)).apply { reload(flags(mapOf(Features.VIDEO_TOOLS to true))) }
        val router = Router(listOf(videoTools), config, RecordingLogger())
        var observed: CapturedPlayInfo? = null
        withObserver(object : VideoObserver {
            override fun onPlayView(info: CapturedPlayInfo) {
                observed = info
            }

            override fun onViewMeta(meta: CapturedVideoMeta) = Unit
            override fun onSeekBar(bar: Any, container: Any) = Unit
            override fun onProgress(step: Any) = Unit
        }) {
            val call = router.prepareMoss("${Playerunite.PLAYURL_SERVICE}/PlayView", request)!!
            assertArrayEquals(request, call.request)
            assertArrayEquals(bytes, call.reply(bytes))
        }
        assertEquals(170001L, observed?.aid)
        assertEquals(279786L, observed?.cid)
        assertEquals(90_000L, observed?.durationMs)

        // Malformed request bytes sit out without disabling the feature.
        assertNull(VideoToolsCodec.parseLegacyPlayViewPage(byteArrayOf(0x08, 0x80.toByte())))
    }

    @Test
    fun wbiSignerKeepsTildeUnescapedLikeEncodeUriComponent() {
        val signed = WbiSigner.signQuery(mapOf("q" to "a~b c"), "ea1db124af3c7062474693fa704f4ff8", 1702204169L)
        assertTrue(signed, signed.startsWith("q=a~b%20c&wts=1702204169&w_rid="))
        assertTrue(WbiSigner.isSignatureRejected("""{"code":-352,"message":"风控校验失败"}"""))
        assertTrue(WbiSigner.isSignatureRejected("""{"code":-403,"message":"访问权限不足"}"""))
        assertFalse(WbiSigner.isSignatureRejected("""{"code":0,"message":"-403"}"""))
        assertFalse(WbiSigner.isSignatureRejected("not json"))
    }

    @Test
    fun unknownHigherQnSortsAboveKnownTopTier() {
        val json = """
            {"code":0,"data":{"dash":{"duration":10,
              "video":[
                {"id":16,"codecid":7,"bandwidth":300000,"baseUrl":"https://v16.m4s"},
                {"id":127,"codecid":12,"bandwidth":26000000,"baseUrl":"https://v127.m4s"},
                {"id":129,"codecid":12,"bandwidth":18000000,"baseUrl":"https://v129.m4s"},
                {"id":130,"codecid":12,"bandwidth":40000000,"baseUrl":"https://v130.m4s"},
                {"id":100,"codecid":7,"bandwidth":2000000,"baseUrl":"https://v100.m4s"}
              ],
              "audio":[{"id":30280,"bandwidth":192000,"baseUrl":"https://a.m4s"}]}}}
        """.trimIndent()
        val qns = VideoToolsCodec.parsePlayUrlOptions(json).getOrThrow().map { it.qn }
        assertEquals(listOf(130, 127, 129, 100, 16), qns)
    }

    @Test
    fun capturedOptionsDropExpiredDeadlineUrls() {
        val now = 1_000_000L
        val play = playInfo(
            videos = listOf(
                video(80, "https://v80.m4s?deadline=${now - 10}", "https://v80b.m4s?x=1&deadline=${now + 3600}"),
                video(64, "https://v64.m4s?deadline=${now + 3}"),
                video(32, "https://v32.m4s"),
            ),
            audios = listOf(
                AudioStreamInfo(30280, 192_000L, 0, 0L, "https://a192.m4s?deadline=$now"),
                AudioStreamInfo(30216, 64_000L, 0, 0L, "https://a64.m4s?deadline=${now + 3600}"),
            ),
        )
        val opts = VideoToolsCodec.optionsFromCaptured(play, nowSec = now)
        assertEquals(listOf(80, 32), opts.map { it.qn })
        assertEquals(listOf("https://v80b.m4s?x=1&deadline=${now + 3600}"), opts[0].videoUrls)
        assertEquals(listOf("https://a64.m4s?deadline=${now + 3600}"), opts[0].audioUrls)
    }

    @Test
    fun capturedOptionsNeverFallBackToNonAacAudio() {
        val play = playInfo(
            videos = listOf(video(80, "https://v80.m4s")),
            audios = listOf(
                AudioStreamInfo(30251, 1_400_000L, 0, 0L, "https://flac.m4s"),
                AudioStreamInfo(30250, 640_000L, 0, 0L, "https://dolby.m4s"),
                AudioStreamInfo(30280, 448_000L, 6, 0L, "https://eac3.m4s"),
            ),
        )
        val opt = VideoToolsCodec.optionsFromCaptured(play).single()
        assertTrue(opt.audioUrls.isEmpty())
        assertEquals(DownloadAudioState.UNSUPPORTED_FORMAT, opt.audioState)
        assertEquals("无兼容 AAC 音轨（仅视频）", opt.audioLabel)
        assertEquals(0L, opt.audioBandwidth)
        assertTrue(VideoToolsCodec.formatDownloadAudioHint(opt, "Download/BiliEnhancer/").contains("无声音"))
        assertTrue(VideoToolsCodec.formatDownloadAudioHint(opt, "Download/BiliEnhancer/").contains("格式"))

        val silentPlay = playInfo(videos = listOf(video(80, "https://v80.m4s")), audios = emptyList())
        val silentOpt = VideoToolsCodec.optionsFromCaptured(silentPlay).single()
        assertEquals(DownloadAudioState.NO_AUDIO, silentOpt.audioState)
        assertEquals("无音轨", silentOpt.audioLabel)
        val silentHint = VideoToolsCodec.formatDownloadAudioHint(silentOpt, "Download/BiliEnhancer/")
        assertTrue(silentHint.contains("无独立音轨"))
        assertTrue(silentHint.contains("无声音"))
    }

    @Test
    fun playUrlOptionsDistinguishNoAudioFromUnsupportedDolbyOrFlacAudio() {
        val dolbyOnlyJson = """
            {"code":0,"data":{"dash":{"duration":60,
              "video":[{"id":80,"codecid":12,"bandwidth":3000000,"baseUrl":"https://v80.m4s"}],
              "audio":[],
              "dolby":{"type":2,"audio":[{"id":30250,"bandwidth":640000,"baseUrl":"https://dolby.m4s"}]}}}}
        """.trimIndent()
        val dolbyOpt = VideoToolsCodec.parsePlayUrlOptions(dolbyOnlyJson).getOrThrow().single()
        assertTrue(dolbyOpt.audioUrls.isEmpty())
        assertEquals(DownloadAudioState.UNSUPPORTED_FORMAT, dolbyOpt.audioState)
        assertEquals("无兼容 AAC 音轨（仅视频）", dolbyOpt.audioLabel)

        val flacOnlyJson = """
            {"code":0,"data":{"dash":{"duration":60,
              "video":[{"id":80,"codecid":12,"bandwidth":3000000,"baseUrl":"https://v80.m4s"}],
              "flac":{"display":true,"audio":{"id":30251,"bandwidth":1400000,"baseUrl":"https://flac.m4s"}}}}}
        """.trimIndent()
        val flacOpt = VideoToolsCodec.parsePlayUrlOptions(flacOnlyJson).getOrThrow().single()
        assertEquals(DownloadAudioState.UNSUPPORTED_FORMAT, flacOpt.audioState)

        val noAudioJson = """
            {"code":0,"data":{"dash":{"duration":60,
              "video":[{"id":80,"codecid":12,"bandwidth":3000000,"baseUrl":"https://v80.m4s"}],
              "audio":[]}}}
        """.trimIndent()
        val noAudioOpt = VideoToolsCodec.parsePlayUrlOptions(noAudioJson).getOrThrow().single()
        assertEquals(DownloadAudioState.NO_AUDIO, noAudioOpt.audioState)
        assertEquals("无音轨", noAudioOpt.audioLabel)
    }

    @Test
    fun multiPartMetaAndFileNamesCarryPartNumberAndTitleWithinFilesystemLimits() {
        val webJson = """
            {"code":0,"data":{
              "aid":170001,"cid":101,"bvid":"BV1xx411c7mD","title":"系列教程","pic":"http://i0.hdslb.com/a.jpg",
              "owner":{"mid":99},
              "pages":[
                {"cid":101,"page":1,"part":"第一章：准备"},
                {"cid":202,"page":2,"part":"第二章/实战?"}
              ]}}
        """.trimIndent()
        val webMeta = VideoToolsCodec.parseWebViewMeta(webJson)!!
        assertEquals(2, webMeta.parts.size)
        val part2 = webMeta.multiPartFor(202L)!!
        assertEquals(2, part2.page)
        assertEquals("第二章/实战?", part2.part)
        assertEquals("P2 · 第二章/实战?", VideoToolsCodec.formatPartLabel(part2.page, part2.part))

        // ViewReply protobuf also parses ViewUgcAny.pages; single-part videos return null from multiPartFor.
        val realSingle = VideoToolsCodec.parseViewReply(fixture("moss/bilibili.app.viewunite.v1.View_View/plain-1.bin"))!!
        assertEquals(1, realSingle.parts.size)
        assertNull(realSingle.multiPartFor(realSingle.cid))

        val multiProto = ProtoMessage.build { reply ->
            reply.addMessage(Viewunite.ViewReply.ARC, ProtoMessage.build { arc ->
                arc.setVarint(Viewunite.Arc.AID, 170001L)
                arc.setVarint(Viewunite.Arc.CID, 101L)
                arc.setString(Viewunite.Arc.BVID, "BV1xx411c7mD")
                arc.setString(Viewunite.Arc.TITLE, "多P合集")
            })
            reply.addMessage(Viewunite.ViewReply.SUPPLEMENT, ProtoMessage.build { any ->
                any.setString(Playerunite.AnyMessage.TYPE_URL, "type.googleapis.com/bilibili.app.viewunite.ugcanymodel.ViewUgcAny")
                any.addMessage(Playerunite.AnyMessage.VALUE, ProtoMessage.build { ugc ->
                    ugc.addMessage(5, ProtoMessage.build { p -> p.setVarint(1, 101L); p.setString(2, "上集") })
                    ugc.addMessage(5, ProtoMessage.build { p -> p.setVarint(1, 202L); p.setString(2, "下集") })
                })
            })
        }
        val protoMeta = VideoToolsCodec.parseViewReply(multiProto)!!
        assertEquals(VideoPartInfo(202L, 2, "下集"), protoMeta.multiPartFor(202L))

        // Single-part names stay identical; multi-part names include part number and sanitized part title.
        assertEquals(
            "系列教程_BV1xx411c7mD_1080P_HEVC.mp4",
            VideoToolsCodec.buildExportFileName("系列教程", "BV1xx411c7mD", 80, 12),
        )
        assertEquals(
            "系列教程_P2_第二章_实战_BV1xx411c7mD_1080P_HEVC.mp4",
            VideoToolsCodec.buildExportFileName("系列教程", "BV1xx411c7mD", 80, 12, part2.page, part2.part),
        )
        assertEquals(
            "系列教程_P2_BV1xx411c7mD_1080P_HEVC.mp4",
            VideoToolsCodec.buildExportFileName("系列教程", "BV1xx411c7mD", 80, 12, 2, ""),
        )
        // Very long CJK/emoji title + part title stays valid and well under Android's 255-byte filename limit.
        val longName = VideoToolsCodec.buildExportFileName(
            title = "很长的中文标题".repeat(20) + "😀".repeat(20),
            bvid = "BV1xx411c7mD",
            qn = 127,
            codecId = 12,
            partNumber = 123,
            partTitle = "超长分P名称/非法:字符?".repeat(15),
        )
        assertTrue(longName.endsWith("_BV1xx411c7mD_8K_HEVC.mp4"))
        assertTrue(longName.contains("_P123_"))
        assertFalse(longName.any { it in "\\/:*?\"<>|" })
        assertTrue("UTF-8 bytes=${longName.toByteArray().size}", longName.toByteArray(Charsets.UTF_8).size <= 200)
    }

    @Test
    fun mp4MuxSupportFollowsOfficialAndroidSdkThresholds() {
        fun opt(qn: Int, codecId: Int) = DownloadOption(
            qn = qn,
            description = VideoToolsCodec.qualityLabel(qn),
            codecId = codecId,
            width = 1920,
            height = 1080,
            bandwidth = 1_000_000L,
            frameRate = "30",
            sizeBytes = 0L,
            videoUrls = listOf("https://v.m4s"),
            audioUrls = emptyList(),
            audioLabel = "无音轨",
            audioBandwidth = 0L,
        )
        // AVC & HEVC are supported across all module-supported Android versions (API 28+).
        assertNull(VideoToolsCodec.mp4MuxUnsupportedReason(opt(80, 7), sdkInt = 28))
        assertNull(VideoToolsCodec.mp4MuxUnsupportedReason(opt(120, 12), sdkInt = 28))
        // MediaMuxer takes Dolby Vision from API 33 (Android 13). Before that it may still take the stream as HEVC.
        assertNull(VideoToolsCodec.mp4MuxUnsupportedReason(opt(126, 12), sdkInt = 32))
        assertNotNull(VideoToolsCodec.mp4MuxWarning(opt(126, 12), sdkInt = 32))
        assertNull(VideoToolsCodec.mp4MuxWarning(opt(126, 12), sdkInt = 33))
        // AV1 MP4 muxing requires API 34 (Android 14).
        assertNotNull(VideoToolsCodec.mp4MuxUnsupportedReason(opt(80, 13), sdkInt = 33))
        assertNull(VideoToolsCodec.mp4MuxUnsupportedReason(opt(80, 13), sdkInt = 34))
        // Dolby Vision + AV1 on API 33 is still rejected because AV1 requires API 34.
        assertTrue(VideoToolsCodec.mp4MuxUnsupportedReason(opt(126, 13), sdkInt = 33)!!.contains("AV1"))
    }

    @Test
    fun normalizesCoverUrlsSanitizesFileNamesAndExtractsIds() {
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/abc.jpg",
            VideoToolsCodec.normalizeCoverUrl("http://i0.hdslb.com/bfs/archive/abc.jpg@640w_400h.webp"),
        )
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/abc.png",
            VideoToolsCodec.normalizeCoverUrl("//i0.hdslb.com/bfs/archive/abc.png"),
        )
        assertEquals("png", VideoToolsCodec.coverExtension("https://i0.hdslb.com/bfs/archive/abc.png?x=1"))
        assertEquals("image/png", VideoToolsCodec.coverMime("png"))

        assertEquals(
            "Hello_World_BV1xx411c7mD_8K_HEVC.mp4",
            VideoToolsCodec.buildExportFileName("Hello/World:?", "BV1xx411c7mD", 127, 12),
        )
        assertEquals("BV1xx411c7mD", VideoToolsCodec.extractBvidFromText("https://www.bilibili.com/video/BV1xx411c7mD?p=1"))
        assertEquals(170001L, VideoToolsCodec.extractAidFromUri("bilibili://video/av170001"))
        assertNull(VideoToolsCodec.extractBvidFromText("no id here"))
        assertEquals("1:01:05", VideoToolsCodec.formatTimestamp(3665))
    }

    @Test
    fun applyLiveSelectionOverridesInitial480pWithActualPlayingStream() {
        val v480 = VideoStreamInfo(
            quality = 32,
            description = "480P 标清",
            format = "flv480",
            bandwidth = 287_000L,
            width = 852,
            height = 480,
            codecId = 12,
            frameRate = "25",
            sizeBytes = 0L,
            baseUrl = "https://cdn-a.example/upgcxcode/137649199-1-100023.m4s?e=1",
            audioId = 30216,
        )
        val v1080Hevc = VideoStreamInfo(
            quality = 80,
            description = "1080P 高清",
            format = "hdflv2",
            bandwidth = 749_000L,
            width = 1920,
            height = 1080,
            codecId = 12,
            frameRate = "25",
            sizeBytes = 0L,
            baseUrl = "https://cdn-a.example/upgcxcode/137649199-1-100026.m4s?e=1",
            audioId = 30280,
        )
        val v1080Av1 = VideoStreamInfo(
            quality = 80,
            description = "1080P 高清",
            format = "hdflv2",
            bandwidth = 603_000L,
            width = 1920,
            height = 1080,
            codecId = 13,
            frameRate = "25",
            sizeBytes = 0L,
            baseUrl = "https://cdn-a.example/upgcxcode/137649199-1-100028.m4s?e=1",
            audioId = 30280,
        )
        val a64 = AudioStreamInfo(30216, 43_000L, 1, 0L, "https://cdn-a.example/137649199-1-30216.m4s?e=1", label = "64K AAC")
        val a192 = AudioStreamInfo(30280, 203_000L, 1, 0L, "https://cdn-a.example/137649199-1-30280.m4s?e=1", label = "192K AAC")
        val initial = CapturedPlayInfo(
            aid = 80433022L,
            cid = 137649199L,
            selectedQuality = 32,
            selectedCodecId = 12,
            format = "flv480",
            durationMs = 212_000L,
            selectedVideo = v480,
            selectedAudio = a64,
            videos = listOf(v1080Hevc, v1080Av1, v480),
            audios = listOf(a64, a192),
        )

        // Matches exact codec (AV1) via stream filename even when CDN host/query differs, plus live audio ID.
        val liveByUrl = VideoToolsCodec.applyLiveSelection(
            play = initial,
            liveQuality = 80,
            liveAudioId = 30280,
            liveVideoUrl = "https://cdn-mirror.example/other/137649199-1-100028.m4s?token=abc",
            liveAudioUrl = "https://cdn-mirror.example/other/137649199-1-30280.m4s?token=abc",
        )
        assertEquals(80, liveByUrl.selectedQuality)
        assertEquals(13, liveByUrl.selectedCodecId)
        assertEquals("hdflv2", liveByUrl.format)
        assertEquals(v1080Av1, liveByUrl.selectedVideo)
        assertEquals(a192, liveByUrl.selectedAudio)

        // Without a live URL, live QN still selects 1080P preferring the captured codec (HEVC) and its audioId.
        val liveByQn = VideoToolsCodec.applyLiveSelection(play = initial, liveQuality = 80)
        assertEquals(80, liveByQn.selectedQuality)
        assertEquals(12, liveByQn.selectedCodecId)
        assertEquals(v1080Hevc, liveByQn.selectedVideo)
        assertEquals(a192, liveByQn.selectedAudio)

        // If the live QN isn't in the captured stream list, clear stale 480P metrics instead of misreporting them.
        val liveMissing = VideoToolsCodec.applyLiveSelection(play = initial, liveQuality = 112)
        assertEquals(112, liveMissing.selectedQuality)
        assertEquals(0, liveMissing.selectedCodecId)
        assertEquals("", liveMissing.format)
        assertNull(liveMissing.selectedVideo)
    }
}
