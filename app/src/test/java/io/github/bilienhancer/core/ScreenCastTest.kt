package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

class ScreenCastTest : PlayeruniteTest() {
    class FakeInterceptInfo(
        var interceptSearchMachine: Any? = "blocked",
        val listUi: String = "keep",
    )

    class FakeGeneralResponse(
        @JvmField var data: Any?,
    )

    private val playView = edit(screenCast, "PlayViewUnite")
    private val halfChannels = edit(screenCast, "PlayHalfChannels")
    private val projIntercept = screenCast.rules.filterIsInstance<Rule.Rest>().single { it.path == "/x/tv/proj_intercept" }

    private fun assertScreenCastIsPlainlySupported(reply: ByteArray) {
        val cast = arcConfs(reply).filter { key(it) == Playerunite.ConfType.CASTCONF }
        assertEquals(1, cast.size)
        assertArrayEquals(supported(), cast.single().message(Playerunite.ArcConfsEntry.VALUE)!!.toByteArray())
    }

    private fun others(reply: ByteArray): List<ByteArray> =
        arcConfs(reply).filter { key(it) != Playerunite.ConfType.CASTCONF }.map { it.toByteArray() }

    private fun assertRestricted(reply: ByteArray, type: Long, code: Long) {
        val conf = arcConf(reply, type)
        assertEquals(1L, conf.varint(DISABLED))
        assertEquals(code, conf.message(EXTRA_CONTENT)!!.varint(EXTRA_CODE))
    }

    @Test
    fun isOffByDefaultInThePlayerCategoryAndRoutesPlayerRepliesAndOptionalRestIntercept() {
        assertSame(screenCast, Features.byKey(Features.SCREEN_CAST))
        assertTrue(Features.all.indexOf(screenCast) > Features.all.indexOf(smallWindow))
        assertEquals("screen_cast", screenCast.key)
        assertEquals("解锁投屏", screenCast.title)
        assertEquals(Category.PLAYER, screenCast.category)
        assertFalse(screenCast.defaultOn)
        assertEquals(
            listOf(route("PlayViewUnite"), route("PlayHalfChannels")),
            screenCast.rules.filterIsInstance<Rule.Moss>().map { it.rpc },
        )
        assertEquals("/x/tv/proj_intercept", projIntercept.path)
        assertTrue(projIntercept.optional)
    }

    @Test
    fun theCopyrightRestrictedReplyEndsWithOneSupportedCastConfEntryAndEveryOtherEntryUntouched() {
        val before = fixture(playViewDir, "copyright.bin")
        val original = arcConf(before, Playerunite.ConfType.CASTCONF)
        assertEquals(1L, original.varint(DISABLED))
        assertEquals(190002L, original.message(EXTRA_CONTENT)!!.varint(EXTRA_CODE))

        val after = playView(before)

        assertScreenCastIsPlainlySupported(after)
        val conf = arcConf(after, Playerunite.ConfType.CASTCONF)
        assertFalse(conf.has(DISABLED))
        assertFalse(conf.has(EXTRA_CONTENT))
        assertFalse(conf.has(UNSUPPORT_SCENE))
        assertEquals(others(before).size, others(after).size)
        others(before).zip(others(after)).forEachIndexed { index, (e, a) -> assertArrayEquals("entry $index", e, a) }
        assertRestricted(after, Playerunite.ConfType.BACKGROUNDPLAY, 190006L)
        assertRestricted(after, Playerunite.ConfType.SMALLWINDOW, 190012L)
    }

    @Test
    fun theNormalReplyStillHasExactlyOneSupportedCastConfEntryAndTheRestUntouched() {
        val before = fixture(playViewDir, "plain.bin")

        val after = playView(before)

        assertScreenCastIsPlainlySupported(after)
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
    fun aPlayArcConfWithNoCastConfEntryGainsOneAndKeepsTheRest() {
        val keep = entry(OTHER_KEY, supported())
        val before = proto {
            varint(1, 5)
            message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF) { message(Playerunite.PlayArcConf.ARC_CONFS, keep) }
        }

        val after = playView(before)

        assertScreenCastIsPlainlySupported(after)
        assertArrayEquals(keep, others(after).single())
        assertEquals(5L, ProtoMessage.parse(after).varint(1))

        val emptyConf = proto { message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF, ByteArray(0)) }
        assertScreenCastIsPlainlySupported(playView(emptyConf))
    }

    @Test
    fun everyCastConfEntryIsReplacedNotJustTheFirst() {
        val restricted = proto { varint(DISABLED, 1) }
        val keep = entry(Playerunite.ConfType.BACKGROUNDPLAY, restricted)
        val before = proto {
            message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF) {
                message(Playerunite.PlayArcConf.ARC_CONFS, entry(Playerunite.ConfType.CASTCONF, restricted))
                message(Playerunite.PlayArcConf.ARC_CONFS, keep)
                message(Playerunite.PlayArcConf.ARC_CONFS, entry(Playerunite.ConfType.CASTCONF, restricted))
            }
        }

        val after = playView(before)

        assertScreenCastIsPlainlySupported(after)
        assertArrayEquals(keep, others(after).single())
    }

    @Test
    fun theRestrictedCastRowLosesItsControlAndNothingElseChanges() {
        val before = fixture(halfChannelsDir, "copyright.bin")
        val row = row(before, Playerunite.SettingType.CAST)
        assertEquals(VERTICAL, row.varint(Playerunite.SettingItem.STYLE))
        assertTrue(hasControl(row))

        val after = halfChannels(before)

        val fixed = row(after, Playerunite.SettingType.CAST)
        assertFalse(hasControl(fixed))
        assertEquals(VERTICAL, fixed.varint(Playerunite.SettingItem.STYLE))
        assertFalse(fixed.has(Playerunite.SettingItem.MORE))
        val oldBase = row.message(Playerunite.SettingItem.BASE)!!
        val base = fixed.message(Playerunite.SettingItem.BASE)!!
        assertEquals(oldBase.string(BASE_IMAGE), base.string(BASE_IMAGE))
        assertEquals("投屏", base.string(BASE_TITLE))
        assertEquals(Playerunite.SettingType.CAST, base.varint(Playerunite.SettingBase.TYPE))
        assertArrayEquals(
            oldBase.messages(BASE_OPTION).single().toByteArray(),
            base.messages(BASE_OPTION).single().toByteArray(),
        )
        val untouchedBefore = rows(before).filter { type(it) != Playerunite.SettingType.CAST }.map { it.toByteArray() }
        val untouchedAfter = rows(after).filter { type(it) != Playerunite.SettingType.CAST }.map { it.toByteArray() }
        assertEquals(untouchedBefore.size, untouchedAfter.size)
        untouchedBefore.zip(untouchedAfter).forEachIndexed { index, (e, a) -> assertArrayEquals("row $index", e, a) }
        assertEquals(
            ProtoMessage.parse(before).messages(Playerunite.PlayHalfChannelsReply.GROUPS).map { it.messages(Playerunite.SettingGroup.ITEMS).size },
            ProtoMessage.parse(after).messages(Playerunite.PlayHalfChannelsReply.GROUPS).map { it.messages(Playerunite.SettingGroup.ITEMS).size },
        )
    }

    @Test
    fun theBackgroundAndSmallWindowRowsKeepTheirCopyrightMark() {
        val after = halfChannels(fixture(halfChannelsDir, "copyright.bin"))
        val disabled = rows(after).filter(::hasControl)
        assertEquals(setOf(Playerunite.SettingType.BACKGROUND_PLAY, Playerunite.SettingType.SMALL_WINDOW), disabled.map(::type).toSet())
        assertEquals(2, disabled.size)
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
                        varint(Playerunite.SettingBase.TYPE, Playerunite.SettingType.SMALL_WINDOW)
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
                varint(Playerunite.SettingBase.TYPE, Playerunite.SettingType.CAST)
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

    @Test
    fun projInterceptClearsInterceptSearchMachineWhileKeepingOtherFieldsIntact() {
        val info = FakeInterceptInfo(interceptSearchMachine = mapOf("tip" to "restricted"), listUi = "ui-value")
        val body = FakeGeneralResponse(info)

        val result = projIntercept.edit(body)

        assertSame(body, result)
        assertNull(info.interceptSearchMachine)
        assertEquals("ui-value", info.listUi)
    }

    @Test
    fun projInterceptLeavesNullDataAlreadyNullFieldAndUnexpectedShapesUntouched() {
        val nullData = FakeGeneralResponse(null)
        assertSame(nullData, projIntercept.edit(nullData))
        assertNull(nullData.data)

        val alreadyNull = FakeInterceptInfo(interceptSearchMachine = null, listUi = "keep")
        val cleanBody = FakeGeneralResponse(alreadyNull)
        assertSame(cleanBody, projIntercept.edit(cleanBody))
        assertNull(alreadyNull.interceptSearchMachine)
        assertEquals("keep", alreadyNull.listUi)

        val unexpectedData = FakeGeneralResponse("not-an-intercept-info")
        assertSame(unexpectedData, projIntercept.edit(unexpectedData))
        assertEquals("not-an-intercept-info", unexpectedData.data)

        val unexpectedBody = "plain-string"
        assertSame(unexpectedBody, projIntercept.edit(unexpectedBody))
    }

    private fun router(enabled: Boolean): Router {
        val config = Config(listOf(screenCast))
        config.reload(flags(Features.SCREEN_CAST to enabled))
        return Router(listOf(screenCast), config, RecordingLogger())
    }

    private fun status(router: Router, key: String, points: Map<String, PointStatus> = installedPoints()) =
        router.featureStatuses(points).first { it.key == key }.status

    @Test
    fun theRouterEditsEnabledRepliesClearsProjInterceptAndCountsHits() {
        val router = router(enabled = true)
        assertTrue(router.mossWanted(route("PlayViewUnite")))
        assertTrue(router.mossWanted(route("PlayHalfChannels")))
        assertTrue(router.isActive(AdapterKind.REST))

        val view = router.applyMoss(route("PlayViewUnite"), fixture(playViewDir, "copyright.bin"))
        val channels = router.applyMoss(route("PlayHalfChannels"), fixture(halfChannelsDir, "copyright.bin"))
        val info = FakeInterceptInfo()
        val body = FakeGeneralResponse(info)
        val restResult = router.applyRest("/x/tv/proj_intercept", body)

        assertScreenCastIsPlainlySupported(view)
        assertFalse(hasControl(row(channels, Playerunite.SettingType.CAST)))
        assertSame(body, restResult)
        assertNull(info.interceptSearchMachine)
        assertEquals(HookStatus.Active(3), status(router, Features.SCREEN_CAST))
    }

    @Test
    fun theRouterLeavesRepliesAndProjInterceptAloneWhenOff() {
        val router = router(enabled = false)
        val view = fixture(playViewDir, "copyright.bin")
        val channels = fixture(halfChannelsDir, "copyright.bin")
        val info = FakeInterceptInfo()
        val body = FakeGeneralResponse(info)

        assertSame(view, router.applyMoss(route("PlayViewUnite"), view))
        assertSame(channels, router.applyMoss(route("PlayHalfChannels"), channels))
        assertSame(body, router.applyRest("/x/tv/proj_intercept", body))
        assertEquals("blocked", info.interceptSearchMachine)
        assertEquals(HookStatus.Off, status(router, Features.SCREEN_CAST))
    }

    @Test
    fun theOptionalRestRuleDoesNotUnhookTheFeatureWhenMossIsInstalled() {
        val router = router(enabled = true)
        val mossOnly = mapOf(AdapterKind.MOSS.id to PointStatus.Installed(Locator.NAME))
        assertEquals(HookStatus.Active(0), status(router, Features.SCREEN_CAST, mossOnly))

        val restOnly = mapOf(AdapterKind.REST.id to PointStatus.Installed(Locator.NAME))
        assertEquals(HookStatus.Unhooked(listOf(AdapterKind.MOSS.id)), status(router, Features.SCREEN_CAST, restOnly))
    }

    @Test
    fun withAllThreePlayerUnlocksOnTheRouterUnlocksAllThreeConfsAndLeavesZeroRestrictedRows() {
        val config = Config(Features.all).also {
            it.reload(
                flags(
                    Features.BACKGROUND_PLAY to true,
                    Features.SMALL_WINDOW to true,
                    Features.SCREEN_CAST to true,
                ),
            )
        }
        val router = Router(Features.all, config, RecordingLogger())

        val view = router.applyMoss(route("PlayViewUnite"), fixture(playViewDir, "copyright.bin"))
        val channels = router.applyMoss(route("PlayHalfChannels"), fixture(halfChannelsDir, "copyright.bin"))

        for (type in listOf(
            Playerunite.ConfType.BACKGROUNDPLAY,
            Playerunite.ConfType.LISTEN,
            Playerunite.ConfType.SMALLWINDOW,
            Playerunite.ConfType.CASTCONF,
        )) {
            assertEquals(1, arcConfs(view).count { key(it) == type })
            assertArrayEquals(supported(), arcConf(view, type).toByteArray())
        }
        val background = row(channels, Playerunite.SettingType.BACKGROUND_PLAY)
        assertEquals(Playerunite.SettingItemStyle.SWITCH, background.varint(Playerunite.SettingItem.STYLE))
        assertFalse(background.has(Playerunite.SettingItem.MORE))
        assertFalse(hasControl(background))
        val small = row(channels, Playerunite.SettingType.SMALL_WINDOW)
        assertEquals(VERTICAL, small.varint(Playerunite.SettingItem.STYLE))
        assertFalse(hasControl(small))
        val cast = row(channels, Playerunite.SettingType.CAST)
        assertEquals(VERTICAL, cast.varint(Playerunite.SettingItem.STYLE))
        assertFalse(hasControl(cast))
        assertEquals(emptyList<ProtoMessage>(), rows(channels).filter(::hasControl))
        assertEquals(HookStatus.Active(2), status(router, Features.BACKGROUND_PLAY))
        assertEquals(HookStatus.Active(2), status(router, Features.SMALL_WINDOW))
        assertEquals(HookStatus.Active(2), status(router, Features.SCREEN_CAST))
    }
}
