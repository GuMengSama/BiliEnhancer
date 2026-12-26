package io.github.bilienhancer.core

import java.io.File
import java.nio.charset.CharacterCodingException
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ESC = """(?:\\|%(?:25)*5[Cc])*"""
private const val QUOTE = """(?:$ESC(?:"|%(?:25)*22))"""
private const val EQ = """(?:=|%(?:25)*3[Dd])"""
private const val START = """(?:[?&]|${ESC}u0026|%(?:25)*26|%(?:25)*3[Ff])"""
private const val COLON = """\s*(?::|%(?:25)*3[Aa])\s*"""

/** Keys of accounts, devices, networks and signed requests. A fixture has only zeros under them. */
private const val OPAQUE = "buvid|sycp_buvid|android_id|android_id_md5|sycp_android_id|imei|sycp_imei|idfa|oaid|sycp_oaid|oaid_md5|mac|" +
    "access_key|csrf|SESSDATA|bili_jct|trid|trace_id|rta_trace_id|upsig|sign|request_id|trackid|track_id|seid|" +
    "qn_dyeid|flvsk|sk|site|pv|rg|sid|sid_l|zoneid_l"

private val OPAQUE_VALUES = listOf(
    Regex("""$START($OPAQUE)$EQ([\w.~-]+)"""),
    Regex("""$QUOTE($OPAQUE)$QUOTE$COLON$QUOTE([\w.~-]+)"""),
)
private val MACRO = Regex("__[A-Z0-9_]+__")
private val ZEROS = Regex("0+")
private val CLIENT_IP_NUMBER = Regex("""${START}oi$EQ(\d+)""")
private val PRIVATE_IP_NUMBERS = setOf("167772161", "3232261220")
private val IPV4 = Regex("""(?:(?<![\w.])|(?<=%2F))((?:\d{1,3}\.){3}\d{1,3})(?![\d.])""")
private val PRIVATE_IP = Regex("""(?:10|127|192\.168)\..*""")
private val IP_LOCATION = Regex("""IP(?:属地)?[：:]\s*([^\s"]+)""")
private val AD_TRACK = Regex("""pbaes\.([\w.~-]+)""")
private val ROUTER = Regex("""\brouter-([\w.-]+)""")
private val REQUEST = Regex("""(\d{13}q\d+a\d+a\d+a\d+q\d+)""")
private val BLOB = Regex("""((?:[A-Za-z0-9+/_-]++|%(?:25)*2[BbFf])++)""")
private val ESCAPED_PLUS = Regex("%(?:25)*2[Bb]")
private val ESCAPED_SLASH = Regex("%(?:25)*2[Ff]")
private val PLAYBACK = Regex("""(player_preload|backup_urls)""")
private val POST = Regex("""(?:opus/detail/|opus_)(\d+)""")
private val ACCOUNT = Regex("""${START}mid$EQ(\d+)""")
private val PLACEHOLDER_ID = Regex("""[1-9]0{3,}\d{0,3}""")
private val PLACEHOLDER_NAME = Regex("""U(?:ser)?\d+x*""")
private val AVATAR = Regex("""/bfs/face/([0-9a-f]{32,})""")

/** Uploaders whose videos the fixtures show. */
private val UPLOADERS = setOf("1936806742", "453611709", "624757844")

/**
 * Fixtures have placeholders for every account, device, network and commenter. A failure names the file and the kind of
 * data, never the value.
 */
class FixturePlaceholderTest {
    private val root = File("src/test/resources").also { assertTrue("run from the module directory: ${it.absolutePath}", it.isDirectory) }
    private val fixtures = root.walkTopDown().filter { it.extension == "bin" || it.extension == "json" }.sortedBy { it.path }.toList()

    private fun realValues(text: String): Set<String> = buildSet {
        for (pattern in OPAQUE_VALUES) for (match in pattern.findAll(text)) {
            val (key, value) = match.destructured
            if (!ZEROS.matches(value) && !MACRO.matches(value)) add(key)
        }
        fun check(kind: String, pattern: Regex, safe: (String) -> Boolean) {
            if (pattern.findAll(text).any { !safe(it.groupValues[1]) }) add(kind)
        }
        check("oi", CLIENT_IP_NUMBER) { it in PRIVATE_IP_NUMBERS || ZEROS.matches(it) }
        check("IP address", IPV4, PRIVATE_IP::matches)
        check("IP location", IP_LOCATION, ZEROS::matches)
        check("ad track", AD_TRACK, ZEROS::matches)
        check("track ID", ROUTER, ZEROS::matches)
        check("request ID", REQUEST) { false }
        check("encoded data", BLOB) { it.length < 40 || !isEncodedData(it) }
        check("playback data", PLAYBACK) { false }
        check("post", POST, PLACEHOLDER_ID::matches)
        check("mid", ACCOUNT) { it in UPLOADERS || PLACEHOLDER_ID.matches(it) }
    }

    /** Whether [token] is a base64 message or JSON object. An ad callback is one. */
    private fun isEncodedData(token: String): Boolean {
        val plain = token.replace(ESCAPED_PLUS, "+").replace(ESCAPED_SLASH, "/").replace('-', '+').replace('_', '/')
        val bytes = Base64.getDecoder().decode(if (plain.length % 4 == 1) plain.dropLast(1) else plain)
        return bytes.decodeToString().startsWith("{\"") || (texts(bytes)?.size ?: 0) > 0
    }

    private fun decoded(bytes: ByteArray): String? = try {
        bytes.decodeToString(throwOnInvalidSequence = true).takeIf { text -> text.all { it >= ' ' || it in "\n\r\t" } }
    } catch (_: CharacterCodingException) {
        null
    }

    /** Every text in [message], so that a value never runs into the tag of the next field. Null when these bytes are no message. */
    private fun texts(message: ByteArray): List<String>? {
        val found = ArrayList<String>()
        var at = 0
        fun varint(): Long? {
            var value = 0L
            for (shift in 0..63 step 7) {
                val byte = message.getOrNull(at++)?.toInt() ?: return null
                value = value or ((byte and 127).toLong() shl shift)
                if (byte >= 0) return value
            }
            return null
        }
        while (at < message.size) {
            val tag = varint() ?: return null
            if (tag ushr 3 == 0L) return null
            when ((tag and 7).toInt()) {
                0 -> varint() ?: return null
                1 -> at += 8
                5 -> at += 4
                2 -> {
                    val size = varint() ?: return null
                    if (size !in 0..message.size - at) return null
                    val payload = message.copyOfRange(at, at + size.toInt())
                    at += size.toInt()
                    val text = decoded(payload)
                    if (text != null) found += text else found += texts(payload) ?: listOf(payload.toString(Charsets.ISO_8859_1))
                }
                else -> return null
            }
            if (at > message.size) return null
        }
        return found
    }

    private fun members(comment: ProtoMessage): List<Triple<ProtoMessage, Int, Int>> =
        comment.messages(13).map { Triple(it, 2, 4) } +
            comment.messages(15).flatMap { it.messages(1) }.map { Triple(it, 2, 4) } +
            comment.messages(1).flatMap(::members)

    /** What is wrong with a person whose mid is field 1, name field [name] and avatar field [avatar]. */
    private fun realValues(person: ProtoMessage, name: Int, avatar: Int): Set<String> = buildSet {
        val mid = person.varint(1).toString()
        if (mid in UPLOADERS) return@buildSet
        if (!PLACEHOLDER_ID.matches(mid)) add("person's mid")
        if (!PLACEHOLDER_NAME.matches(person.string(name).orEmpty())) add("person's name")
        if (AVATAR.findAll(person.string(avatar).orEmpty()).any { !ZEROS.matches(it.groupValues[1]) }) add("person's avatar")
    }

    @Test
    fun accountsDevicesAndNetworksArePlaceholders() {
        assertTrue("no fixtures", fixtures.size > 20)
        val found = fixtures.associate { file ->
            val texts = if (file.extension == "bin") checkNotNull(texts(file.readBytes())) { "$file is no message" } else listOf(file.readText())
            file.relativeTo(root).path to texts.flatMapTo(sortedSetOf(), ::realValues)
        }
        assertEquals(emptyMap<String, Set<String>>(), found.filterValues { it.isNotEmpty() })
    }

    @Test
    fun commentersAndFeedAuthorsArePlaceholders() {
        val comments = fixtures.filter { "Reply_" in it.parentFile.name }.associateWith { file ->
            val page = ProtoMessage.parse(file.readBytes())
            listOf(2, 4, 6, 14).flatMap(page::messages).flatMap(::members)
        }
        val feeds = fixtures.filter { "Dynamic_" in it.parentFile.name }.associateWith { file ->
            ProtoMessage.parse(file.readBytes()).messages(1).flatMap { it.messages(1) }.flatMap { it.messages(3) }
                .flatMap { it.messages(2) }.flatMap { it.messages(3) }.map { Triple(it, 2, 3) }
        }
        for ((file, people) in comments + feeds) {
            assertTrue("found nobody in ${file.relativeTo(root)}", people.isNotEmpty())
            assertEquals(file.relativeTo(root).path, emptySet<String>(), people.flatMapTo(sortedSetOf()) { (person, name, avatar) -> realValues(person, name, avatar) })
        }
    }

    /** Field 6 of a user video's supplement lists the people who paid its uploader. */
    @Test
    fun videoPagesNameNoSupporters() {
        val pages = fixtures.filter { it.parentFile.name.endsWith("View_View") }
        assertTrue("no video pages", pages.isNotEmpty())
        val named = pages.filter { page ->
            val supplement = ProtoMessage.parse(page.readBytes()).message(Viewunite.ViewReply.SUPPLEMENT)
            supplement?.string(1)?.endsWith("ViewUgcAny") == true && supplement.message(2)?.has(6) == true
        }
        assertEquals(emptyList<String>(), named.map { it.name })
    }

    @Test
    fun feedAndSearchIdsArePlaceholders() {
        for (file in fixtures.filter { "Dynamic_" in it.parentFile.name }) {
            for (list in ProtoMessage.parse(file.readBytes()).messages(1)) for (field in 3..4) {
                assertTrue("${file.relativeTo(root)} field $field", PLACEHOLDER_ID.matches(list.string(field).orEmpty()))
            }
        }
        for (file in fixtures.filter { "Search_" in it.parentFile.name }) {
            val bytes = file.readBytes()
            assertTrue("${file.relativeTo(root)} field 2", Regex("0*").matches(ProtoMessage.parse(bytes).string(2).orEmpty()))
            val after = checkNotNull(texts(bytes)).zipWithNext().filter { it.first == "qv_id" }.map { it.second }
            assertTrue("${file.relativeTo(root)} qv_id", after.all(ZEROS::matches))
            if (file.parentFile.name.endsWith("SearchAll")) {
                assertTrue("${file.relativeTo(root)} track IDs", ProtoMessage.parse(bytes).messages(4).all { Regex("0*").matches(it.string(6).orEmpty()) })
            }
        }
    }

    @Test
    fun aRealValueIsFoundInEveryEncoding() {
        fun blob(bytes: ByteArray) = Base64.getEncoder().withoutPadding().encodeToString(bytes)
        val message = byteArrayOf(8, 1, 18, 34) + "203.0.113.7 Hunan 203.0.113.7 Hunan".take(34).toByteArray()
        val real = mapOf(
            "https://a.com/v?mid=12345678&x=1" to "mid",
            "https://a.com/v?x=1&oi=1234567890" to "oi",
            """{"url":"https://a.com/v?x=1\u0026buvid=XYABCD"}""" to "buvid",
            "bilibili://v?p=%7B%22u%22%3A%22http%3A%2F%2Fa%3Fx%3D1%5Cu0026mid%3D12345678" to "mid",
            "bilibili://v?u=a%253Fx%253D1%2526upsig%253Dabc123" to "upsig",
            """{"request_id":"12q34a"}""" to "request_id",
            """{\"android_id\":\"ab12\"}""" to "android_id",
            "bilibili://v?p=%7B%22trace_id%22%3A%22ab12%22%7D" to "trace_id",
            "http://203.0.113.7/live" to "IP address",
            "bilibili://v?u=http%3A%2F%2F203.0.113.7%2Flive" to "IP address",
            "IP：Hunan" to "IP location",
            "IP属地：湖南" to "IP location",
            "pbaes.aBc-_9" to "ad track",
            "bilibili://video/1?cid=2&player_preload=%7B%7D" to "playback data",
            "https://live.bilibili.com/1?area_id=2&backup_urls=%5B%5D" to "playback data",
            "bilibili://opus/detail/123456789012" to "post",
            "related_0.router-related-1-ab2cd.1700000000000.1" to "track ID",
            "1700000000000q10a1a2a3q4" to "request ID",
            blob("""{"ip":"203.0.113.7","city":"Hunan"}""".toByteArray()) to "encoded data",
            blob(message).replace("+", "%252B").replace("/", "%252F") to "encoded data",
        )
        for ((text, kind) in real) assertEquals(text, setOf(kind), realValues(text))
    }

    @Test
    fun placeholdersMacrosAndVersionsPass() {
        val clean = listOf(
            "https://a.com/v?mid=1000000000000000&oi=3232261220&buvid=0000&imei=__IMEI__&upsig=",
            "http://192.168.100.1/upgcxcode?V=v3.1.4.0",
            "https://a.com/v?mid=1936806742",
            "IP：00000",
            "opus_1000000000000000026",
            "related_0.router-000000000000",
            "A".repeat(64),
        )
        for (text in clean) assertEquals(text, emptySet<String>(), realValues(text))
    }
}
