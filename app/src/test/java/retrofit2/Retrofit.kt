package retrofit2

interface Converter<F, T> {
    fun convert(value: F): T
}

class Response<T>(private val payload: T?, private val success: Boolean = true) {
    fun body(): T? = payload

    fun isSuccessful(): Boolean = success
}
