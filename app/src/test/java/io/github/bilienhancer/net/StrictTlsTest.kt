package io.github.bilienhancer.net

import java.io.File
import java.lang.reflect.Proxy
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLClassLoader
import javax.net.ssl.HttpsURLConnection
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class StrictTlsTest {
    /** In a class loader of its own, since the first use in a process is what counts. */
    @Test
    fun theVerifierIsTheOneFromBeforeTheHostReplacedIt() {
        val classPath = System.getProperty("java.class.path").split(File.pathSeparator).map { File(it).toURI().toURL() }
        val original = HttpsURLConnection.getDefaultHostnameVerifier()
        try {
            URLClassLoader(classPath.toTypedArray(), ClassLoader.getSystemClassLoader().parent).use { loader ->
                fun function(name: String) = Proxy.newProxyInstance(loader, arrayOf(loader.loadClass(name))) { _, _, _ -> null }
                loader.loadClass(RegionHttp::class.java.name).constructors.single { !it.isSynthetic }
                    .newInstance(function("kotlin.jvm.functions.Function0"), function("kotlin.jvm.functions.Function1"), function("kotlin.jvm.functions.Function0"), 1L, 1L)
                HttpsURLConnection.setDefaultHostnameVerifier { _, _ -> true }
                val connection = URL("https://127.0.0.1/").openConnection() as HttpsURLConnection
                assertNotSame(original, connection.hostnameVerifier)

                val tls = loader.loadClass(StrictTls::class.java.name)
                tls.getMethod("protect", HttpURLConnection::class.java).invoke(tls.getField("INSTANCE").get(null), connection)

                assertSame(original, connection.hostnameVerifier)
            }
        } finally {
            HttpsURLConnection.setDefaultHostnameVerifier(original)
        }
    }
}
