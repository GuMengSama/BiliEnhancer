package io.github.bilienhancer.hook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.MineIcons
import java.io.ByteArrayOutputStream

/** One icon the module app should show, named by its [MineIcons] key. */
sealed class MineIconRequest(val key: String) {
    /** A remote image: [key] is its URL. */
    class Remote(url: String) : MineIconRequest(url)

    /** A drawable that ships inside the host. */
    class Resource(key: String, val resId: Int) : MineIconRequest(key)

    /** A host view that was already drawn into [bitmap]. */
    class Picture(key: String, val bitmap: Bitmap) : MineIconRequest(key)
}

/**
 * Sends the icons of the host's Mine page to the module app, which has no network of its own. Each key is tried once per
 * host process, so an icon that fails (offline, 404, too big) does not refetch on every page refresh; a key is tried
 * again only when the host had no application yet. All slow work runs through [dispatch].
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

    /** False for a key that was tried in this process, or is on its way. */
    open fun needs(key: String): Boolean = synchronized(gate) { key !in sent && key !in pending }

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

    private fun sendOne(request: MineIconRequest) {
        var tried = false
        try {
            val app = context()
            if (app != null) {
                tried = true
                val bytes = load(request, app)
                if (bytes != null && bytes.isNotEmpty() && bytes.size <= MineIcons.MAX_BYTES) {
                    deliver(app, request.key, bytes)
                } else {
                    warnOnce(request.key, "mine icon: nothing to send for ${request.key}", null)
                }
            }
        } catch (t: Throwable) {
            warnOnce(request.key, "mine icon: could not send ${request.key}", t)
        } finally {
            synchronized(gate) {
                pending.remove(request.key)
                if (tried) sent.add(request.key)
            }
        }
    }

    private fun warnOnce(key: String, message: String, error: Throwable?) {
        if (synchronized(gate) { warned.add(key) }) log.warn(message, error)
    }

    private companion object {
        fun publish(app: Context, key: String, bytes: ByteArray) {
            val extras = Bundle().apply {
                putString(Contract.EXTRA_MINE_ICON_KEY, key)
                putByteArray(Contract.EXTRA_MINE_ICON_BYTES, bytes)
            }
            app.contentResolver.call(
                Uri.parse("content://${Contract.REPORT_AUTHORITY}"),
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
        }

    private fun drawResource(context: Context, resId: Int): Bitmap? {
        val drawable = context.getDrawable(resId) ?: return null
        val own = drawable.constantState?.newDrawable()?.mutate() ?: drawable
        val bitmap = Bitmap.createBitmap(LOCAL_PX, LOCAL_PX, Bitmap.Config.ARGB_8888)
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
