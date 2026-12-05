package io.github.bilienhancer.core

data class Locations(
    val apk: String,
    val moduleApk: String,
    val points: Map<String, Location>,
)

sealed interface Location {
    data class Found(val method: DexMethod) : Location

    data class Missed(val reason: String) : Location

    companion object {
        fun ofDescriptor(descriptor: String): Location =
            DexMethod.parse(descriptor)?.let(::Found) ?: Missed("malformed descriptor $descriptor")
    }
}

object LocationsCodec {
    const val HEADER = "bilienhancer-locations/1"
    const val MAX_LINES = 256
    const val MAX_LINE_LENGTH = 4096
    const val MAX_FIELD_LENGTH = 1024

    fun encode(locations: Locations): String = buildList {
        add(HEADER)
        add(Fields.line("apk", locations.apk))
        add(Fields.line("module", locations.moduleApk))
        for ((id, location) in locations.points) {
            add(
                when (location) {
                    is Location.Found -> Fields.line("found", id, location.method.descriptor)
                    is Location.Missed -> Fields.line("missed", id, location.reason)
                },
            )
        }
    }.joinToString("\n")

    fun decode(text: String?): Locations? {
        if (text == null) return null
        val lines = text.split('\n')
        if (lines.first() != HEADER) return null
        var apk = ""
        var moduleApk = ""
        val points = LinkedHashMap<String, Location>()
        for (raw in lines.asSequence().drop(1).take(MAX_LINES)) {
            if (raw.length > MAX_LINE_LENGTH) continue
            val p = Fields.split(raw, MAX_FIELD_LENGTH)
            when (p[0]) {
                "apk" -> if (p.size == 2) apk = p[1]
                "module" -> if (p.size == 2) moduleApk = p[1]
                "found" -> if (p.size == 3) points[p[1]] = Location.ofDescriptor(p[2])
                "missed" -> if (p.size == 3) points[p[1]] = Location.Missed(p[2])
            }
        }
        return if (apk.isEmpty() || moduleApk.isEmpty()) null else Locations(apk, moduleApk, points)
    }
}
