package io.github.bilienhancer.core

import io.github.bilienhancer.fakehost.MossCallback
import io.github.bilienhancer.fakehost.RecordingCallback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Uses a Java interface with default methods, as the host's callback is. */
class CallbackProxyTest {
    private fun wrap(original: MossCallback, rewrite: (ByteArray) -> ByteArray) =
        CallbackProxy.wrapOnNext(MossCallback::class.java, original, rewrite = rewrite)

    @Test
    fun defaultMethodOverriddenByTheOriginalReachesTheOverride() {
        val original = object : MossCallback {
            override fun a(bytes: ByteArray): Long = bytes.size.toLong()
            override fun onError(error: Exception?) {}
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
    fun aRecoveredErrorArrivesAsAReplyAndOneEndOfTheCall() {
        val original = RecordingCallback()
        val refusal = IllegalStateException("-404")
        val wrapped = CallbackProxy.wrapOnNext(MossCallback::class.java, original, { if (it === refusal) byteArrayOf(7) else null }) { it }

        wrapped.onError(refusal)
        assertEquals(1, original.completed)
        wrapped.onCompleted()

        assertEquals(listOf<Byte>(7), original.replies.single().toList())
        assertEquals(1, original.completed)
        assertTrue(original.errors.isEmpty())
    }

    @Test
    fun anErrorNothingRecoversOrWhoseRecoveryThrowsIsForwarded() {
        val original = RecordingCallback()
        val refusal = IllegalStateException("-404")

        wrap(original) { it }.onError(refusal)
        CallbackProxy.wrapOnNext(MossCallback::class.java, original, { error("bad rule") }) { it }.onError(refusal)

        assertEquals(listOf<Exception>(refusal, refusal), original.errors)
        assertTrue(original.replies.isEmpty())
        assertEquals(0, original.completed)
    }

    @Test
    fun aCallThatNeverEndsIsGivenUp() {
        assertNull(CallbackProxy.await(MossCallback::class.java, RecordingCallback(), timeoutMs = 20) {})
    }

    @Test
    fun exceptionsFromTheOriginalSurfaceUnwrapped() {
        val original = object : MossCallback {
            override fun onNext(bytes: ByteArray) = throw IllegalStateException("downstream")
            override fun onError(error: Exception?) {}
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
