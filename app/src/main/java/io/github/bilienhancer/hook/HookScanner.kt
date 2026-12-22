package io.github.bilienhancer.hook

import io.github.bilienhancer.core.LocationsCodec
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.isInstalled
import java.util.concurrent.atomic.AtomicReference

/**
 * Installs the [wanted] points on the caller's thread, which is the host's main thread before its application exists, and
 * the others from [onWorker] once startup is over. A hook costs about 1 ms of cold start whether its feature is on or not.
 */
class HookScanner(
    private val points: List<HookPoint>,
    private val classLoader: ClassLoader,
    private val hostApk: String,
    private val simulatedRename: () -> Set<String>,
    private val locationsText: () -> String?,
    private val send: (answers: String?) -> Unit,
    private val onWorker: (delayMs: Long, Runnable) -> Unit,
    private val wanted: () -> Set<String>,
) {
    private val answered = AtomicReference<String?>()
    private val scannedWith = AtomicReference<String?>()

    fun start(request: String?) {
        answered.set(request)
        val first = wanted() + simulatedRename()
        scan { it.id in first }
        if (request == null && points.all { it.status.isInstalled }) return
        onWorker(STARTUP_DELAY_MS) {
            scan { it.status == PointStatus.Pending }
            if (request != null || points.any { !it.status.isInstalled }) send(request)
        }
    }

    fun onChange(request: String?) {
        val asked = request != null && answered.getAndSet(request) != request
        val located = locationsText() != scannedWith.get() && points.any { !it.status.isInstalled }
        if (asked || located) {
            onWorker(0) {
                scan()
                send(if (asked) request else null)
            }
        } else if (points.any { it.status == PointStatus.Pending }) {
            val now = wanted()
            if (points.any { it.status == PointStatus.Pending && it.id in now }) onWorker(0) { scan { it.id in now } }
        }
    }

    @Synchronized
    private fun scan(which: (HookPoint) -> Boolean = { true }) {
        val text = locationsText()
        scannedWith.set(text)
        val locations = LocationsCodec.decode(text)?.takeIf { it.apk == hostApk }
        val simulated = simulatedRename()
        for (point in points) if (which(point)) point.scan(classLoader, locations, point.id in simulated)
    }

    companion object {
        /**
         * Bilibili's cold start takes about 2 s on the test devices. The first report may start the
         * module app's process, which must not compete with it.
         */
        const val STARTUP_DELAY_MS = 5000L
    }
}
