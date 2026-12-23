package io.github.bilienhancer.core

import java.io.ByteArrayOutputStream

/**
 * A protobuf message split into its fields as they sit on the wire. Fields nobody edits keep their bytes.
 * A nested message is decoded when a rule asks for it, and only a message with a change below it is encoded again.
 * A field a rule writes carries its own bytes and reads back like a scanned one.
 */
class ProtoMessage private constructor(private val source: ByteArray, private val start: Int, private val end: Int) {
    private class Field(
        val number: Int,
        val wire: Int,
        val data: ByteArray,
        val tagStart: Int,
        val tagEnd: Int,
        val payloadStart: Int,
        val end: Int,
    ) {
        var child: ProtoMessage? = null
    }

    private val fields: MutableList<Field> = scan()
    private var edited = false

    /** The last varint occurrence of [number], as protobuf reads a singular field. Enums and bools are varints. */
    fun varint(number: Int): Long? = lastOf(number, VARINT)?.let { Cursor(it.data, it.payloadStart, it.end).varint() }

    /** The last bool occurrence of [number]. Any non-zero varint is true, matching protobuf wire semantics. */
    fun bool(number: Int): Boolean? = varint(number)?.let { it != 0L }

    fun string(number: Int): String? = lastOf(number, LEN)?.let(::decodeString)

    /** Every occurrence of [number] as a UTF-8 string, in order. */
    fun strings(number: Int): List<String> = fields.filter { it.number == number && it.wire == LEN }.map(::decodeString)

    /** True when [number] occurs with any wire type. */
    fun has(number: Int): Boolean = fields.any { it.number == number }

    /** The last occurrence of [number] as a message. Edits on it stick. */
    fun message(number: Int): ProtoMessage? = lastOf(number, LEN)?.let(::decode)

    /** Every occurrence of [number] as a message, in order. Edits on them stick. */
    fun messages(number: Int): List<ProtoMessage> = fields.filter { it.number == number && it.wire == LEN }.map(::decode)

    /** Drops every occurrence of [number] and returns how many there were. */
    fun remove(number: Int): Int = dropWhere { it.number == number }

    /** Drops each message occurrence of [number] that [drop] says yes to and returns how many it dropped. */
    fun removeIf(number: Int, drop: (ProtoMessage) -> Boolean): Int = dropWhere { it.number == number && it.wire == LEN && drop(decode(it)) }

    /** Drops each UTF-8 string occurrence of [number] that [drop] says yes to and returns how many it dropped. */
    fun removeStringIf(number: Int, drop: (String) -> Boolean): Int =
        dropWhere { it.number == number && it.wire == LEN && drop(decodeString(it)) }

    private inline fun dropWhere(crossinline drop: (Field) -> Boolean): Int {
        val before = fields.size
        fields.removeAll { drop(it) }
        val dropped = before - fields.size
        if (dropped > 0) edited = true
        return dropped
    }

    /** Drops every occurrence of [number] and appends one varint holding [value]. Nothing changes when that already is the only occurrence. */
    fun setVarint(number: Int, value: Long) {
        val only = fields.singleOrNull { it.number == number }
        if (only != null && only.wire == VARINT && Cursor(only.data, only.payloadStart, only.end).varint() == value) return
        fields.removeAll { it.number == number }
        fields.add(written(number, VARINT) { writeVarint(it, value) })
        edited = true
    }

    /** Drops every occurrence of [number] and appends one UTF-8 string holding [value]. Nothing changes when that already is the only occurrence. */
    fun setString(number: Int, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val only = fields.singleOrNull { it.number == number }
        if (only != null && only.wire == LEN && only.end - only.payloadStart == bytes.size &&
            bytes.indices.all { only.data[only.payloadStart + it] == bytes[it] }
        ) return
        fields.removeAll { it.number == number }
        fields.add(written(number, LEN) { writeVarint(it, bytes.size.toLong()); it.write(bytes) })
        edited = true
    }

    /** Drops every occurrence of [number] and appends one double holding [value]. */
    fun setDouble(number: Int, value: Double) {
        fields.removeAll { it.number == number }
        val bits = java.lang.Double.doubleToLongBits(value)
        fields.add(written(number, FIXED64) { out -> repeat(8) { out.write((bits ushr (8 * it)).toInt()) } })
        edited = true
    }

    /** Appends [number] as one more UTF-8 string. */
    fun addString(number: Int, value: String) = addMessage(number, value.toByteArray(Charsets.UTF_8))

    /** Appends [number] as a length-delimited field whose bytes are [body]. */
    fun addMessage(number: Int, body: ByteArray) {
        fields.add(written(number, LEN) { writeVarint(it, body.size.toLong()); it.write(body) })
        edited = true
    }

    /** The input array itself when nothing below this message changed. */
    fun toByteArray(): ByteArray {
        if (!changed()) return if (start == 0 && end == source.size) source else source.copyOfRange(start, end)
        val out = ByteArrayOutputStream(end - start)
        for (field in fields) {
            val child = field.child
            if (child != null && child.changed()) {
                val body = child.toByteArray()
                out.write(field.data, field.tagStart, field.tagEnd - field.tagStart)
                writeVarint(out, body.size.toLong())
                out.write(body)
            } else {
                out.write(field.data, field.tagStart, field.end - field.tagStart)
            }
        }
        return out.toByteArray()
    }

    private fun changed(): Boolean = edited || fields.any { it.child?.changed() == true }

    private fun lastOf(number: Int, wire: Int): Field? = fields.lastOrNull { it.number == number && it.wire == wire }

    private fun decode(field: Field): ProtoMessage =
        field.child ?: ProtoMessage(field.data, field.payloadStart, field.end).also { field.child = it }

    private fun decodeString(field: Field): String =
        String(field.data, field.payloadStart, field.end - field.payloadStart, Charsets.UTF_8)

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
            found.add(Field(number.toInt(), wire, source, tagStart, tagEnd, payloadStart, cursor.pos))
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

        /** A message made from nothing: what [block] writes on an empty one. */
        fun build(block: (ProtoMessage) -> Unit): ByteArray = edit(ByteArray(0), block)

        private fun written(number: Int, wire: Int, payload: (ByteArrayOutputStream) -> Unit): Field {
            val out = ByteArrayOutputStream()
            writeVarint(out, (number.toLong() shl 3) or wire.toLong())
            payload(out)
            return parse(out.toByteArray()).fields.single()
        }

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
