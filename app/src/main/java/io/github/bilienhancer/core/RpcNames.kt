package io.github.bilienhancer.core

import java.lang.reflect.Field
import java.lang.reflect.Modifier

/**
 * Reads `"$package.$service/$method"` from the host's method descriptor, whose String fields are obfuscated.
 * [calibrate] finds which field is which by value, using a descriptor whose RPC is known.
 */
class RpcNameReader private constructor(
    private val packageName: Field,
    private val service: Field,
    private val method: Field,
) {
    fun read(descriptor: Any): String = "${packageName.get(descriptor)}.${service.get(descriptor)}/${method.get(descriptor)}"

    companion object {
        /** Throws [IllegalStateException] with a readable message when a value is missing or ambiguous. */
        fun calibrate(sample: Any, packageName: String, service: String, method: String): RpcNameReader {
            val strings = sample.javaClass.declaredFields
                .filter { it.type == String::class.java && !Modifier.isStatic(it.modifiers) }
                .onEach { it.isAccessible = true }
            fun find(what: String, value: String): Field {
                val hits = strings.filter { it.get(sample) == value }
                check(hits.size == 1) {
                    val have = strings.joinToString { "${it.name}=${it.get(sample)}" }
                    "${hits.size} String fields of ${sample.javaClass.name} hold $what \"$value\" (fields: $have)"
                }
                return hits[0]
            }
            val fields = listOf(find("package", packageName), find("service", service), find("method", method))
            check(fields.toSet().size == 3) { "package, service and method resolved to the same field in ${sample.javaClass.name}" }
            return RpcNameReader(fields[0], fields[1], fields[2])
        }
    }
}
