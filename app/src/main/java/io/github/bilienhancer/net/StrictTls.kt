package io.github.bilienhancer.net

import java.net.HttpURLConnection
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory

/** The host's SDKs replace the process-wide TLS defaults with ones that trust any server. This puts the system's checks back. */
internal object StrictTls {
    private val trusted: SSLSocketFactory by lazy { SSLContext.getInstance("TLS").apply { init(null, null, null) }.socketFactory }
    private val verifier: HostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()

    /** Must run before the host's SDKs do: loading this object is what keeps the verifier they replace. */
    fun capture() = Unit

    fun protect(connection: HttpURLConnection) {
        if (connection !is HttpsURLConnection) return
        connection.sslSocketFactory = trusted
        connection.hostnameVerifier = verifier
    }
}
