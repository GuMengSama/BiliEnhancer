package io.github.bilienhancer.app

import android.os.Bundle
import android.os.RemoteException
import io.github.libxposed.service.XposedService
import java.lang.reflect.Proxy

/** The framework behind the module app's real remote preferences. [stored] is what Bilibili would read. */
class FakeFramework(vararg stored: Pair<String, Any>) {
    val stored = HashMap(stored.toMap())

    /** Makes every write fail, as when the framework goes away under the app. */
    @Volatile var refuses = false

    private val service = run {
        val type = Class.forName("io.github.libxposed.service.IXposedService")
        val binder = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            when (method.name) {
                "getApiVersion" -> 102
                "getFrameworkName" -> "test"
                "getFrameworkVersion" -> "1"
                "requestRemotePreferences" -> Bundle().apply { putSerializable("map", HashMap(this@FakeFramework.stored)) }
                "updateRemotePreferences" -> update(args[1] as Bundle)
                else -> null
            }
        }
        XposedService::class.java.getDeclaredConstructor(type).apply { isAccessible = true }.newInstance(binder)
    }

    fun connect() = ConfigChannel.onServiceBind(service)

    fun disconnect() = ConfigChannel.onServiceDied(service)

    @Suppress("DEPRECATION", "UNCHECKED_CAST")
    private fun update(change: Bundle) {
        if (refuses) throw RemoteException("gone")
        synchronized(stored) {
            (change.getSerializable("delete") as Set<String>).forEach(stored::remove)
            stored.putAll(change.getSerializable("put") as Map<String, Any>)
        }
    }
}
