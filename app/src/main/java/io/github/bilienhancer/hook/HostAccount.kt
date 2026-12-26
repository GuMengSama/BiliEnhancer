package io.github.bilienhancer.hook

import android.content.Context
import io.github.bilienhancer.core.CdnNodes
import io.github.bilienhancer.core.RegionCdn
import io.github.bilienhancer.core.RegionUnlock
import io.github.bilienhancer.net.CdnHttp
import io.github.bilienhancer.net.RegionHttp

/** The host's signed-in account and its request signer, looked up on each use. */
internal class HostAccount(private val classLoader: ClassLoader, private val context: () -> Context?) {
    /** The full query of [params] with the host's `appkey`, `ts` and `sign`. */
    fun sign(params: Map<String, String>): String {
        val signer = classLoader.load("com.bilibili.nativelibrary.LibBili")
        val appKey = signer.getMethod("getAppKey", String::class.java).invoke(null, params["mobi_app"]) as String
        return checkNotNull(signer.getMethod("signQuery", Map::class.java).invoke(null, params + ("appkey" to appKey))).toString()
    }

    /** Null when signed out, or when the host's account class is not as expected. */
    fun accessKey(): String? = runCatching { ask("getAccessKey") as? String }.getOrNull()

    /** The account's web cookies as a request header. Empty when signed out, or when the host's account class is not as expected. */
    fun cookies(): String = runCatching {
        val saved = checkNotNull(ask("getAccountCookie"))
        val all = saved.javaClass.getField("cookies").get(saved) as List<*>
        val header = LinkedHashMap<String, String>()
        for (cookie in all.filterNotNull()) {
            val (name, value) = listOf("name", "value").map { (cookie.javaClass.getField(it).get(cookie) as? String).orEmpty().trim() }
            if (name.isNotEmpty() && value.isNotEmpty()) header[name] = value
        }
        header.entries.joinToString("; ")
    }.getOrDefault("")

    private fun ask(getter: String): Any? {
        val accounts = classLoader.load("com.bilibili.lib.accounts.BiliAccounts")
        val current = accounts.getMethod("get", Context::class.java).invoke(null, context())
        return accounts.getMethod(getter).invoke(current)
    }
}

/** The web cookies of the account signed in to the host that [app] belongs to. */
internal fun hostCookies(app: Context): String = HostAccount(app.classLoader) { app }.cookies()


/** Lets the rules of this process ask parse servers in the name of the host's account, as long as the feature is [enabled]. */
internal fun startRegionUnlock(classLoader: ClassLoader, hostVersionCode: Long?, enabled: () -> Boolean) {
    val account = HostAccount(classLoader, ReportSender.Companion::currentApplication)
    RegionUnlock.build = hostVersionCode
    RegionUnlock.servers = RegionHttp(enabled, account::sign, account::accessKey)
    RegionCdn.nodes = CdnNodes(CdnHttp())
}
