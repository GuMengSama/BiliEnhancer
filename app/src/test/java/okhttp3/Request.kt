package okhttp3

class HttpUrl(private val path: String, private val query: Map<String, String?>) {
    fun encodedPath(): String = path

    fun queryParameter(name: String): String? = query[name]
}

class Request(private val target: HttpUrl) {
    fun url(): HttpUrl = target
}
