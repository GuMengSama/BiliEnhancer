package io.github.bilienhancer.net

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.net.InetSocketAddress
import java.net.URL
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import org.junit.Assert.assertEquals

/**
 * Runs [block] with the address of a server whose certificate nobody signed, and the paths asked of it, while the process
 * trusts every certificate. Bilibili's crash reporter and cloud-game SDK install such process-wide TLS defaults.
 */
internal fun withSelfSignedServer(folder: File, block: (url: String, requests: List<String>) -> Unit) {
    StrictTls.capture()
    val store = File(folder, "self-signed.p12")
    val made = ProcessBuilder(
        "${System.getProperty("java.home")}/bin/keytool", "-genkeypair", "-keystore", store.path, "-storetype", "PKCS12",
        "-storepass", "password", "-alias", "a", "-keyalg", "RSA", "-dname", "CN=127.0.0.1", "-ext", "SAN=ip:127.0.0.1",
    ).redirectErrorStream(true).start()
    assertEquals(made.inputStream.bufferedReader().readText(), 0, made.waitFor())
    val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
        init(KeyStore.getInstance(store, "password".toCharArray()), "password".toCharArray())
    }
    val requests = CopyOnWriteArrayList<String>()
    val server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        httpsConfigurator = HttpsConfigurator(SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) })
        createContext("/") {
            requests += it.requestURI.path
            it.sendResponseHeaders(206, 2)
            it.responseBody.use { body -> body.write("{}".toByteArray()) }
        }
        start()
    }
    val sockets = HttpsURLConnection.getDefaultSSLSocketFactory()
    val verifier = HttpsURLConnection.getDefaultHostnameVerifier()
    val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
    try {
        val url = "https://127.0.0.1:${server.address.port}"
        HttpsURLConnection.setDefaultSSLSocketFactory(SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), null) }.socketFactory)
        HttpsURLConnection.setDefaultHostnameVerifier { _, _ -> true }
        assertEquals("the defaults do trust it", "{}", URL("$url/").readText())
        requests.clear()

        block(url, requests)
    } finally {
        HttpsURLConnection.setDefaultSSLSocketFactory(sockets)
        HttpsURLConnection.setDefaultHostnameVerifier(verifier)
        server.stop(0)
    }
}
