package io.github.bilipure.app

/** Where a request for a fresh report from the host stands. The request is a nonce, and the host answers it by echoing it. */
sealed interface Rescan {
    data object Idle : Rescan

    /** [nonce] is written, and the host has [TIMEOUT_MS] to answer it. */
    data class Waiting(val nonce: String) : Rescan

    /** The host did not answer [nonce] in time. This stays until a report answers it, because the host may only be frozen. */
    data class NoAnswer(val nonce: String) : Rescan

    /** [Idle] once [report] answers the request in flight. */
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
