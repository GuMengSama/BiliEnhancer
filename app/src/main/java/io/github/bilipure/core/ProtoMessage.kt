package io.github.bilipure.core

import java.io.ByteArrayOutputStream

/**
 * A protobuf message split into its fields as they sit on the wire. Fields nobody edits keep their bytes.
 * A nested message is decoded when a rule asks for it, and only a message with a change below it is encoded again.
 */
class ProtoMessage private constructor(private val source: ByteArray, private val start: Int, private val end: Int) {
    private class Field(val number: Int, val wire: Int, val tagStart: Int, val tagEnd: Int, val payloadStart: Int, val end: Int) {
        var child: ProtoMessage? = null
    }

    private val fields: MutableList<Field> = scan()
    private var removedAny = false

    /** The last varint occurrence of [number], as protobuf reads a singular field. Enums and bools are varints. */
    fun varint(number: Int): Long? = lastOf(number, VARINT)?.let { Cursor(source, it.payloadStart, it.end).varint() }

    fun string(number: Int): String? = lastOf(number, LEN)?.let { String(source, it.payloadStart, it.end - it.payloadStart, Charsets.UTF_8) }

    /** True when [number] occurs with any wire type. */
    fun has(number: Int): Boolean = fields.any { it.number == number }

    /** The last occurrence of [number] as a message. Edits on it stick. */
    fun message(number: Int): ProtoMessage? = lastOf(number, LEN)?.let(::decode)

    /** Every occurrence of [number] as a message, in order. Edits on them stick. */
    fun messages(number: Int): List<ProtoMessage> = fields.filter { it.number == number && it.wire == LEN }.map(::decode)

    /** Drops every occurrence of [number]. */
    fun remove(number: Int) {
        removedAny = fields.removeAll { it.number == number } || removedAny
    }

    /** Drops each message occurrence of [number] that [drop] says yes to. */
    fun removeIf(number: Int, drop: (ProtoMessage) -> Boolean) {
        removedAny = fields.removeAll { it.number == number && it.wire == LEN && drop(decode(it)) } || removedAny
    }

    /** The input array itself when nothing below this message changed. */
    fun toByteArray(): ByteArray {
        if (!changed()) return if (start == 0 && end == source.size) source else source.copyOfRange(start, end)
        val out = ByteArrayOutputStream(end - start)
        for (field in fields) {
            val child = field.child
            if (child != null && child.changed()) {
                val body = child.toByteArray()
                out.write(source, field.tagStart, field.tagEnd - field.tagStart)
                writeVarint(out, body.size.toLong())
                out.write(body)
            } else {
                out.write(source, field.tagStart, field.end - field.tagStart)
            }
        }
        return out.toByteArray()
    }

    private fun changed(): Boolean = removedAny || fields.any { it.child?.changed() == true }

    private fun lastOf(number: Int, wire: Int): Field? = fields.lastOrNull { it.number == number && it.wire == wire }

    private fun decode(field: Field): ProtoMessage =
        field.child ?: ProtoMessage(source, field.payloadStart, field.end).also { field.child = it }

    private fun scan(): MutableList<Field> {
        val found = ArrayList<Field>()
        val cursor = Cursor(source, start, end)
        while (cursor.pos < end) {
            val tagStart = cursor.pos
            val tag = cursor.varint()
            val number = tag ushr 3
            require(number in 1..MAX_FIELD_NUMBER) { "field number $number at offset $tagStart" }
            val wire = (tag and 7).toInt()
            val tagEnd = cursor.pos
            var payloadStart = tagEnd
            when (wire) {
                VARINT -> cursor.varint()
                FIXED64 -> cursor.skip(8)
                LEN -> {
                    val length = cursor.varint()
                    payloadStart = cursor.pos
                    cursor.skip(length)
                }
                FIXED32 -> cursor.skip(4)
                START_GROUP, END_GROUP -> throw IllegalArgumentException("group wire type $wire at offset $tagStart")
                else -> throw IllegalArgumentException("wire type $wire at offset $tagStart")
            }
            found.add(Field(number.toInt(), wire, tagStart, tagEnd, payloadStart, cursor.pos))
        }
        return found
    }

    private class Cursor(private val bytes: ByteArray, var pos: Int, private val limit: Int) {
        fun varint(): Long {
            var result = 0L
            for (shift in 0..63 step 7) {
                require(pos < limit) { "truncated varint at offset $pos" }
                val b = bytes[pos++].toInt()
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b >= 0) return result
            }
            throw IllegalArgumentException("varint longer than 10 bytes before offset $pos")
        }

        fun skip(count: Long) {
            require(count in 0..(limit - pos).toLong()) { "$count bytes wanted at offset $pos, ${limit - pos} left" }
            pos += count.toInt()
        }
    }

    companion object {
        private const val VARINT = 0
        private const val FIXED64 = 1
        private const val LEN = 2
        private const val START_GROUP = 3
        private const val END_GROUP = 4
        private const val FIXED32 = 5
        private const val MAX_FIELD_NUMBER = (1L shl 29) - 1

        /** Throws [IllegalArgumentException] on truncated or overlong data, field number 0 and group wire types. */
        fun parse(bytes: ByteArray): ProtoMessage = ProtoMessage(bytes, 0, bytes.size)

        /** Parses [bytes], runs [block] on the message and returns the result: [bytes] itself when [block] changed nothing. */
        fun edit(bytes: ByteArray, block: (ProtoMessage) -> Unit): ByteArray = parse(bytes).also(block).toByteArray()

        private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
            var rest = value
            while ((rest and 0x7FL.inv()) != 0L) {
                out.write(((rest and 0x7F) or 0x80).toInt())
                rest = rest ushr 7
            }
            out.write(rest.toInt())
        }
    }
}
