package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val UNSUPPORT_SCENE = 4
private const val DISABLED = 2
private const val EXTRA_CONTENT = 3
private const val EXTRA_CODE = 2
private const val BASE_IMAGE = 1
private const val BASE_TITLE = 2
private const val BASE_OPTION = 5
private const val VERTICAL = 4L
private const val OTHER_KEY = 3L

class SmallWindowTest : PlayeruniteTest() {
    private val playView = edit(smallWindow, "PlayViewUnite")
    private val halfChannels = edit(smallWindow, "PlayHalfChannels")

    private fun assertSmallWindowIsPlainlySupported(reply: ByteArray) {
        val small = arcConfs(reply).filter { key(it) == Playerunite.ConfType.SMALLWINDOW }
        assertEquals(1, small.size)
        assertArrayEquals(supported(), small.single().message(Playerunite.ArcConfsEntry.VALUE)!!.toByteArray())
    }

    private fun others(reply: ByteArray): List<ByteArray> =
        arcConfs(reply).filter { key(it) != Playerunite.ConfType.SMALLWINDOW }.map { it.toByteArray() }

    private fun assertRestricted(reply: ByteArray, type: Long, code: Long) {
        val conf = arcConf(reply, type)
        assertEquals(1L, conf.varint(DISABLED))
        assertEquals(code, conf.message(EXTRA_CONTENT)!!.varint(EXTRA_CODE))
    }

    @Test
    fun isOffByDefaultInTheMiscCategoryAndRoutesBothPlayerReplies() {
        assertSame(smallWindow, Features.byKey(Features.SMALL_WINDOW))
        assertTrue(Features.all.indexOf(smallWindow) > Features.all.indexOf(backgroundPlay))
        assertEquals("small_window", smallWindow.key)
        assertEquals("解锁小窗播放", smallWindow.title)
        assertEquals(Category.PLAYER, smallWindow.category)
        assertFalse(smallWindow.defaultOn)
        assertEquals(
            listOf(route("PlayViewUnite"), route("PlayHalfChannels")),
            smallWindow.rules.filterIsInstance<Rule.Moss>().map { it.rpc },
        )
    }

    @Test
    fun theCopyrightRestrictedReplyEndsWithOneSupportedSmallWindowEntryAndEveryOtherEntryUntouched() {
        val before = fixture(playViewDir, "copyright.bin")
        val original = arcConf(before, Playerunite.ConfType.SMALLWINDOW)
        assertEquals(1L, original.varint(DISABLED))
        assertEquals(190012L, original.message(EXTRA_CONTENT)!!.varint(EXTRA_CODE))
        assertTrue(original.has(UNSUPPORT_SCENE))

        val after = playView(before)

        assertSmallWindowIsPlainlySupported(after)
        val conf = arcConf(after, Playerunite.ConfType.SMALLWINDOW)
        assertFalse(conf.has(DISABLED))
        assertFalse(conf.has(EXTRA_CONTENT))
        assertFalse(conf.has(UNSUPPORT_SCENE))
        assertEquals(others(before).size, others(after).size)
        others(before).zip(others(after)).forEachIndexed { index, (e, a) -> assertArrayEquals("entry $index", e, a) }
        assertRestricted(after, Playerunite.ConfType.BACKGROUNDPLAY, 190006L)
        assertRestricted(after, Playerunite.ConfType.CASTCONF, 190002L)
    }

    @Test
    fun theNormalReplyStillHasExactlyOneSupportedSmallWindowEntryAndTheRestUntouched() {
        val before = fixture(playViewDir, "plain.bin")

        val after = playView(before)

        assertSmallWindowIsPlainlySupported(after)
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
    fun aPlayArcConfWithNoSmallWindowEntryGainsOneAndKeepsTheRest() {
        val keep = entry(OTHER_KEY, supported())
        val before = proto {
            varint(1, 5)
            message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF) { message(Playerunite.PlayArcConf.ARC_CONFS, keep) }
        }

        val after = playView(before)

        assertSmallWindowIsPlainlySupported(after)
        assertArrayEquals(keep, others(after).single())
        assertEquals(5L, ProtoMessage.parse(after).varint(1))

        val emptyConf = proto { message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF, ByteArray(0)) }
        assertSmallWindowIsPlainlySupported(playView(emptyConf))
    }

    @Test
    fun everySmallWindowEntryIsReplacedNotJustTheFirst() {
        val restricted = proto { varint(DISABLED, 1) }
        val keep = entry(Playerunite.ConfType.BACKGROUNDPLAY, restricted)
        val before = proto {
            message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF) {
                message(Playerunite.PlayArcConf.ARC_CONFS, entry(Playerunite.ConfType.SMALLWINDOW, restricted))
                message(Playerunite.PlayArcConf.ARC_CONFS, keep)
                message(Playerunite.PlayArcConf.ARC_CONFS, entry(Playerunite.ConfType.SMALLWINDOW, restricted))
            }
        }

        val after = playView(before)

        assertSmallWindowIsPlainlySupported(after)
        assertArrayEquals(keep, others(after).single())
    }

    @Test
    fun theRestrictedSmallWindowRowLosesItsControlAndNothingElseChanges() {
        val before = fixture(halfChannelsDir, "copyright.bin")
        val row = row(before, Playerunite.SettingType.SMALL_WINDOW)
        assertEquals(VERTICAL, row.varint(Playerunite.SettingItem.STYLE))
        assertTrue(hasControl(row))

        val after = halfChannels(before)

        val fixed = row(after, Playerunite.SettingType.SMALL_WINDOW)
        assertFalse(hasControl(fixed))
        assertEquals(VERTICAL, fixed.varint(Playerunite.SettingItem.STYLE))
        assertFalse(fixed.has(Playerunite.SettingItem.MORE))
        val oldBase = row.message(Playerunite.SettingItem.BASE)!!
        val base = fixed.message(Playerunite.SettingItem.BASE)!!
        assertEquals(oldBase.string(BASE_IMAGE), base.string(BASE_IMAGE))
        assertEquals("小窗播放", base.string(BASE_TITLE))
        assertEquals(Playerunite.SettingType.SMALL_WINDOW, base.varint(Playerunite.SettingBase.TYPE))
        assertArrayEquals(
            oldBase.messages(BASE_OPTION).single().toByteArray(),
            base.messages(BASE_OPTION).single().toByteArray(),
        )
        val untouchedBefore = rows(before).filter { type(it) != Playerunite.SettingType.SMALL_WINDOW }.map { it.toByteArray() }
        val untouchedAfter = rows(after).filter { type(it) != Playerunite.SettingType.SMALL_WINDOW }.map { it.toByteArray() }
        assertEquals(untouchedBefore.size, untouchedAfter.size)
        untouchedBefore.zip(untouchedAfter).forEachIndexed { index, (e, a) -> assertArrayEquals("row $index", e, a) }
        assertEquals(
            ProtoMessage.parse(before).messages(Playerunite.PlayHalfChannelsReply.GROUPS).map { it.messages(Playerunite.SettingGroup.ITEMS).size },
            ProtoMessage.parse(after).messages(Playerunite.PlayHalfChannelsReply.GROUPS).map { it.messages(Playerunite.SettingGroup.ITEMS).size },
        )
    }

    @Test
    fun theBackgroundAndCastRowsKeepTheirCopyrightMark() {
        val after = halfChannels(fixture(halfChannelsDir, "copyright.bin"))
        val disabled = rows(after).filter(::hasControl)
        assertEquals(setOf(Playerunite.SettingType.BACKGROUND_PLAY, Playerunite.SettingType.CAST), disabled.map(::type).toSet())
        assertEquals(2, disabled.size)
        val background = row(after, Playerunite.SettingType.BACKGROUND_PLAY)
        assertEquals("后台听视频", background.message(Playerunite.SettingItem.BASE)!!.string(BASE_TITLE))
        assertTrue(background.has(Playerunite.SettingItem.MORE))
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
                    message(Playerunite.SettingItem.BASE) {
                        varint(Playerunite.SettingBase.TYPE, Playerunite.SettingType.BACKGROUND_PLAY)
                        message(Playerunite.SettingBase.CONTROL) { varint(1, 1) }
                    }
                    varint(Playerunite.SettingItem.STYLE, 2)
                    message(Playerunite.SettingItem.MORE) { string(2, "版权受限") }
                }
            }
        }
        assertSame(reply, halfChannels(reply))
    }

    @Test
    fun aRestrictedRowIsFixedInEveryGroupItAppearsInWithItsStyleAndMoreKept() {
        val restricted = proto {
            message(Playerunite.SettingItem.BASE) {
                varint(Playerunite.SettingBase.TYPE, Playerunite.SettingType.SMALL_WINDOW)
                message(Playerunite.SettingBase.CONTROL) { varint(1, 1) }
            }
            varint(Playerunite.SettingItem.STYLE, VERTICAL)
            message(Playerunite.SettingItem.MORE) { string(2, "更多") }
        }
        val reply = proto {
            repeat(2) { message(Playerunite.PlayHalfChannelsReply.GROUPS) { message(Playerunite.SettingGroup.ITEMS, restricted) } }
        }

        val after = halfChannels(reply)

        val fixed = rows(after)
        assertEquals(2, fixed.size)
        for (row in fixed) {
            assertFalse(hasControl(row))
            assertEquals(VERTICAL, row.varint(Playerunite.SettingItem.STYLE))
            assertEquals("更多", row.message(Playerunite.SettingItem.MORE)!!.string(2))
        }
    }

    private fun router(enabled: Boolean): Router {
        val config = Config(listOf(smallWindow))
        config.reload(flags(Features.SMALL_WINDOW to enabled))
        return Router(listOf(smallWindow), config, RecordingLogger())
    }

    private fun status(router: Router, key: String) = router.featureStatuses(installedPoints()).first { it.key == key }.status

    @Test
    fun theRouterEditsAnEnabledFeaturesRepliesAndCountsTheHits() {
        val router = router(enabled = true)
        assertTrue(router.mossWanted(route("PlayViewUnite")))
        assertTrue(router.mossWanted(route("PlayHalfChannels")))

        val view = router.applyMoss(route("PlayViewUnite"), fixture(playViewDir, "copyright.bin"))
        val channels = router.applyMoss(route("PlayHalfChannels"), fixture(halfChannelsDir, "copyright.bin"))

        assertSmallWindowIsPlainlySupported(view)
        assertFalse(hasControl(row(channels, Playerunite.SettingType.SMALL_WINDOW)))
        assertEquals(HookStatus.Active(2), status(router, Features.SMALL_WINDOW))
    }

    @Test
    fun theRouterLeavesTheRepliesAloneWhenTheFeatureIsOff() {
        val router = router(enabled = false)
        val view = fixture(playViewDir, "copyright.bin")
        val channels = fixture(halfChannelsDir, "copyright.bin")

        assertSame(view, router.applyMoss(route("PlayViewUnite"), view))
        assertSame(channels, router.applyMoss(route("PlayHalfChannels"), channels))
        assertEquals(HookStatus.Off, status(router, Features.SMALL_WINDOW))
    }

    @Test
    fun withBackgroundPlayAndSmallWindowBothOnTheRouterUnlocksBothAndLeavesCastRestricted() {
        val config = Config(Features.all).also {
            it.reload(flags(Features.BACKGROUND_PLAY to true, Features.SMALL_WINDOW to true))
        }
        val router = Router(Features.all, config, RecordingLogger())

        val view = router.applyMoss(route("PlayViewUnite"), fixture(playViewDir, "copyright.bin"))
        val channels = router.applyMoss(route("PlayHalfChannels"), fixture(halfChannelsDir, "copyright.bin"))

        for (type in listOf(Playerunite.ConfType.BACKGROUNDPLAY, Playerunite.ConfType.SMALLWINDOW)) {
            assertEquals(1, arcConfs(view).count { key(it) == type })
            assertArrayEquals(supported(), arcConf(view, type).toByteArray())
        }
        assertRestricted(view, Playerunite.ConfType.CASTCONF, 190002L)
        val background = row(channels, Playerunite.SettingType.BACKGROUND_PLAY)
        assertEquals(Playerunite.SettingItemStyle.SWITCH, background.varint(Playerunite.SettingItem.STYLE))
        assertFalse(background.has(Playerunite.SettingItem.MORE))
        assertFalse(hasControl(background))
        val small = row(channels, Playerunite.SettingType.SMALL_WINDOW)
        assertEquals(VERTICAL, small.varint(Playerunite.SettingItem.STYLE))
        assertFalse(hasControl(small))
        assertEquals(listOf(Playerunite.SettingType.CAST), rows(channels).filter(::hasControl).map(::type))
        assertEquals(HookStatus.Active(2), status(router, Features.BACKGROUND_PLAY))
        assertEquals(HookStatus.Active(2), status(router, Features.SMALL_WINDOW))
    }
}
