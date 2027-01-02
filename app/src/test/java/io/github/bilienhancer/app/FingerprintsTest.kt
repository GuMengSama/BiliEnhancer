package io.github.bilienhancer.app

import io.github.bilienhancer.core.AdapterKind
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.LiveDoubleTap
import io.github.bilienhancer.core.Rule
import io.github.bilienhancer.core.LIST_ATTACHED
import io.github.bilienhancer.core.SET_TEXT
import io.github.bilienhancer.core.SettingsPoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.ClassMatcher

class FingerprintsTest {
    /** What the new live room's double tap listener holds in 9.21, and since 9.22. */
    @Suppress("unused") private class LikeListener(private val likes: Any, private var until: Long)
    @Suppress("unused") private class LaterLikeListener(private val likes: Any, private val control: Any, private var until: Long)

    private val hookPointIds: Set<String> =
        AdapterKind.entries.filter { it != AdapterKind.METHOD }.map { it.id }.toSet() +
            Features.all.flatMap { it.rules }.filterIsInstance<Rule.Method>().map { it.point } +
            SettingsPoints.MINE_SECTIONS_UPDATE.id +
            SettingsPoints.BLROUTER_ROUTE_TO.id +
            SettingsPoints.MAIN_FRAME_VIEW_CREATED.id

    @Test
    fun everyBilibiliOwnedHookPointHasOneAndTheLibraryOnesDoNot() {
        assertEquals(hookPointIds - setOf(AdapterKind.REST.id, AdapterKind.KX.id, SET_TEXT.id, LIST_ATTACHED.id), Fingerprints.all.keys)
    }

    @Test
    fun everyFingerprintSerializesToADistinctQuery() {
        val keys = Fingerprints.all.mapValues { (_, fingerprint) -> FindMethod.create().apply(fingerprint).hashKey() }
        assertTrue(keys.toString(), keys.values.all { it.isNotEmpty() })
        assertEquals(keys.toString(), keys.size, keys.values.toSet().size)
    }

    @Test
    fun theLiveDoubleTapListenerMayHoldOneServiceOrTwo() {
        val fields = FindMethod.create().apply(Fingerprints.all.getValue(LiveDoubleTap.newLike.id)).matcher!!.classMatcher!!.fieldsMatcher!!
        for (listener in listOf(LikeListener::class.java, LaterLikeListener::class.java)) {
            val count = listener.declaredFields.size
            assertTrue("$count fields", fields.rangeMatcher?.let { count in it.min..it.max } ?: true)
        }
    }

    @Test
    fun fingerprintsUseOnlyObfuscationResistantAnchors() {
        val hostPrefixes = listOf("tv.danmaku.bili.", "com.bilibili.", "kntr.", "com.bapis.", "defpackage.")
        val offenders = mutableListOf<String>()
        fun checkClass(id: String, where: String, matcher: ClassMatcher?) {
            if (matcher == null) return
            val name = matcher.classNameMatcher?.value
            if (name != null && hostPrefixes.any(name::startsWith)) offenders.add("$id ($where pins $name)")
            checkClass(id, "$where.super", matcher.superClassMatcher)
            matcher.interfacesMatcher?.interfacesMatcher?.forEach { checkClass(id, "$where.iface", it) }
            matcher.allOfMatchers?.forEach { checkClass(id, "$where.allOf", it) }
            matcher.anyOfMatchers?.forEach { checkClass(id, "$where.anyOf", it) }
            matcher.noneOfMatchers?.forEach { checkClass(id, "$where.noneOf", it) }
        }
        for ((id, fingerprint) in Fingerprints.all) {
            val query = FindMethod.create().apply(fingerprint)
            val method = query.matcher
            assertNotNull("$id must declare a MethodMatcher", method)
            method!!
            query.searchPackages?.filter { pkg -> hostPrefixes.any { p -> "$pkg.".startsWith(p) } }
                ?.forEach { offenders.add("$id (searchPackages pins $it)") }
            val methodName = method.nameMatcher?.value
            if (methodName != null && methodName.length <= 2) {
                offenders.add("$id (pins short obfuscated method name '$methodName')")
            }
            checkClass(id, "declaredClass", method.classMatcher)
            checkClass(id, "returnType", method.returnTypeMatcher)
            method.paramsMatcher?.paramsMatcher?.forEachIndexed { idx, param ->
                checkClass(id, "param[$idx]", param?.typeMatcher)
            }
        }
        assertTrue("fingerprints must not depend on R8-renameable host names: $offenders", offenders.isEmpty())
    }
}
