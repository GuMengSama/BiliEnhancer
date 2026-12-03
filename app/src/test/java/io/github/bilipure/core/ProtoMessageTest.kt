package io.github.bilipure.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    /** `1: 7`, `2: { 1: "head...", 3: items, 9: fixed32 }`, `5: fixed64`, `100000: 1`. The items are the repeated message two levels down. */
    private fun tree(headPad: Int, items: List<ByteArray>) = proto {
        varint(1, 7)
        message(2) {
            string(1, "head" + "h".repeat(headPad))
            items.forEach { message(3, it) }
            fixed32(9, 0xCAFEBABE.toInt())
        }
        fixed64(5, -2L)
        varint(100000, 1)
    }

    private fun malformed(vararg values: Int) {
        val input = bytes(*values)
        assertThrows(input.joinToString(" ") { "%02x".format(it) }, IllegalArgumentException::class.java) { ProtoMessage.parse(input) }
    }

    @Test
    fun aMessageNobodyChangedComesBackAsTheSameArray() {
        val input = tree(0, listOf(item(1, 3), item(2, 4)))
        assertSame(input, ProtoMessage.parse(input).toByteArray())
        assertSame(input, ProtoMessage.edit(input) {})
        assertSame(input, ProtoMessage.edit(input) { reply ->
            reply.varint(1)
            reply.messages(2).single().messages(3).forEach { it.varint(1) }
            reply.remove(404)
            reply.message(2)!!.removeIf(3) { false }
            reply.message(2)!!.removeIf(404) { true }
        })
    }

    @Test
    fun anEmptyMessageHasNoFieldsAndComesBackAsItself() {
        val input = ByteArray(0)
        val message = ProtoMessage.parse(input)
        assertFalse(message.has(1))
        assertSame(input, message.toByteArray())
    }

    @Test
    fun readsTheFieldsAsTheSpecDocumentsThem() {
        assertEquals(150L, ProtoMessage.parse(bytes(0x08, 0x96, 0x01)).varint(1))
        assertEquals("testing", ProtoMessage.parse(bytes(0x12, 0x07, 0x74, 0x65, 0x73, 0x74, 0x69, 0x6e, 0x67)).string(2))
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
    fun hasSeesAFieldOfAnyWireTypeAndAnEmptyStringIsPresent() {
        val message = ProtoMessage.parse(proto { varint(1, 0); string(2, ""); fixed32(3, 0); fixed64(4, 0) })
        assertTrue((1..4).all(message::has))
        assertFalse(message.has(5))
        assertEquals("", message.string(2))
    }

    @Test
    fun messagesComeInOrderAndANestedMessageReadsBackItsOwnBytes() {
        val first = item(1, 2)
        val second = item(2, 0)
        val message = ProtoMessage.parse(proto { message(3, first); varint(4, 1); message(3, second) })
        assertEquals(listOf(1L, 2L), message.messages(3).map { it.varint(1) })
        assertArrayEquals(first, message.messages(3)[0].toByteArray())
        assertArrayEquals(second, message.message(3)!!.toByteArray())
        assertTrue(message.messages(4).isEmpty())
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
        val edited = ProtoMessage.edit(input) { it.remove(2) }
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
    fun removeIfTwoLevelsDownEncodesTheLengthsOfEveryLevelAbove() {
        val keep1 = item(1, 3)
        val ad = item(2, 5)
        val keep2 = item(1, 4)
        val input = tree(0, listOf(keep1, ad, keep2))
        val edited = ProtoMessage.edit(input) { reply ->
            reply.message(2)!!.removeIf(3) { it.varint(1) == 2L }
        }
        assertArrayEquals(tree(0, listOf(keep1, keep2)), edited)
    }

    @Test
    fun removeIfOnAMessageWithAnAdInEverySlotLeavesAnEmptyOneInPlace() {
        val input = tree(0, listOf(item(2, 1), item(2, 2)))
        val edited = ProtoMessage.edit(input) { it.message(2)!!.removeIf(3) { true } }
        assertArrayEquals(tree(0, emptyList()), edited)
    }

    private fun sizeWith(headPad: Int, items: List<ByteArray>): Int =
        proto { string(1, "h".repeat(headPad)); items.forEach { message(3, it) }; fixed32(9, 1) }.size

    /** A message occurrence that takes [size] bytes on the wire and is not a kind 1 item. */
    private fun adOfSize(size: Int): ByteArray =
        (sequenceOf(ByteArray(0)) + (0..size).asSequence().map { item(2, it) }).first { proto { message(3, it) }.size == size }

    /** The root of [tree]'s shape whose middle message is [before] bytes long with the ad and [after] without it. */
    private fun lengthCase(before: Int, after: Int): Pair<ByteArray, ByteArray> {
        val ad = adOfSize(before - after)
        val keep = item(1, 0)
        val head = "h".repeat((0..after).first { sizeWith(it, listOf(keep)) == after })
        fun root(items: List<ByteArray>) = proto {
            varint(1, 7)
            message(2) { string(1, head); items.forEach { message(3, it) }; fixed32(9, 1) }
            fixed64(5, -2L)
        }
        return root(listOf(keep, ad)) to root(listOf(keep))
    }

    private fun middleLength(root: ByteArray): Int = ProtoMessage.parse(root).message(2)!!.toByteArray().size

    private fun assertLengthsAreReEncoded(before: Int, after: Int) {
        val (input, expected) = lengthCase(before, after)
        assertEquals(before, middleLength(input))
        val edited = ProtoMessage.edit(input) { it.message(2)!!.removeIf(3) { message -> message.varint(1) != 1L } }
        assertEquals(after, middleLength(edited))
        assertArrayEquals("$before -> $after", expected, edited)
    }

    @Test
    fun aLengthThatDropsFromTwoBytesToOneIsReEncodedInOne() {
        assertLengthsAreReEncoded(before = 130, after = 120)
        assertLengthsAreReEncoded(before = 129, after = 127)
        assertLengthsAreReEncoded(before = 128, after = 126)
    }

    @Test
    fun aLengthThatLandsOnTheBoundaryStaysInTwoBytesAndOneBelowItStaysInOne() {
        assertLengthsAreReEncoded(before = 130, after = 128)
        assertLengthsAreReEncoded(before = 200, after = 128)
        assertLengthsAreReEncoded(before = 135, after = 129)
        assertLengthsAreReEncoded(before = 127, after = 100)
    }

    @Test
    fun aLengthThatDropsFromThreeBytesToTwoIsReEncodedInTwo() {
        assertLengthsAreReEncoded(before = 16390, after = 16383)
        assertLengthsAreReEncoded(before = 16385, after = 16383)
    }

    @Test
    fun aFieldLeftAloneKeepsItsBytesEvenWhenItsLengthIsWrittenNonMinimally() {
        val sibling = bytes(0x12, 0x85, 0x00, 0x0a, 0x03, 0x61, 0x62, 0x63)
        val changed = proto { message(3) { message(1, item(1, 1)); message(1, item(2, 1)) } }
        val edited = ProtoMessage.edit(sibling + changed) { it.message(3)!!.removeIf(1) { ad -> ad.varint(1) == 2L } }
        assertArrayEquals(sibling + proto { message(3) { message(1, item(1, 1)) } }, edited)
    }

    @Test
    fun aChangedMessageGetsAMinimalLengthWhereItWasWrittenNonMinimally() {
        // Field 2 with its length 4 written in three bytes. The payload is `1: 1` and `3: 1`.
        val input = bytes(0x12, 0x84, 0x80, 0x00, 0x08, 0x01, 0x18, 0x01)
        val edited = ProtoMessage.edit(input) { it.message(2)!!.remove(3) }
        assertArrayEquals(bytes(0x12, 0x02, 0x08, 0x01), edited)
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
    fun editsOnANestedMessageStickWhetherItCameFromMessageOrMessages() {
        val input = proto {
            message(1) { varint(1, 1); varint(2, 2) }
            message(1) { varint(1, 3); varint(2, 4) }
        }
        val edited = ProtoMessage.edit(input) { reply ->
            reply.messages(1)[0].remove(1)
            reply.message(1)!!.remove(2)
        }
        assertArrayEquals(proto { message(1) { varint(2, 2) }; message(1) { varint(1, 3) } }, edited)
    }

    @Test
    fun aChangedMessageIsANewArrayAndTheInputIsLeftAlone() {
        val input = proto { varint(1, 1); varint(2, 2) }
        val copy = input.copyOf()
        val edited = ProtoMessage.edit(input) { it.remove(1) }
        assertNotSame(input, edited)
        assertArrayEquals(copy, input)
    }

    @Test
    fun truncatedDataThrows() {
        malformed(0x08)
        malformed(0x08, 0x80)
        malformed(0x80)
        malformed(0x09, 1, 2, 3, 4, 5, 6, 7)
        malformed(0x0d, 1, 2, 3)
        malformed(0x0a)
        malformed(0x0a, 0x80)
        malformed(0x0a, 0x05, 1, 2)
        malformed(0x08, 0x01, 0x0a, 0x03, 1, 2)
    }

    @Test
    fun overlongDataThrows() {
        malformed(*IntArray(10) { 0x80 }, 0x00)
        malformed(0x08, *IntArray(10) { 0x80 }, 0x00)
        malformed(0x0a, 0xff, 0xff, 0xff, 0xff, 0x07)
        malformed(0x0a, *IntArray(9) { 0xff }, 0x01)
        malformed(0x80, 0x80, 0x80, 0x80, 0x10, 0x00)
    }

    @Test
    fun fieldNumberZeroThrows() {
        malformed(0x00, 0x01)
        malformed(0x02, 0x01, 0x00)
        malformed(0x05, 1, 2, 3, 4)
        malformed(0x08, 0x01, 0x00, 0x00)
    }

    @Test
    fun groupsAndUnknownWireTypesThrow() {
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
