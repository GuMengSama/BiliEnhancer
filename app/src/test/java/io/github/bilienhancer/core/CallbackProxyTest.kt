package io.github.bilienhancer.core

import io.github.bilienhancer.fakehost.MossCallback
import io.github.bilienhancer.fakehost.RecordingCallback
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
    fun defaultMethodOverriddenByTheOriginalReachesTheOverride() {
        val original = object : MossCallback {
            override fun a(bytes: ByteArray): Long = bytes.size.toLong()
            override fun onError(error: String?) {}
            override fun onNext(bytes: ByteArray) {}
        }
        assertEquals(3L, wrap(original) { it }.a(byteArrayOf(1, 2, 3)))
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
}
