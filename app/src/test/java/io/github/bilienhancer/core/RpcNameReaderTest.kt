package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RpcNameReaderTest {
    /** Same shape as the host's descriptor: obfuscated String fields in an arbitrary order, mixed with other types. */
    @Suppress("unused")
    class Descriptor(
        private val zq: String, private val a: String, private val b: String, private val n: Int,
        private val c: String, private val d: String, private val e: String,
    ) {
        companion object {
            const val STATIC = "Dynamic"
        }
    }

    private fun dynAll() = Descriptor(
        zq = "bilibili.app.dynamic.v2.DynAllReq",
        a = "Dynamic",
        b = "bilibili.app.dynamic.v2",
        n = 5,
        c = "DynAll",
        d = "com.bapis.bilibili.app.dynamic.v2.DynAllReq",
        e = "BAPIAppDynamicV2DynAllReq",
    )

    private fun calibrated() = RpcNameReader.calibrate(dynAll(), "bilibili.app.dynamic.v2", "Dynamic", "DynAll")

    @Test
    fun readsTheKnownDescriptor() {
        assertEquals("bilibili.app.dynamic.v2.Dynamic/DynAll", calibrated().read(dynAll()))
    }

    @Test
    fun readsAnotherDescriptorOfTheSameClass() {
        val other = Descriptor("x", "Search", "bilibili.polymer.app.search.v1", 1, "SearchAll", "y", "z")
        assertEquals("bilibili.polymer.app.search.v1.Search/SearchAll", calibrated().read(other))
    }

    @Test
    fun failsClearlyWhenAValueIsMissing() {
        try {
            RpcNameReader.calibrate(dynAll(), "bilibili.app.dynamic.v2", "Dynamic", "NoSuchMethod")
            fail()
        } catch (e: IllegalStateException) {
            assertTrue(e.message, "0 String fields" in e.message!! && "NoSuchMethod" in e.message!!)
        }
    }

    @Test
    fun failsClearlyWhenAValueIsAmbiguous() {
        val twice = Descriptor("Dynamic", "Dynamic", "p", 0, "m", "x", "y")
        try {
            RpcNameReader.calibrate(twice, "p", "Dynamic", "m")
            fail()
        } catch (e: IllegalStateException) {
            assertTrue(e.message, "2 String fields" in e.message!!)
        }
    }

    @Test
    fun failsWhenTwoRolesShareOneField() {
        val same = Descriptor("a", "x", "y", 0, "z", "w", "v")
        try {
            RpcNameReader.calibrate(same, "a", "a", "a")
            fail()
        } catch (e: IllegalStateException) {
            assertTrue(e.message, "same field" in e.message!!)
        }
    }
}
