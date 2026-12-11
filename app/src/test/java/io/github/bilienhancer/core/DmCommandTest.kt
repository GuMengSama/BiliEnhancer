package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val DM_ALLOW = 8
private const val DM_KV = 23
private const val COMMAND_DM_CONTENT = 5
private const val TYPES_KEY = "dm_command_types"

class DmCommandTest {
    private val rpc = "${Danmaku.SERVICE}/DmView"
    private val edit = (dmCommand.rules.single() as Rule.Moss).edit

    private fun fixture(name: String): ByteArray =
        requireNotNull(javaClass.getResourceAsStream("/moss/bilibili.community.service.dm.v1.DM_DmView/$name")) {
            "missing DmView fixture $name"
        }.use { it.readBytes() }

    private fun commands(reply: ByteArray): List<ProtoMessage> =
        ProtoMessage.parse(reply).message(Danmaku.DmViewReply.COMMAND)?.messages(Danmaku.Command.COMMAND_DMS).orEmpty()

    private fun withoutCommands(reply: ByteArray): ByteArray =
        ProtoMessage.edit(reply) { it.remove(Danmaku.DmViewReply.COMMAND) }

    private fun kinds(reply: ByteArray): List<String?> = commands(reply).map { it.string(Danmaku.CommandDm.COMMAND) }

    private fun config(enabled: Boolean, vararg types: String): Config =
        Config(listOf(dmCommand)).apply {
            reload(flags(booleans = mapOf(Features.DM_COMMAND to enabled), strings = mapOf(TYPES_KEY to types.joinToString(","))))
        }

    private fun select(vararg types: String) {
        config(true, *types)
    }

    @Test
    fun isOffByDefaultInPlayerCategoryAndRoutesDmView() {
        assertSame(dmCommand, Features.byKey(Features.DM_COMMAND))
        assertEquals(Category.PLAYER, dmCommand.category)
        assertFalse(dmCommand.defaultOn)
        assertEquals(listOf(rpc), dmCommand.rules.map { it.route })
        val setting = dmCommand.setting as MultiChoiceSetting
        assertEquals(TYPES_KEY, setting.key)
        assertEquals(DmCommandKind.entries.map { it.key }, setting.options.map { it.key })
    }

    @Test
    fun eachCommandBelongsToOneKind() {
        val all = DmCommandKind.entries.flatMap { it.commands }
        assertEquals(all.size, all.toSet().size)
        assertTrue(all.all { it.length > 2 && it.startsWith("#") && it.endsWith("#") })
    }

    @Test
    fun removesOnlySelectedKindFromRealDmViewAndKeepsTheRest() {
        select("vote")
        val before = fixture("vote.bin")
        assertEquals(1, kinds(before).count { it == "#VOTE#" })

        val after = edit(before)

        assertEquals(kinds(before).filter { it != "#VOTE#" }, kinds(after))
        assertEquals(6, kinds(after).count { it == "#GRADE#" })
        assertEquals(1, kinds(after).count { it == "#ATTENTION#" })
        val kept = commands(before).filter { it.string(Danmaku.CommandDm.COMMAND) != "#VOTE#" }
        kept.zip(commands(after)).forEach { (was, now) -> assertArrayEquals(was.toByteArray(), now.toByteArray()) }
        assertArrayEquals(withoutCommands(before), withoutCommands(after))
        assertSame(after, edit(after))
    }

    @Test
    fun removesEverySelectedKindTogether() {
        select("vote", "grade", "follow")
        val before = fixture("vote.bin")

        val after = edit(before)

        assertEquals(emptyList<String?>(), kinds(after))
        assertArrayEquals(withoutCommands(before), withoutCommands(after))
    }

    @Test
    fun leavesReplyUntouchedWhenNothingIsSelected() {
        select()
        val reply = fixture("vote.bin")
        assertSame(reply, edit(reply))
    }

    @Test
    fun leavesRepliesWithoutSelectedCommandsUntouched() {
        select(*DmCommandKind.entries.filter { it != DmCommandKind.FOLLOW }.map { it.key }.toTypedArray())
        assertEquals(listOf("#ATTENTION#"), kinds(fixture("yst.bin")))
        for (name in listOf("yst.bin", "plain.bin")) {
            val reply = fixture(name)
            assertSame(name, reply, edit(reply))
        }
        val empty = ByteArray(0)
        assertSame(empty, edit(empty))
    }

    @Test
    fun stripsVoteFromRealEffectReplyAndKeepsItsActivityMeta() {
        select("vote")
        val before = fixture("effect.bin")
        assertTrue(kinds(before).contains("#VOTE#"))

        val after = edit(before)

        assertEquals(kinds(before).filter { it != "#VOTE#" }, kinds(after))
        assertArrayEquals(withoutCommands(before), withoutCommands(after))
        assertEquals(
            ProtoMessage.parse(before).strings(Danmaku.DmViewReply.ACTIVITY_META),
            ProtoMessage.parse(after).strings(Danmaku.DmViewReply.ACTIVITY_META),
        )
    }

    @Test
    fun kindCoversAllItsCommandsAndIgnoresLookalikes() {
        select("grade")
        val input = proto {
            varint(DM_ALLOW, 1)
            message(Danmaku.DmViewReply.COMMAND) {
                message(Danmaku.Command.COMMAND_DMS) { string(Danmaku.CommandDm.COMMAND, "#GRADE#") }
                message(Danmaku.Command.COMMAND_DMS) { string(Danmaku.CommandDm.COMMAND, "#VOTE#") }
                message(Danmaku.Command.COMMAND_DMS) { string(Danmaku.CommandDm.COMMAND, "#GRADESUMMARY#") }
                message(Danmaku.Command.COMMAND_DMS) { string(Danmaku.CommandDm.COMMAND, "#S13GRADE#") }
                message(Danmaku.Command.COMMAND_DMS) { string(Danmaku.CommandDm.COMMAND, "#GRADE") }
                message(Danmaku.Command.COMMAND_DMS) { string(COMMAND_DM_CONTENT, "#GRADE#") }
            }
            string(DM_KV, "{}")
        }

        val edited = edit(input)
        val parsed = ProtoMessage.parse(edited)

        assertEquals(listOf("#VOTE#", "#GRADE", null), kinds(edited))
        assertEquals(1L, parsed.varint(DM_ALLOW))
        assertEquals("{}", parsed.string(DM_KV))
    }

    private fun router(config: Config) = Router(listOf(dmCommand), config, RecordingLogger())

    private fun status(router: Router) = router.featureStatuses(installedPoints()).first { it.key == Features.DM_COMMAND }.status

    @Test
    fun routerStripsSelectedKindsOnlyWhenEnabled() {
        val before = fixture("vote.bin")

        val off = router(config(false, "vote"))
        assertSame(before, off.applyMoss(rpc, before))
        assertEquals(HookStatus.Off, status(off))

        val on = router(config(true, "vote"))
        assertTrue(on.mossWanted(rpc))
        val after = on.applyMoss(rpc, before)
        assertFalse(kinds(after).contains("#VOTE#"))
        assertTrue(kinds(after).contains("#GRADE#"))
        assertEquals(HookStatus.Active(1), status(on))
    }
}
