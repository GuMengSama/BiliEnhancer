package io.github.bilienhancer.hook

import io.github.bilienhancer.core.LocationsCodec
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.Timing
import io.github.bilienhancer.core.isInstalled
import java.util.concurrent.atomic.AtomicReference

/**
 * Installs the [wanted] points on the caller's thread, which is the host's main thread before its application exists, and
 * the others from [onWorker] once startup is over. A hook costs about 1 ms of cold start whether its feature is on or not.
 * [send] reports after a scan, and [snapshot] reports without one.
 */
class HookScanner(
    private val points: List<HookPoint>,
    private val classLoader: ClassLoader,
    private val hostApk: String,
    private val simulatedRename: () -> Set<String>,
    private val locationsText: () -> String?,
    private val send: (answers: String?) -> Unit,
    private val snapshot: (answers: String) -> Unit,
    private val onWorker: (delayMs: Long, Runnable) -> Unit,
    private val wanted: () -> Set<String>,
) {
    private val answered = AtomicReference<String?>()
    private val snapshotAnswered = AtomicReference<String?>()
    private val scannedWith = AtomicReference<String?>()

    /** How long the last scan of each kind took. */
    @Volatile var timings: List<Timing> = emptyList()
        private set

    fun start(request: String?, snapshotRequest: String? = null) {
        answered.set(request)
        snapshotAnswered.set(snapshotRequest)
        val first = wanted() + simulatedRename()
        scan(Timing.Pass.FIRST) { it.id in first }
        if (request == null && snapshotRequest == null && points.all { it.status.isInstalled }) return
        onWorker(STARTUP_DELAY_MS) {
            val waiting = points.any { it.status == PointStatus.Pending }
            if (waiting) scan(Timing.Pass.LATE) { it.status == PointStatus.Pending }
            if (request != null || points.any { !it.status.isInstalled }) send(request)
            // One that was answered before the late points were in is answered again, or the open page would go on showing them as missing.
            val asked = snapshotAnswered.get()
            if (asked != null && (waiting || asked == snapshotRequest)) snapshot(asked)
        }
    }

    fun onChange(request: String?, snapshotRequest: String? = null) {
        if (snapshotRequest != null && snapshotAnswered.getAndSet(snapshotRequest) != snapshotRequest) onWorker(0) { snapshot(snapshotRequest) }
        val asked = request != null && answered.getAndSet(request) != request
        val located = locationsText() != scannedWith.get() && points.any { !it.status.isInstalled }
        if (asked || located) {
            onWorker(0) {
                scan(Timing.Pass.RESCAN)
                send(if (asked) request else null)
            }
        } else if (points.any { it.status == PointStatus.Pending }) {
            val now = wanted()
            if (points.any { it.status == PointStatus.Pending && it.id in now }) onWorker(0) { scan(Timing.Pass.RESCAN) { it.id in now } }
        }
    }

    @Synchronized
    private fun scan(pass: Timing.Pass, which: (HookPoint) -> Boolean = { true }) {
        val text = locationsText()
        scannedWith.set(text)
        val locations = LocationsCodec.decode(text)?.takeIf { it.apk == hostApk }
        val simulated = simulatedRename()
        val begun = System.nanoTime()
        val slow = ArrayList<Timing>()
        for (point in points) if (which(point)) {
            val from = System.nanoTime()
            point.scan(classLoader, locations, point.id in simulated)
            val micros = (System.nanoTime() - from) / 1000
            if (micros >= Timing.SLOW_MICROS) slow.add(Timing(pass, point.id, micros))
        }
        val whole = Timing(pass, null, (System.nanoTime() - begun) / 1000)
        timings = timings.filter { it.pass != pass } + whole + slow.sortedByDescending { it.micros }.take(Timing.SLOWEST)
    }

    companion object {
        /**
         * Bilibili's cold start takes about 2 s on the test devices. The first report may start the
         * module app's process, which must not compete with it.
         */
        const val STARTUP_DELAY_MS = 5000L
    }
}
