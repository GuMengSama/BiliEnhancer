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
    fun accessKey(): String? = runCatching {
        val accounts = classLoader.load("com.bilibili.lib.accounts.BiliAccounts")
        val account = accounts.getMethod("get", Context::class.java).invoke(null, context())
        accounts.getMethod("getAccessKey").invoke(account) as? String
    }.getOrNull()
}

/** Lets the rules of this process ask parse servers in the name of the host's account, as long as the feature is [enabled]. */
internal fun startRegionUnlock(classLoader: ClassLoader, hostVersionCode: Long?, enabled: () -> Boolean) {
    val account = HostAccount(classLoader, ReportSender.Companion::currentApplication)
    RegionUnlock.build = hostVersionCode
    RegionUnlock.servers = RegionHttp(enabled, account::sign, account::accessKey)
    RegionCdn.nodes = CdnNodes(CdnHttp())
}
