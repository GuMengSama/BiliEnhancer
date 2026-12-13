package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

private const val TYPES_KEY = "dm_command_types"

class DmCommandTest {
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
}
