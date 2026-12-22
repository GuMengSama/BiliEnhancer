package io.github.bilienhancer.app

import android.util.Log
import io.github.bilienhancer.core.Contract
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.BatchFindClassUsingStrings
import org.luckypray.dexkit.query.BatchFindMethodUsingStrings
import org.luckypray.dexkit.query.FindClass
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.StringMatchersGroup
import org.luckypray.dexkit.query.matchers.base.StringMatcher
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.MethodData

/**
 * Answers each fingerprint as [DexKitBridge.findMethod] would, but resolves the string anchors of all of them in two passes
 * over the APK and then searches only what they leave. Alone, a query that names no method checks the declaring class of
 * every method in the APK, 100 to 500 ms each.
 */
class FingerprintFinder(private val bridge: DexKitBridge, fingerprints: Map<String, Fingerprint>) {
    private val queries = fingerprints.mapValues { (_, fingerprint) -> FindMethod.create().apply(fingerprint) }
    private val owners = HashMap<String, List<ClassData>>()

    private val classesByString: Map<String, List<ClassData>> =
        batch({ it.matcher?.classMatcher?.usingStringsMatcher }) { bridge.batchFindClassUsingStrings(BatchFindClassUsingStrings.create().groups(it)) }

    private val methodsByString: Map<String, List<MethodData>> =
        batch({ it.matcher?.usingStringsMatcher }) { bridge.batchFindMethodUsingStrings(BatchFindMethodUsingStrings.create().groups(it)) }

    /** The descriptors of the methods that match the fingerprint of [id]. */
    fun find(id: String): List<String> {
        val query = queries.getValue(id)
        val methods = methodsByString[id]
        val classes = classesByString[id] ?: if (methods == null) ownersOf(query) else null
        if (methods?.isEmpty() == true || classes?.isEmpty() == true) return emptyList()
        if (methods != null) query.searchInMethod(methods) else if (classes != null) query.searchInClass(classes)
        return bridge.findMethod(query).map { it.descriptor }
    }

    /** The classes the declaring class matcher of [query] leaves, or null when the method's name narrows it faster. */
    private fun ownersOf(query: FindMethod): List<ClassData>? {
        val matcher = query.matcher ?: return null
        val owner = matcher.classMatcher ?: return null
        if (matcher.nameMatcher != null) return null
        val find = FindClass.create().matcher(owner)
        return owners.getOrPut(find.hashKey()) { bridge.findClass(find) }
    }

    /** A failed batch leaves its queries unlimited, so they run slower instead of failing together. */
    private fun <T> batch(
        strings: (FindMethod) -> List<StringMatcher>?,
        run: (List<StringMatchersGroup>) -> Map<String, List<T>>,
    ): Map<String, List<T>> {
        val groups = queries.mapNotNull { (id, query) -> strings(query)?.takeIf { it.isNotEmpty() }?.let { StringMatchersGroup(id, it) } }
        if (groups.isEmpty()) return emptyMap()
        return try {
            run(groups)
        } catch (t: Throwable) {
            Log.w(Contract.LOG_TAG, "locations: batch query failed, searching without it", t)
            emptyMap()
        }
    }
}
