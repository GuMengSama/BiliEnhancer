package io.github.bilienhancer.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.MineSnapshotCodec
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

object MineSnapshotStore {
    private const val TAG = Contract.LOG_TAG
    private const val FILE = "mine_snapshot.json"

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private var loaded = false
    private var current: MineSnapshot? = null

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    @Synchronized
    fun read(context: Context): MineSnapshot? {
        if (!loaded) {
            current = readFrom(File(context.filesDir, FILE))
            loaded = true
        }
        return current
    }

    @Synchronized
    fun put(context: Context, snapshot: MineSnapshot) {
        current = snapshot
        loaded = true
        try {
            writeTo(File(context.filesDir, FILE), snapshot)
        } catch (t: Throwable) {
            Log.w(TAG, "mine snapshot not stored", t)
        }
        main.post { listeners.forEach { it() } }
    }

    internal fun readFrom(file: File): MineSnapshot? =
        try {
            file.takeIf { it.isFile }?.readText()?.let(MineSnapshotCodec::decode)
        } catch (t: Throwable) {
            Log.w(TAG, "stored mine snapshot unreadable", t)
            null
        }

    internal fun writeTo(file: File, snapshot: MineSnapshot) {
        val parent = file.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(MineSnapshotCodec.encode(snapshot))
        check(tmp.renameTo(file)) { "cannot replace $file" }
    }
}