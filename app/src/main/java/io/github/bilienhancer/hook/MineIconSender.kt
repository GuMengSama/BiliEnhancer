package io.github.bilienhancer.hook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.MineIcons
import java.io.ByteArrayOutputStream
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicBoolean

/** One icon the module app should show, named by its [MineIcons] key. */
sealed class MineIconRequest(val key: String) {
    /** A remote image: [key] is its URL. */
    class Remote(url: String) : MineIconRequest(url)

    /** A drawable that ships inside the host. */
    class Resource(key: String, val resId: Int) : MineIconRequest(key)

    /** A host view that was already drawn into [bitmap]. */
    class Picture(key: String, val bitmap: Bitmap) : MineIconRequest(key)

    /**
     * An icon whose bytes the sender already holds in memory, so there is nothing to draw or fetch again. Read back from
     * the module app when memory let it go.
     */
    class Kept(key: String) : MineIconRequest(key)

    /**
     * An icon this host process has no source for, read back from what the module app stored. When it has none and
     * [orFetch] is set, [key] is a URL to fetch instead.
     */
    class Stored(key: String, val orFetch: Boolean) : MineIconRequest(key)
}

/**
 * Sends the icons of the host's Mine page to the module app, which has no network of its own. Each key is tried once per
 * host process, so an icon that fails (404, too big) does not refetch on every page refresh; a key is tried again only
 * when the host had no application yet or was offline. All slow work runs through [dispatch]. The bytes of the most recent
 * icons that loaded stay in memory, so the in-host editor draws them without a second load.
 */
open class MineIconSender(
    private val log: Logger,
    private val context: () -> Context?,
    private val dispatch: (() -> Unit) -> Unit = { it() },
    private val load: (MineIconRequest, Context) -> ByteArray? = MineIconBytes::of,
    private val deliver: (Context, String, ByteArray) -> Unit = MineIconSender::publish,
) {
    private val gate = Any()
    private val sent = HashSet<String>()
    private val pending = HashSet<String>()
    private val warned = HashSet<String>()
    private val offlineLogged = AtomicBoolean()

    /** The keys of the newest page, once [retain] named them: a send that finishes for a key outside it is not recorded. */
    private var shown: Set<String>? = null
    private val kept = object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?) = size > MAX_KEPT
    }

    /** False for a key that was tried in this process, or is on its way. */
    open fun needs(key: String): Boolean = synchronized(gate) { key !in sent && key !in pending }

    /**
     * Forgets that the keys outside [keys] were sent. The module app drops the icons its newest page no longer shows, so a
     * key that comes back has to go out again.
     */
    open fun retain(keys: Set<String>) {
        synchronized(gate) {
            shown = keys
            sent.retainAll(keys)
        }
    }

    /**
     * Drops what this process sent or kept for [key], so the next request for it loads and goes out again: a top-bar
     * button that now draws differently replaces the picture the module app has.
     */
    open fun forget(key: String) {
        synchronized(gate) {
            sent.remove(key)
            pending.remove(key)
            kept.remove(key)
        }
    }

    open fun send(requests: List<MineIconRequest>) {
        val fresh = synchronized(gate) { requests.filter { it.key !in sent && pending.add(it.key) } }
        if (fresh.isEmpty()) return
        try {
            dispatch { fresh.forEach(::sendOne) }
        } catch (t: Throwable) {
            synchronized(gate) { fresh.forEach { pending.remove(it.key) } }
            warnOnce(fresh.first().key, "mine icon: could not start", t)
        }
    }

    /** The bytes of [key] that loaded earlier in this process, or null. */
    open fun cached(key: String): ByteArray? = synchronized(gate) { kept[key] }

    /**
     * Hands [onReady] the bytes of [key]: from memory when they loaded before, else loaded from [request] (null when the
     * key has no source yet). Always on [dispatch], never on the caller's thread, and null when nothing loads.
     */
    open fun bytes(key: String, request: MineIconRequest?, onReady: (ByteArray?) -> Unit) {
        try {
            dispatch {
                val bytes = try {
                    cached(key) ?: request?.let { context()?.let { app -> loaded(it, app) } }
                } catch (t: Throwable) {
                    warnOnce(key, "mine icon: could not load $key", t)
                    null
                }
                onReady(bytes)
            }
        } catch (t: Throwable) {
            warnOnce(key, "mine icon: could not start", t)
            onReady(null)
        }
    }

    /**
     * [request]'s bytes from memory or [load], kept when they are a usable icon. Null for anything else. A picture is
     * always encoded anew, since it may replace a different one kept under the same key.
     */
    private fun loaded(request: MineIconRequest, app: Context): ByteArray? {
        if (request !is MineIconRequest.Picture) cached(request.key)?.let { return it }
        val bytes = load(request, app)
        if (bytes == null || bytes.isEmpty() || bytes.size > MineIcons.MAX_BYTES) return null
        synchronized(gate) { kept[request.key] = bytes }
        return bytes
    }

    private fun sendOne(request: MineIconRequest) {
        var tried = false
        try {
            val app = context()
            if (app != null) {
                tried = true
                val bytes = loaded(request, app)
                if (bytes != null) {
                    deliver(app, request.key, bytes)
                } else {
                    warnOnce(request.key, "mine icon: nothing to send for ${request.key}", null)
                }
            }
        } catch (_: UnknownHostException) {
            tried = false
            if (offlineLogged.compareAndSet(false, true)) log.info("mine icon: offline, tried again with the next page")
        } catch (t: Throwable) {
            warnOnce(request.key, "mine icon: could not send ${request.key}", t)
        } finally {
            synchronized(gate) {
                pending.remove(request.key)
                if (tried && shown?.contains(request.key) != false) sent.add(request.key)
            }
        }
    }

    private fun warnOnce(key: String, message: String, error: Throwable?) {
        if (synchronized(gate) { warned.add(key) }) log.warn(message, error)
    }

    private companion object {
        const val MAX_KEPT = 64

        fun publish(app: Context, key: String, bytes: ByteArray) {
            val extras = Bundle().apply {
                putString(Contract.EXTRA_MINE_ICON_KEY, key)
                putByteArray(Contract.EXTRA_MINE_ICON_BYTES, bytes)
            }
            app.contentResolver.call(
                "content://${Contract.REPORT_AUTHORITY}".toUri(),
                Contract.METHOD_PUBLISH_MINE_ICON,
                null,
                extras,
            )
        }
    }
}

/** Turns a [MineIconRequest] into image bytes. Runs on the worker. */
internal object MineIconBytes {
    private const val LOCAL_PX = 96

    fun of(request: MineIconRequest, context: Context): ByteArray? =
        when (request) {
            is MineIconRequest.Remote -> MineIconFetch.get(request.key)
            is MineIconRequest.Resource -> png(drawResource(context, request.resId))
            is MineIconRequest.Picture -> png(request.bitmap)
            is MineIconRequest.Kept -> stored(context, request.key)
            is MineIconRequest.Stored -> stored(context, request.key) ?: if (request.orFetch) MineIconFetch.get(request.key) else null
        }

    private fun stored(context: Context, key: String): ByteArray? =
        context.contentResolver.call(
            "content://${Contract.REPORT_AUTHORITY}".toUri(),
            Contract.METHOD_READ_MINE_ICON,
            null,
            Bundle().apply { putString(Contract.EXTRA_MINE_ICON_KEY, key) },
        )?.getByteArray(Contract.EXTRA_MINE_ICON_BYTES)

    private fun drawResource(context: Context, resId: Int): Bitmap? {
        val drawable = context.getDrawable(resId) ?: return null
        val own = drawable.constantState?.newDrawable()?.mutate() ?: drawable
        val bitmap = createBitmap(LOCAL_PX, LOCAL_PX)
        own.setBounds(0, 0, LOCAL_PX, LOCAL_PX)
        own.draw(Canvas(bitmap))
        return bitmap
    }

    private fun png(bitmap: Bitmap?): ByteArray? {
        bitmap ?: return null
        val out = ByteArrayOutputStream()
        return if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) out.toByteArray() else null
    }
}
