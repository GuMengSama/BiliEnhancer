package io.github.bilipure.hook

import io.github.bilipure.core.PointStatus
import java.util.concurrent.atomic.AtomicReference

/**
 * Scans the hook points and decides when the host reports to the module app. [faults] names the points a debug
 * build scans as not found. [send] builds a report that answers the request it is given and sends it. [later] runs a
 * task after a delay on one background thread, so a scan never runs on the host's threads after startup.
 */
class HookScanner(
    private val points: List<HookPoint>,
    private val classLoader: ClassLoader,
    private val faults: () -> Set<String>,
    private val send: (answers: String) -> Unit,
    private val later: (delayMs: Long, Runnable) -> Unit,
) {
    private val answered = AtomicReference<String?>()

    /**
     * Startup. Scans on the caller's thread, so the hooks are in before the host runs. Sends a report after
     * [STARTUP_DELAY_MS] when [request] is set or a point is not installed.
     */
    fun start(request: String?) {
        answered.set(request)
        scan()
        if (request != null || points.any { it.status != PointStatus.Installed }) {
            later(STARTUP_DELAY_MS) { send(request.orEmpty()) }
        }
    }

    /** A change of the request preference. A new request is scanned again and answered once. The same request, or none, does nothing. */
    fun onRequest(request: String?) {
        if (request == null || answered.getAndSet(request) == request) return
        later(0) {
            scan()
            send(request)
        }
    }

    /** Scans every point, with the debug faults applied. An installed point stays as it is. */
    @Synchronized
    fun scan() {
        val simulated = faults()
        for (point in points) point.scan(classLoader, point.id in simulated)
    }

    companion object {
        /**
         * Bilibili's cold start takes about 2 s on the test devices (MEASUREMENTS.md). The first report may start the
         * module app's process, which must not compete with it.
         */
        const val STARTUP_DELAY_MS = 5000L
    }
}
