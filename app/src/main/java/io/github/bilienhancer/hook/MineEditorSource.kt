package io.github.bilienhancer.hook

import android.graphics.Bitmap
import io.github.bilienhancer.core.MineSnapshot

/** What the in-host Mine page editor reads from the page the host built. Both calls are safe on the main thread. */
interface MineEditorSource {
    /** The page as the host last built it in this process, or null before the first build. */
    fun snapshot(): MineSnapshot?

    /** Hands [onReady], on the main thread, the page the module app stored from an earlier run, or null when it has none. */
    fun stored(onReady: (MineSnapshot?) -> Unit)

    /** Hands [onReady], on the main thread, the picture for a [io.github.bilienhancer.core.MineIcons] key, or null when there is none. */
    fun icon(key: String, onReady: (Bitmap?) -> Unit)
}
