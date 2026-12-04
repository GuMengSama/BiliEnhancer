package io.github.bilipure.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val UNSUPPORT_SCENE = 4
private const val DISABLED = 2
private const val EXTRA_CONTENT = 3
private const val OTHER_KEY = 3L
private const val BASE_IMAGE = 1
private const val BASE_TITLE = 2
private const val BASE_OPTION = 5
private const val NOT_BACKGROUND = 22L

class BackgroundPlayTest {
    private val playViewDir = "bilibili.app.playerunite.v1.Player_PlayViewUnite"
    private val halfChannelsDir = "bilibili.app.playerunite.v1.Player_PlayHalfChannels"

    private fun fixture(dir: String, name: String): ByteArray =
        checkNotNull(RecordingLogger::class.java.classLoader?.getResourceAsStream("moss/$dir/$name")) { "no fixture $dir/$name" }
            .use { it.readBytes() }

    private fun route(method: String) = "${Playerunite.SERVICE}/$method"

    private fun edit(method: String): (ByteArray) -> ByteArray =
        backgroundPlay.rules.filterIsInstance<Rule.Moss>().single { it.rpc == route(method) }.edit

    private val playView = edit("PlayViewUnite")
    private val halfChannels = edit("PlayHalfChannels")

    private fun arcConfs(reply: ByteArray): List<ProtoMessage> =
        ProtoMessage.parse(reply).message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF)!!.messages(Playerunite.PlayArcConf.ARC_CONFS)

    private fun key(entry: ProtoMessage) = entry.varint(Playerunite.ArcConfsEntry.KEY)

    private fun supported() = proto { varint(Playerunite.ArcConf.IS_SUPPORT, 1) }

    private fun entry(key: Long, conf: ByteArray) = proto {
        varint(Playerunite.ArcConfsEntry.KEY, key)
        message(Playerunite.ArcConfsEntry.VALUE, conf)
    }

    private fun assertBackgroundPlayIsPlainlySupported(reply: ByteArray) {
        val background = arcConfs(reply).filter { key(it) == Playerunite.ConfType.BACKGROUNDPLAY }
        assertEquals(1, background.size)
        assertArrayEquals(supported(), background.single().message(Playerunite.ArcConfsEntry.VALUE)!!.toByteArray())
    }

    private fun others(reply: ByteArray): List<ByteArray> =
        arcConfs(reply).filter { key(it) != Playerunite.ConfType.BACKGROUNDPLAY }.map { it.toByteArray() }

    @Test
    fun isOnByDefaultInTheMiscCategoryAndRoutesBothPlayerReplies() {
        assertSame(backgroundPlay, Features.byKey(Features.BACKGROUND_PLAY))
        assertEquals("background_play", backgroundPlay.key)
        assertEquals(Category.MISC, backgroundPlay.category)
        assertTrue(backgroundPlay.defaultOn)
        assertEquals(
            listOf(route("PlayViewUnite"), route("PlayHalfChannels")),
            backgroundPlay.rules.filterIsInstance<Rule.Moss>().map { it.rpc },
        )
    }

    @Test
    fun theCopyrightRestrictedReplyEndsWithOneSupportedBackgroundEntryAndEveryOtherEntryUntouched() {
        val before = fixture(playViewDir, "copyright.bin")
        val original = arcConfs(before).first { key(it) == Playerunite.ConfType.BACKGROUNDPLAY }
        assertEquals(1L, original.message(Playerunite.ArcConfsEntry.VALUE)!!.varint(DISABLED))
        assertEquals(190006L, original.message(Playerunite.ArcConfsEntry.VALUE)!!.message(EXTRA_CONTENT)!!.varint(2))

        val after = playView(before)

        assertBackgroundPlayIsPlainlySupported(after)
        assertEquals(others(before).size, others(after).size)
        others(before).zip(others(after)).forEachIndexed { index, (e, a) -> assertArrayEquals("entry $index", e, a) }
        val conf = arcConfs(after).single { key(it) == Playerunite.ConfType.BACKGROUNDPLAY }.message(Playerunite.ArcConfsEntry.VALUE)!!
        assertFalse(conf.has(DISABLED))
        assertFalse(conf.has(EXTRA_CONTENT))
        assertFalse(conf.has(UNSUPPORT_SCENE))
    }

    @Test
    fun theNormalReplyStillHasExactlyOneSupportedBackgroundEntryAndTheRestUntouched() {
        val before = fixture(playViewDir, "plain.bin")

        val after = playView(before)

        assertBackgroundPlayIsPlainlySupported(after)
        assertEquals(others(before).size, others(after).size)
        others(before).zip(others(after)).forEachIndexed { index, (e, a) -> assertArrayEquals("entry $index", e, a) }
    }

    @Test
    fun aReplyWithoutPlayArcConfComesBackAsTheSameArray() {
        val empty = ByteArray(0)
        assertSame(empty, playView(empty))
        val other = proto { varint(1, 1); message(3) { varint(1, 1) } }
        assertSame(other, playView(other))
    }

    @Test
    fun aPlayArcConfWithNoBackgroundEntryGainsOne() {
        val keep = entry(OTHER_KEY, proto { varint(Playerunite.ArcConf.IS_SUPPORT, 1) })
        val before = proto {
            varint(1, 5)
            message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF) { message(Playerunite.PlayArcConf.ARC_CONFS, keep) }
        }

        val after = playView(before)

        assertBackgroundPlayIsPlainlySupported(after)
        assertArrayEquals(keep, others(after).single())
        assertEquals(5L, ProtoMessage.parse(after).varint(1))

        val emptyConf = proto { message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF, ByteArray(0)) }
        assertBackgroundPlayIsPlainlySupported(playView(emptyConf))
    }

    @Test
    fun everyBackgroundEntryIsReplacedNotJustTheFirst() {
        val before = proto {
            message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF) {
                message(Playerunite.PlayArcConf.ARC_CONFS, entry(Playerunite.ConfType.BACKGROUNDPLAY, proto { varint(DISABLED, 1) }))
                message(Playerunite.PlayArcConf.ARC_CONFS, entry(OTHER_KEY, supported()))
                message(Playerunite.PlayArcConf.ARC_CONFS, entry(Playerunite.ConfType.BACKGROUNDPLAY, proto { varint(DISABLED, 1) }))
            }
        }
        val after = playView(before)
        assertBackgroundPlayIsPlainlySupported(after)
        assertEquals(1, others(after).size)
    }

    private fun rows(reply: ByteArray): List<ProtoMessage> =
        ProtoMessage.parse(reply).messages(Playerunite.PlayHalfChannelsReply.GROUPS)
            .flatMap { it.messages(Playerunite.SettingGroup.ITEMS) }

    private fun type(row: ProtoMessage) = row.message(Playerunite.SettingItem.BASE)?.varint(Playerunite.SettingBase.TYPE)

    private fun backgroundRow(reply: ByteArray) = rows(reply).single { type(it) == Playerunite.SettingType.BACKGROUND_PLAY }

    @Test
    fun theRestrictedBackgroundRowBecomesAPlainSwitchAndNothingElseChanges() {
        val before = fixture(halfChannelsDir, "copyright.bin")
        val row = backgroundRow(before)
        assertEquals(2L, row.varint(Playerunite.SettingItem.STYLE))
        assertTrue(row.has(Playerunite.SettingItem.MORE))
        assertTrue(row.message(Playerunite.SettingItem.BASE)!!.has(Playerunite.SettingBase.CONTROL))

        val after = halfChannels(before)

        val fixed = backgroundRow(after)
        assertEquals(Playerunite.SettingItemStyle.SWITCH, fixed.varint(Playerunite.SettingItem.STYLE))
        assertFalse(fixed.has(Playerunite.SettingItem.MORE))
        val oldBase = row.message(Playerunite.SettingItem.BASE)!!
        val base = fixed.message(Playerunite.SettingItem.BASE)!!
        assertFalse(base.has(Playerunite.SettingBase.CONTROL))
        assertEquals(oldBase.string(BASE_IMAGE), base.string(BASE_IMAGE))
        assertEquals("后台听视频", base.string(BASE_TITLE))
        assertEquals(oldBase.string(BASE_TITLE), base.string(BASE_TITLE))
        assertEquals(Playerunite.SettingType.BACKGROUND_PLAY, base.varint(Playerunite.SettingBase.TYPE))
        assertArrayEquals(
            oldBase.messages(BASE_OPTION).single().toByteArray(),
            base.messages(BASE_OPTION).single().toByteArray(),
        )
        val untouchedBefore = rows(before).filter { type(it) != Playerunite.SettingType.BACKGROUND_PLAY }.map { it.toByteArray() }
        val untouchedAfter = rows(after).filter { type(it) != Playerunite.SettingType.BACKGROUND_PLAY }.map { it.toByteArray() }
        assertEquals(untouchedBefore.size, untouchedAfter.size)
        untouchedBefore.zip(untouchedAfter).forEachIndexed { index, (e, a) -> assertArrayEquals("row $index", e, a) }
        assertEquals(
            ProtoMessage.parse(before).messages(Playerunite.PlayHalfChannelsReply.GROUPS).map { it.messages(Playerunite.SettingGroup.ITEMS).size },
            ProtoMessage.parse(after).messages(Playerunite.PlayHalfChannelsReply.GROUPS).map { it.messages(Playerunite.SettingGroup.ITEMS).size },
        )
    }

    @Test
    fun theOtherRestrictedRowsKeepTheirCopyrightMark() {
        val after = halfChannels(fixture(halfChannelsDir, "copyright.bin"))
        val disabled = rows(after).filter { it.message(Playerunite.SettingItem.BASE)!!.has(Playerunite.SettingBase.CONTROL) }
        assertEquals(listOf(4L, NOT_BACKGROUND), disabled.map(::type))
    }

    @Test
    fun theNormalHalfChannelsReplyComesBackAsTheSameArray() {
        val plain = fixture(halfChannelsDir, "plain.bin")
        assertSame(plain, halfChannels(plain))
        val empty = ByteArray(0)
        assertSame(empty, halfChannels(empty))
    }

    @Test
    fun aRowWithoutABaseOrOfAnotherTypeIsLeftAlone() {
        val reply = proto {
            message(Playerunite.PlayHalfChannelsReply.GROUPS) {
                message(Playerunite.SettingGroup.ITEMS) { varint(Playerunite.SettingItem.STYLE, 2) }
                message(Playerunite.SettingGroup.ITEMS) {
                    message(Playerunite.SettingItem.BASE) { varint(Playerunite.SettingBase.TYPE, 4); message(Playerunite.SettingBase.CONTROL) { varint(1, 1) } }
                    varint(Playerunite.SettingItem.STYLE, 2)
                    message(Playerunite.SettingItem.MORE) { string(2, "版权受限") }
                }
            }
        }
        assertSame(reply, halfChannels(reply))
    }

    @Test
    fun aRestrictedRowIsFixedInEveryGroupItAppearsIn() {
        val restricted = proto {
            message(Playerunite.SettingItem.BASE) {
                varint(Playerunite.SettingBase.TYPE, Playerunite.SettingType.BACKGROUND_PLAY)
                message(Playerunite.SettingBase.CONTROL) { varint(1, 1) }
            }
            varint(Playerunite.SettingItem.STYLE, 2)
            message(Playerunite.SettingItem.MORE) { string(2, "版权受限") }
        }
        val reply = proto {
            repeat(2) { message(Playerunite.PlayHalfChannelsReply.GROUPS) { message(Playerunite.SettingGroup.ITEMS, restricted) } }
        }

        val after = halfChannels(reply)

        val fixed = rows(after)
        assertEquals(2, fixed.size)
        for (row in fixed) {
            assertEquals(Playerunite.SettingItemStyle.SWITCH, row.varint(Playerunite.SettingItem.STYLE))
            assertFalse(row.has(Playerunite.SettingItem.MORE))
            assertFalse(row.message(Playerunite.SettingItem.BASE)!!.has(Playerunite.SettingBase.CONTROL))
        }
    }

    private fun router(enabled: Boolean): Router {
        val config = Config(listOf(backgroundPlay))
        config.reload(flags(Features.BACKGROUND_PLAY to enabled))
        return Router(listOf(backgroundPlay), config, RecordingLogger())
    }

    private fun status(router: Router) = router.featureStatuses(installedPoints()).first { it.key == Features.BACKGROUND_PLAY }.status

    @Test
    fun theRouterEditsAnEnabledFeaturesRepliesAndCountsTheHits() {
        val router = router(enabled = true)
        assertTrue(router.mossWanted(route("PlayViewUnite")))
        assertTrue(router.mossWanted(route("PlayHalfChannels")))

        val view = router.applyMoss(route("PlayViewUnite"), fixture(playViewDir, "copyright.bin"))
        val channels = router.applyMoss(route("PlayHalfChannels"), fixture(halfChannelsDir, "copyright.bin"))

        assertBackgroundPlayIsPlainlySupported(view)
        assertEquals(Playerunite.SettingItemStyle.SWITCH, backgroundRow(channels).varint(Playerunite.SettingItem.STYLE))
        assertEquals(HookStatus.Active(2), status(router))
    }

    @Test
    fun theRouterLeavesTheRepliesAloneWhenTheFeatureIsOff() {
        val router = router(enabled = false)
        val view = fixture(playViewDir, "copyright.bin")
        val channels = fixture(halfChannelsDir, "copyright.bin")

        assertSame(view, router.applyMoss(route("PlayViewUnite"), view))
        assertSame(channels, router.applyMoss(route("PlayHalfChannels"), channels))
        assertEquals(HookStatus.Off, status(router))
    }
}
