package io.github.bilipure.hook

import io.github.bilipure.core.PointStatus
import java.util.concurrent.atomic.AtomicReference

class HookScanner(
    private val points: List<HookPoint>,
    private val classLoader: ClassLoader,
    private val simulatedNotFound: () -> Set<String>,
    private val send: (answers: String?) -> Unit,
    private val onWorker: (delayMs: Long, Runnable) -> Unit,
) {
    private val answered = AtomicReference<String?>()

    fun start(request: String?) {
        answered.set(request)
        scan()
        if (request != null || points.any { it.status != PointStatus.Installed }) {
            onWorker(STARTUP_DELAY_MS) { send(request) }
        }
    }

    fun onRequest(request: String?) {
        if (request == null || answered.getAndSet(request) == request) return
        onWorker(0) {
            scan()
            send(request)
        }
    }

    @Synchronized
    fun scan() {
        val simulated = simulatedNotFound()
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
