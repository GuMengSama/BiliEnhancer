package io.github.bilienhancer.app

sealed interface Rescan {
    data object Idle : Rescan

    data class Waiting(val nonce: String) : Rescan

    /** The host did not answer [nonce] in time. This stays until a report answers it, because the host may only be frozen. */
    data class NoAnswer(val nonce: String) : Rescan

    fun answeredBy(report: StoredReport?): Rescan {
        val pending = when (this) {
            Idle -> return this
            is Waiting -> nonce
            is NoAnswer -> nonce
        }
        return if (report?.diagnostics?.answers == pending) Idle else this
    }

    fun timedOut(): Rescan = if (this is Waiting) NoAnswer(nonce) else this

    companion object {
        const val TIMEOUT_MS = 5000L
    }
}
