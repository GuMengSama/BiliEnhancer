package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals

internal fun listFixture(rpc: String, name: String): ByteArray {
    val path = "moss/${rpc.replace('/', '_')}/$name.bin"
    return checkNotNull(RecordingLogger::class.java.classLoader?.getResourceAsStream(path)) { "no test resource $path" }.use { it.readBytes() }
}

internal fun Feature.mossEdit(rpc: String, bytes: ByteArray): ByteArray =
    rules.filterIsInstance<Rule.Moss>().single { it.rpc == rpc }.edit(bytes)

internal fun assertSameBytes(expected: List<ByteArray>, actual: List<ByteArray>) {
    assertEquals(expected.size, actual.size)
    expected.zip(actual).forEach { (e, a) -> assertArrayEquals(e, a) }
}
