package io.github.bilienhancer.core

import java.math.BigInteger
import java.security.MessageDigest
import org.json.JSONObject

/** The key Bilibili's web API wants its queries signed with ("WBI"). The site hands out a new one every day. */
class WbiKey private constructor(private val secret: String) {
    /** [query] in the order the signature needs, with the time and the signature added. Its names are plain ASCII words. */
    fun sign(query: Map<String, String>, nowSec: Long): String {
        val signed = (query + ("wts" to "$nowSec")).toSortedMap().entries.joinToString("&") { (name, value) -> "$name=${escape(value)}" }
        val hash = MessageDigest.getInstance("MD5").digest((signed + secret).toByteArray())
        return "$signed&w_rid=${BigInteger(1, hash).toString(16).padStart(32, '0')}"
    }

    companion object {
        /** Which characters of the two image names make the key, in order. The site's own script has this list. */
        private val PICKS = intArrayOf(
            46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
            27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
        )
        private val PLAIN = (('a'..'z') + ('A'..'Z') + ('0'..'9') + listOf('-', '_', '.', '~')).toSet()
        private const val DROPPED = "!'()*"

        /** The key that a `nav` [reply] hides in the names of two images. Null when it has none. */
        fun fromNav(reply: String): WbiKey? = runCatching {
            val images = JSONObject(reply).getJSONObject("data").getJSONObject("wbi_img")
            val names = listOf("img_url", "sub_url").joinToString("") { images.getString(it).substringAfterLast('/').substringBefore('.') }
            WbiKey(String(CharArray(PICKS.size) { names[PICKS[it]] }))
        }.getOrNull()

        /** Whether the site turned a signed query down with this [reply], as it does once the key is out of date. */
        fun isRefusal(reply: String): Boolean = runCatching { JSONObject(reply).getInt("code") }.getOrNull() in setOf(-352, -403)

        /** Percent-encodes like the site's `encodeURIComponent`, without the characters the site leaves out before it signs. */
        private fun escape(value: String): String = value.filterNot(DROPPED::contains).toByteArray().joinToString("") { byte ->
            val char = byte.toInt().toChar()
            if (char in PLAIN) "$char" else "%%%02X".format(byte)
        }
    }
}
