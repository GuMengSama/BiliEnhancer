package io.github.bilienhancer.core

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
    fun boolReadsZeroAsFalseAnyNonZeroAsTrueAndLastOccurrenceWins() {
        val message = ProtoMessage.parse(
            proto {
                varint(1, 0)
                varint(2, 1)
                varint(3, 2)
                varint(4, -1)
                varint(5, 1)
                varint(5, 0)
                varint(6, 0)
                varint(6, 5)
                string(7, "1")
            },
        )
        assertEquals(false, message.bool(1))
        assertEquals(true, message.bool(2))
        assertEquals(true, message.bool(3))
        assertEquals(true, message.bool(4))
        assertEquals(false, message.bool(5))
        assertEquals(true, message.bool(6))
        assertNull(message.bool(7))
        assertNull(message.bool(99))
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

    @Test
    fun stringsReadsEveryStringOccurrenceInOrderAndSkipsOtherWireTypes() {
        val message = ProtoMessage.parse(
            proto {
                string(18, "first")
                varint(18, 7)
                string(18, "中文")
                string(19, "other")
            },
        )
        assertEquals(listOf("first", "中文"), message.strings(18))
        assertTrue(message.strings(99).isEmpty())
    }

    @Test
    fun removeStringIfDropsMatchingStringsAndKeepsUnmatchedAndOtherWireTypes() {
        val input = proto {
            varint(1, 1)
            string(18, "drop-1")
            varint(18, 2)
            string(18, "keep")
            string(18, "drop-2")
            string(23, "tail")
        }
        val edited = ProtoMessage.edit(input) { it.removeStringIf(18) { s -> s.startsWith("drop") } }
        assertArrayEquals(
            proto { varint(1, 1); varint(18, 2); string(18, "keep"); string(23, "tail") },
            edited,
        )
        assertSame(edited, ProtoMessage.edit(edited) { it.removeStringIf(18) { s -> s.startsWith("drop") } })
    }

    private fun sizeWith(headPad: Int, items: List<ByteArray>): Int =
        proto { string(1, "h".repeat(headPad)); items.forEach { message(3, it) }; fixed32(9, 1) }.size

    private fun adOfSize(size: Int): ByteArray {
        val emptyAd = ByteArray(0)
        val paddedAds = (0..size).asSequence().map { pad -> item(2, pad) }
        val smallestFirst = sequenceOf(emptyAd) + paddedAds
        fun fieldSize(ad: ByteArray) = proto { message(3, ad) }.size
        return smallestFirst.first { fieldSize(it) == size }
    }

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
        val paddedLengthHeader = bytes(0x12, 0x84, 0x80, 0x00)
        val input = paddedLengthHeader + proto { varint(1, 1); varint(3, 1) }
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
    fun setVarintReplacesEveryOccurrenceWithOneAtTheEndAndKeepsTheRest() {
        val input = proto { varint(1, 5); string(2, "keep"); varint(1, 6); fixed32(1, 9); varint(3, 7) }
        val edited = ProtoMessage.edit(input) { it.setVarint(1, 1) }
        assertArrayEquals(proto { string(2, "keep"); varint(3, 7); varint(1, 1) }, edited)
        val reread = ProtoMessage.parse(edited)
        assertEquals(1L, reread.varint(1))
        assertEquals(7L, reread.varint(3))
    }

    @Test
    fun setVarintAddsAFieldThatIsMissingAndReplacesOneOfAnotherWireType() {
        assertArrayEquals(proto { varint(2, 3) }, ProtoMessage.build { it.setVarint(2, 3) })
        val edited = ProtoMessage.edit(proto { string(2, "x") }) { it.setVarint(2, 300) }
        assertArrayEquals(proto { varint(2, 300) }, edited)
        assertArrayEquals(proto { varint(2, -1L) }, ProtoMessage.build { it.setVarint(2, -1L) })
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
    fun setStringReplacesEveryOccurrenceWithOneAtTheEndAndKeepsTheRest() {
        val input = proto { string(1, "old"); varint(2, 9); string(1, "newer"); fixed32(1, 7); string(3, "keep") }
        val edited = ProtoMessage.edit(input) { it.setString(1, "12345播放") }
        assertArrayEquals(proto { varint(2, 9); string(3, "keep"); string(1, "12345播放") }, edited)
        val reread = ProtoMessage.parse(edited)
        assertEquals("12345播放", reread.string(1))
        assertEquals("keep", reread.string(3))
    }

    @Test
    fun setStringAddsAFieldThatIsMissingAndReplacesOneOfAnotherWireType() {
        assertArrayEquals(proto { string(2, "abc") }, ProtoMessage.build { it.setString(2, "abc") })
        assertArrayEquals(proto { string(2, "") }, ProtoMessage.build { it.setString(2, "") })
        val edited = ProtoMessage.edit(proto { varint(2, 42) }) { it.setString(2, "精确") }
        assertArrayEquals(proto { string(2, "精确") }, edited)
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
    fun addMessageAppendsALengthDelimitedFieldAfterTheExistingOnes() {
        val body = item(1, 3)
        val input = proto { message(3, item(2, 1)); varint(4, 1) }
        val edited = ProtoMessage.edit(input) { it.addMessage(3, body) }
        assertArrayEquals(proto { message(3, item(2, 1)); varint(4, 1); message(3, body) }, edited)
        assertArrayEquals(proto { message(3, ByteArray(0)) }, ProtoMessage.build { it.addMessage(3, ByteArray(0)) })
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
    fun aWrittenFieldIsRemovedLikeAScannedOne() {
        val message = ProtoMessage.parse(proto { varint(1, 1) })
        message.addMessage(2, item(1, 1))
        message.addMessage(2, item(2, 1))
        message.removeIf(2) { it.varint(1) == 1L }
        assertEquals(listOf(2L), message.messages(2).map { it.varint(1) })
        message.remove(1)
        assertFalse(message.has(1))
        assertArrayEquals(proto { message(2, item(2, 1)) }, message.toByteArray())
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
    fun aWrittenFieldInANestedMessageSurvivesReEncodingTwoLevelsUp() {
        val input = tree(0, listOf(item(1, 3)))
        val edited = ProtoMessage.edit(input) { reply ->
            reply.message(2)!!.messages(3).single().setVarint(5, 77)
            reply.message(2)!!.addMessage(3, item(2, 0))
        }
        assertArrayEquals(
            proto {
                varint(1, 7)
                message(2) {
                    string(1, "head")
                    message(3, proto { varint(1, 1); string(2, "xxx"); varint(5, 77) })
                    fixed32(9, 0xCAFEBABE.toInt())
                    message(3, item(2, 0))
                }
                fixed64(5, -2L)
                varint(100000, 1)
            },
            edited,
        )
    }

    @Test
    fun aWrittenFieldWhoseLengthCrossesAVarintBoundaryIsEncodedInTheRightWidth() {
        val big = proto { string(1, "x".repeat(300)) }
        val built = ProtoMessage.build { it.addMessage(2, big) }
        assertEquals(1 + 2 + big.size, built.size)
        assertArrayEquals(big, ProtoMessage.parse(built).message(2)!!.toByteArray())
    }

    @Test
    fun buildOfNothingIsAnEmptyArrayAndWritesNeverTouchTheInput() {
        assertEquals(0, ProtoMessage.build {}.size)
        val input = proto { varint(1, 1) }
        val copy = input.copyOf()
        ProtoMessage.edit(input) { it.setVarint(1, 2); it.addMessage(2, item(1, 1)) }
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
