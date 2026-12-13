package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtoMessageTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun item(kind: Long, pad: Int) = proto {
        varint(1, kind)
        string(2, "x".repeat(pad))
    }

    private fun malformed(vararg values: Int) {
        val input = bytes(*values)
        assertThrows(input.joinToString(" ") { "%02x".format(it) }, IllegalArgumentException::class.java) { ProtoMessage.parse(input) }
    }

    @Test
    fun aSingularFieldReadsTheLastOccurrenceAndOtherWireTypesReadAsAbsent() {
        val message = ProtoMessage.parse(
            proto {
                varint(1, 5)
                varint(1, 6)
                string(2, "a")
                string(2, "最后")
                varint(3, 1)
                message(4) { varint(1, 1) }
                message(4) { varint(1, 2) }
            },
        )
        assertEquals(6L, message.varint(1))
        assertEquals("最后", message.string(2))
        assertEquals(1L, message.varint(3))
        assertEquals(2L, message.message(4)!!.varint(1))
        assertNull(message.varint(2))
        assertNull(message.string(1))
        assertNull(message.message(3))
        assertNull(message.varint(99))
        assertNull(message.string(99))
        assertNull(message.message(99))
    }

    @Test
    fun aVarintReadsAsA64BitValueSoANegativeEnumAndABoolComeOutWhole() {
        val message = ProtoMessage.parse(
            ProtoWriter().varint(1, -1L).varint(2, 1L).varint(3, Long.MAX_VALUE).varint(4, 0L).toByteArray(),
        )
        assertEquals(-1L, message.varint(1))
        assertEquals(1L, message.varint(2))
        assertEquals(Long.MAX_VALUE, message.varint(3))
        assertEquals(0L, message.varint(4))
    }

    @Test
    fun removeDropsEveryOccurrenceWhateverItsWireTypeAndKeepsTheRestByteForByte() {
        val input = proto {
            varint(1, 1)
            string(2, "a")
            fixed32(2, 5)
            varint(3, 300)
            string(2, "b")
        }
        val original = input.copyOf()
        val edited = ProtoMessage.edit(input) { it.remove(2) }
        assertArrayEquals(original, input)
        assertArrayEquals(proto { varint(1, 1); varint(3, 300) }, edited)
        assertNotSame(input, edited)
    }

    @Test
    fun removeIfDropsTheMessagesThePredicateSelectsAndLeavesOtherWireTypesOfTheNumberAlone() {
        val input = proto {
            message(3, item(1, 1))
            varint(3, 2)
            message(3, item(2, 1))
            message(3, item(1, 2))
        }
        val asked = ArrayList<Long?>()
        val edited = ProtoMessage.edit(input) { reply ->
            reply.removeIf(3) { ad -> ad.varint(1).also(asked::add) == 2L }
        }
        assertEquals(listOf<Long?>(1L, 2L, 1L), asked)
        assertArrayEquals(proto { message(3, item(1, 1)); varint(3, 2); message(3, item(1, 2)) }, edited)
    }

    @Test
    fun nestedLengthsAreReencodedAtVarintBoundaries() {
        for ((padding, size) in listOf(125 to 127, 126 to 128, 16380 to 16383)) {
            val kept = proto { string(1, "x".repeat(padding)) }
            assertEquals(size, kept.size)
            val input = proto { message(2, kept + proto { message(3, ByteArray(0)) }) }
            val edited = ProtoMessage.edit(input) { it.message(2)!!.removeIf(3) { true } }
            assertArrayEquals("nested size $size", proto { message(2, kept) }, edited)
        }
    }

    @Test
    fun aFieldLeftAloneKeepsItsBytesEvenWhenItsLengthIsWrittenNonMinimally() {
        val sibling = bytes(0x12, 0x85, 0x00, 0x0a, 0x03, 0x61, 0x62, 0x63)
        val changed = proto { message(3) { message(1, item(1, 1)); message(1, item(2, 1)) } }
        val edited = ProtoMessage.edit(sibling + changed) { it.message(3)!!.removeIf(1) { ad -> ad.varint(1) == 2L } }
        assertArrayEquals(sibling + proto { message(3) { message(1, item(1, 1)) } }, edited)
    }

    @Test
    fun unknownFieldsAndFixedWidthFieldsComeThroughAnEditUnchanged() {
        val keep = item(1, 2)
        val input = proto {
            fixed32(1, 0x01020304)
            fixed64(2, 0x0102030405060708L)
            varint(100000, 99)
            string(536870911, "top field number")
            message(3) {
                fixed32(1, -1)
                fixed64(2, Long.MIN_VALUE)
                message(4, keep)
                message(4, item(2, 0))
                varint(500, 1)
            }
        }
        val edited = ProtoMessage.edit(input) { it.message(3)!!.removeIf(4) { ad -> ad.varint(1) == 2L } }
        assertArrayEquals(
            proto {
                fixed32(1, 0x01020304)
                fixed64(2, 0x0102030405060708L)
                varint(100000, 99)
                string(536870911, "top field number")
                message(3) {
                    fixed32(1, -1)
                    fixed64(2, Long.MIN_VALUE)
                    message(4, keep)
                    varint(500, 1)
                }
            },
            edited,
        )
    }

    @Test
    fun setVarintReplacesEveryOccurrenceWithOneAtTheEndAndKeepsTheRest() {
        val input = proto { varint(1, 5); string(2, "keep"); varint(1, 6); fixed32(1, 9); varint(3, 7) }
        val edited = ProtoMessage.edit(input) { it.setVarint(1, 1) }
        assertArrayEquals(proto { string(2, "keep"); varint(3, 7); varint(1, 1) }, edited)
    }

    @Test
    fun setVarintOnTheOnlyOccurrenceAlreadyHoldingTheValueReturnsTheSameArray() {
        val input = proto { string(2, "keep"); varint(1, 1) }
        assertSame(input, ProtoMessage.edit(input) { it.setVarint(1, 1) })
        assertNotSame(input, ProtoMessage.edit(input) { it.setVarint(1, 2) })
        val twice = proto { varint(1, 1); varint(1, 1) }
        assertArrayEquals(proto { varint(1, 1) }, ProtoMessage.edit(twice) { it.setVarint(1, 1) })
        val nested = proto { message(3) { varint(1, 1) } }
        assertSame(nested, ProtoMessage.edit(nested) { it.message(3)!!.setVarint(1, 1) })
    }

    @Test
    fun setStringOnTheOnlyOccurrenceAlreadyHoldingTheValueReturnsTheSameArray() {
        val input = proto { varint(2, 1); string(1, "12345") }
        assertSame(input, ProtoMessage.edit(input) { it.setString(1, "12345") })
        assertNotSame(input, ProtoMessage.edit(input) { it.setString(1, "12346") })
        assertNotSame(input, ProtoMessage.edit(input) { it.setString(1, "1234") })
        val twice = proto { string(1, "12345"); string(1, "12345") }
        assertArrayEquals(proto { string(1, "12345") }, ProtoMessage.edit(twice) { it.setString(1, "12345") })
        val nested = proto { message(3) { string(1, "播放") } }
        assertSame(nested, ProtoMessage.edit(nested) { it.message(3)!!.setString(1, "播放") })
    }

    @Test
    fun writtenFieldsReadBackThroughEveryReader() {
        val body = item(7, 2)
        val message = ProtoMessage.parse(proto { varint(9, 1) })
        message.setVarint(1, 150)
        message.addMessage(2, body)
        message.addMessage(2, item(8, 0))
        message.addMessage(5, "文本".toByteArray())

        assertEquals(150L, message.varint(1))
        assertTrue(message.has(1))
        assertTrue(message.has(2))
        assertEquals("文本", message.string(5))
        assertEquals(listOf(7L, 8L), message.messages(2).map { it.varint(1) })
        assertEquals(8L, message.message(2)!!.varint(1))
        assertArrayEquals(body, message.messages(2)[0].toByteArray())
        assertEquals("xx", message.messages(2)[0].string(2))
        assertNull(message.varint(2))
        assertEquals(1L, message.varint(9))
        assertArrayEquals(
            proto { varint(9, 1); varint(1, 150); message(2, body); message(2, item(8, 0)); string(5, "文本") },
            message.toByteArray(),
        )
    }

    @Test
    fun editingInsideAWrittenMessageReEncodesItAndTheMessageAbove() {
        val built = ProtoMessage.build { root ->
            root.addMessage(2, proto { varint(1, 1); varint(2, 2) })
            root.messages(2).single().remove(2)
            root.messages(2).single().setVarint(3, 3)
        }
        assertArrayEquals(proto { message(2) { varint(1, 1); varint(3, 3) } }, built)

        val outer = ProtoMessage.edit(proto { varint(1, 1) }) { root ->
            root.addMessage(4, proto { message(1, item(1, 1)); message(1, item(2, 1)) })
            root.message(4)!!.removeIf(1) { it.varint(1) == 2L }
        }
        assertArrayEquals(proto { varint(1, 1); message(4) { message(1, item(1, 1)) } }, outer)
    }

    @Test
    fun rejectsMalformedWireData() {
        malformed(0x08)
        malformed(0x08, 0x80)
        malformed(0x80)
        malformed(0x09, 1, 2, 3, 4, 5, 6, 7)
        malformed(0x0d, 1, 2, 3)
        malformed(0x0a)
        malformed(0x0a, 0x80)
        malformed(0x0a, 0x05, 1, 2)
        malformed(0x08, 0x01, 0x0a, 0x03, 1, 2)

        malformed(*IntArray(10) { 0x80 }, 0x00)
        malformed(0x08, *IntArray(10) { 0x80 }, 0x00)
        malformed(0x0a, 0xff, 0xff, 0xff, 0xff, 0x07)
        malformed(0x0a, *IntArray(9) { 0xff }, 0x01)
        malformed(0x80, 0x80, 0x80, 0x80, 0x10, 0x00)

        malformed(0x00, 0x01)
        malformed(0x02, 0x01, 0x00)
        malformed(0x05, 1, 2, 3, 4)
        malformed(0x08, 0x01, 0x00, 0x00)

        malformed(0x0b)
        malformed(0x0c)
        malformed(0x0b, 0x0c)
        malformed(0x0e)
        malformed(0x0f)
        malformed(0x08, 0x01, 0x13)
    }

    @Test
    fun aNestedMessageIsDecodedOnlyWhenARuleAsksForIt() {
        val input = bytes(0x0a, 0x02, 0x08, 0x80, 0x10, 0x01)
        assertSame(input, ProtoMessage.edit(input) { it.remove(404) })
        assertEquals(1L, ProtoMessage.parse(input).varint(2))
        assertThrows(IllegalArgumentException::class.java) { ProtoMessage.parse(input).message(1) }
        assertThrows(IllegalArgumentException::class.java) { ProtoMessage.parse(input).messages(1) }
        assertThrows(IllegalArgumentException::class.java) { ProtoMessage.parse(input).removeIf(1) { true } }
    }

    @Test
    fun aNestedMessageEndsWhereItsLengthSaysEvenWhenTheInputGoesOn() {
        val input = bytes(0x0a, 0x03, 0x0a, 0x05, 0x01, 0x12, 0x05, 1, 2, 3, 4, 5)
        val message = ProtoMessage.parse(input)
        assertEquals(5, message.string(2)!!.length)
        assertThrows(IllegalArgumentException::class.java) { message.message(1) }
    }
}
