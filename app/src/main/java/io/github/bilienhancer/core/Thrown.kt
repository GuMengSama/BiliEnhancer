package io.github.bilienhancer.core

/**
 * An error that stopped [where], a [feature] or a step of the [start], at [at] in epoch milliseconds. [frames] are the
 * lines of its stack trace, causes included, as `retrace` reads them.
 */
data class Thrown(val where: String, val error: String, val frames: List<String>, val at: Long) {
    val isStart: Boolean get() = where.startsWith(START)

    /** Which of the module's two programs threw, null when no frame is the module's. Each has a mapping file of its own. */
    val program: Program? get() = Program.entries.firstOrNull { program -> frames.any { "(${program.source}:" in it } }

    /** The same after a trip through a file or another process, where anything could have been put in its place. */
    fun checked(redact: (String) -> String = { Redact.message(it) }): Thrown =
        copy(where = redact(where), error = redact(error), frames = frames.map { if (FRAME.matches(it)) it else causeOf(it, redact) })

    companion object {
        private const val START = "start"
        private const val CAUSE = "Caused by: "
        private const val MAX_FRAMES = 30
        private const val MAX_CAUSE_FRAMES = 12
        private const val MAX_CAUSES = 3
        private val FRAME = Regex("at [\\w.$<>/@+-]+\\([\\w.$ -]*(?::\\d+)?\\)")
        private val CAUSE_LINE = Regex("$CAUSE([\\w.$]+)(?:: (.*))?", RegexOption.DOT_MATCHES_ALL)

        /** Errors whose message only names classes, members, indices or types. */
        private val STRUCTURAL = setOf(
            "ClassNotFoundException", "NoSuchMethodException", "NoSuchFieldException", "IllegalAccessException", "ClassCastException",
            "NullPointerException", "IndexOutOfBoundsException", "ArrayIndexOutOfBoundsException", "StringIndexOutOfBoundsException",
            "NoClassDefFoundError", "NoSuchMethodError", "NoSuchFieldError", "AbstractMethodError", "IncompatibleClassChangeError",
            "IllegalAccessError", "VerifyError", "UnsatisfiedLinkError", "OutOfMemoryError", "StackOverflowError",
        )

        fun feature(key: String, error: Throwable, redact: (String) -> String) = of("feature $key", error, redact)

        /** [step] is empty when nothing of the module started. */
        fun start(step: String, error: Throwable, redact: (String) -> String = { Redact.message(it) }) = of("$START $step".trim(), error, redact)

        fun of(where: String, error: Throwable, redact: (String) -> String = { Redact.message(it) }) =
            Thrown(where, describe(error, redact), trace(error, redact), System.currentTimeMillis())

        /**
         * The type of [error] and what it says, [redact]ed. Only the module's own words and those that name code are kept: any
         * other message may quote what the person watched, typed or was sent.
         */
        fun describe(error: Throwable, redact: (String) -> String = { Redact.message(it) }): String =
            line(error, error.javaClass.simpleName.ifEmpty { error.javaClass.name }, redact)

        /** The lines of its stack trace, causes included. */
        fun trace(error: Throwable, redact: (String) -> String = { Redact.message(it) }): List<String> {
            val frames = ArrayList<String>()
            error.stackTrace.take(MAX_FRAMES).mapTo(frames) { "at $it" }
            for (cause in generateSequence(error.cause) { it.cause }.take(MAX_CAUSES)) {
                frames.add(CAUSE + line(cause, cause.javaClass.name, redact))
                cause.stackTrace.take(MAX_CAUSE_FRAMES).mapTo(frames) { "at $it" }
            }
            return frames.map { if (it.startsWith(CAUSE) || FRAME.matches(it)) it else "at ***" }
        }

        private fun line(error: Throwable, type: String, redact: (String) -> String): String {
            val message = error.message?.takeIf { it.isNotBlank() && (error.javaClass.simpleName in STRUCTURAL || thrownByModule(error)) }
            return if (message == null) type else "$type: ${redact(message)}"
        }

        private fun thrownByModule(error: Throwable): Boolean =
            error.stackTrace.firstOrNull()?.let { frame -> frame.className.startsWith(MODULE_CODE) || Program.entries.any { it.source == frame.fileName } } == true

        private fun causeOf(line: String, redact: (String) -> String): String {
            val match = CAUSE_LINE.matchEntire(line) ?: return "at ***"
            return CAUSE + match.groupValues[1] + match.groupValues[2].let { if (it.isEmpty()) "" else ": ${redact(it)}" }
        }

        private const val MODULE_CODE = "io.github.bilienhancer."
    }
}

/** The module's code runs as two separately shrunk programs. [source] is what their rules rename every source file to, and [mapping] undoes it. */
enum class Program(val source: String, val mapping: String) {
    HOST("BiliEnhancerHost", "host-mapping.txt"),
    UI("BiliEnhancerUi", "mapping.txt"),
}
