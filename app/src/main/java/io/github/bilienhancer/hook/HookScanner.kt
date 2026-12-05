package io.github.bilienhancer.hook

import io.github.bilienhancer.core.LocationsCodec
import io.github.bilienhancer.core.isInstalled
import java.util.concurrent.atomic.AtomicReference

class HookScanner(
    private val points: List<HookPoint>,
    private val classLoader: ClassLoader,
    private val hostApk: String,
    private val simulatedRename: () -> Set<String>,
    private val locationsText: () -> String?,
    private val send: (answers: String?) -> Unit,
    private val onWorker: (delayMs: Long, Runnable) -> Unit,
) {
    private val answered = AtomicReference<String?>()
    private val scannedWith = AtomicReference<String?>()

    fun start(request: String?) {
        answered.set(request)
        scan()
        if (request != null || points.any { !it.status.isInstalled }) {
            onWorker(STARTUP_DELAY_MS) { send(request) }
        }
    }

    fun onChange(request: String?) {
        val asked = request != null && answered.getAndSet(request) != request
        val located = locationsText() != scannedWith.get() && points.any { !it.status.isInstalled }
        if (!asked && !located) return
        onWorker(0) {
            scan()
            send(if (asked) request else null)
        }
    }

    @Synchronized
    fun scan() {
        val text = locationsText()
        scannedWith.set(text)
        val locations = LocationsCodec.decode(text)?.takeIf { it.apk == hostApk }
        val simulated = simulatedRename()
        for (point in points) point.scan(classLoader, locations, point.id in simulated)
    }

    companion object {
        /**
         * Bilibili's cold start takes about 2 s on the test devices (MEASUREMENTS.md). The first report may start the
         * module app's process, which must not compete with it.
         */
        const val STARTUP_DELAY_MS = 5000L
    }
}
