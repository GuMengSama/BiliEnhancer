package io.github.bilipure.core

import java.io.ByteArrayOutputStream

/** Test-only protobuf writer, so a fixture never goes through the encoder under test. */
class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun varint(number: Int, value: Long) = apply {
        tag(number, 0)
        rawVarint(value)
    }

    fun string(number: Int, value: String) = message(number, value.toByteArray())

    fun message(number: Int, body: ByteArray) = apply {
        tag(number, 2)
        rawVarint(body.size.toLong())
        out.write(body)
    }

    fun message(number: Int, build: ProtoWriter.() -> Unit) = message(number, proto(build))

    fun fixed32(number: Int, value: Int) = apply {
        tag(number, 5)
        repeat(4) { out.write(value ushr (8 * it)) }
    }

    fun fixed64(number: Int, value: Long) = apply {
        tag(number, 1)
        repeat(8) { out.write((value ushr (8 * it)).toInt()) }
    }

    /** Bytes as they are, for malformed and non-minimal input. */
    fun raw(vararg bytes: Int) = apply { bytes.forEach(out::write) }

    fun toByteArray(): ByteArray = out.toByteArray()

    private fun tag(number: Int, wire: Int) = rawVarint((number.toLong() shl 3) or wire.toLong())

    private fun rawVarint(value: Long) {
        var rest = value
        while ((rest and 0x7FL.inv()) != 0L) {
            out.write(((rest and 0x7F) or 0x80).toInt())
            rest = rest ushr 7
        }
        out.write(rest.toInt())
    }
}

fun proto(build: ProtoWriter.() -> Unit): ByteArray = ProtoWriter().apply(build).toByteArray()
