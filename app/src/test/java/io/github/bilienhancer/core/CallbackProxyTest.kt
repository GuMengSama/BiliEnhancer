package io.github.bilienhancer.core

import io.github.bilienhancer.fakehost.MossCallback
import io.github.bilienhancer.fakehost.RecordingCallback
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Uses a Java interface with default methods, as the host's callback is. */
class CallbackProxyTest {
    private fun wrap(original: MossCallback, rewrite: (ByteArray) -> ByteArray) =
        CallbackProxy.wrapOnNext(MossCallback::class.java, original, rewrite)

    @Test
    fun onNextGoesThroughRewrite() {
        val original = RecordingCallback()
        wrap(original) { it + 7 }.onNext(byteArrayOf(1, 2))
        assertEquals(1, original.replies.size)
        assertArrayEquals(byteArrayOf(1, 2, 7), original.replies[0])
    }

    @Test
    fun everyOtherMethodForwardsUnchanged() {
        val original = RecordingCallback()
        val proxy = wrap(original) { it + 7 }
        proxy.onError("e")
        proxy.onCompleted()
        proxy.onUpstreamAck(5L)
        proxy.onValid()
        assertEquals(listOf("e"), original.errors)
        assertEquals(1, original.completed)
        assertTrue(original.replies.isEmpty())
    }

    @Test
    fun defaultMethodNotOverriddenByTheOriginalStillWorks() {
        assertEquals(0L, wrap(RecordingCallback()) { it }.a(byteArrayOf(1)))
    }

    @Test
    fun defaultMethodOverriddenByTheOriginalReachesTheOverride() {
        val original = object : MossCallback {
            override fun a(bytes: ByteArray): Long = bytes.size.toLong()
            override fun onError(error: String?) {}
            override fun onNext(bytes: ByteArray) {}
        }
        assertEquals(3L, wrap(original) { it }.a(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun objectMethodsForwardToTheOriginal() {
        val original = RecordingCallback()
        val proxy = wrap(original) { it }
        assertEquals(original.toString(), proxy.toString())
        assertEquals(original.hashCode(), proxy.hashCode())
    }

    @Test
    fun throwingRewriteForwardsTheOriginalBytes() {
        val original = RecordingCallback()
        val bytes = byteArrayOf(9)
        wrap(original) { error("bad rule") }.onNext(bytes)
        assertSame(bytes, original.replies[0])
    }

    @Test
    fun exceptionsFromTheOriginalSurfaceUnwrapped() {
        val original = object : MossCallback {
            override fun onNext(bytes: ByteArray) = throw IllegalStateException("downstream")
            override fun onError(error: String?) {}
        }
        try {
            wrap(original) { it }.onNext(byteArrayOf())
            fail()
        } catch (e: IllegalStateException) {
            assertEquals("downstream", e.message)
        }
    }

    @Test
    fun recognisesItsOwnProxiesOnly() {
        val original = RecordingCallback()
        assertTrue(CallbackProxy.isWrapped(wrap(original) { it }))
        assertFalse(CallbackProxy.isWrapped(original))
        assertFalse(CallbackProxy.isWrapped(null))
        val foreign = java.lang.reflect.Proxy.newProxyInstance(
            MossCallback::class.java.classLoader, arrayOf(MossCallback::class.java),
        ) { _, _, _ -> null }
        assertFalse(CallbackProxy.isWrapped(foreign))
    }

    @Test
    fun rejectsNonInterfaces() {
        try {
            CallbackProxy.wrapOnNext(RecordingCallback::class.java, RecordingCallback()) { it }
            fail()
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("not an interface"))
        }
    }
}
