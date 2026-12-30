package io.github.bilienhancer.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactTest {
    private val config = Config(Features.all)

    /** The settings are shared by every test. */
    @After
    fun forget() {
        config.reload(flags())
    }

    @Test
    fun anErrorMessageKeepsWhatWentWrongAndLosesWhoItWentWrongFor() {
        fun assertRedacted(expected: String, message: String) = assertEquals(expected, Redact.message(message))
        assertRedacted("IOException: HTTP 412 for https://api.bilibili.com/x/web-interface/view?***", "IOException: HTTP 412 for https://api.bilibili.com/x/web-interface/view?bvid=BV1xx411c7mD&access_key=abc")
        assertRedacted("no page for ***, ***", "no page for BV1xx411c7mD, av170001")
        assertRedacted("""{"access_key":"***","mid":***}""", """{"access_key":"0123abcd","mid":42}""")
        assertRedacted("SESSDATA=***; bili_jct=***", "SESSDATA=ab%2C1; bili_jct=99ff")
        assertRedacted("For input string: \"***\"", "For input string: \"3493257772272614\"")
        assertRedacted("cannot open /data/app/***/base.apk", "cannot open /data/app/~~1S8Jn1aEwbftB7KlhMDgxw==/tv.danmaku.bili-LlQPpN36y3HTrYelRiDGlw==/base.apk")
        assertRedacted(
            "JSONException: Value *** at data of type org.json.JSONObject cannot be converted to JSONArray",
            "JSONException: Value {\"name\":\"some one\",\n\"sign\":\"hi\"} at data of type org.json.JSONObject cannot be converted to JSONArray",
        )
        for (plain in listOf("IllegalStateException: method success(Object, Response)", "class a.B\$C is gone in 9.25.0 (9250300)", "expected 5 arguments, got 4")) {
            assertRedacted(plain, plain)
        }
    }

    @Test
    fun whatThePersonTypedIntoASettingIsTakenOutOfMessages() {
        val server = Region.TH.server.key
        val keywords = Features.all.flatMap { it.allSettings }.filterIsInstance<LinesSetting>().first().key
        config.reload(flags(strings = mapOf(server to "https://my.own.example:8443", keywords to "secret words\nab")))
        assertEquals("UnknownHostException: Unable to resolve host \"***\"", config.redact("UnknownHostException: Unable to resolve host \"my.own.example\""))
        assertEquals("PatternSyntaxException near ***", config.redact("PatternSyntaxException near Secret Words"))
        assertEquals("too short to blank everywhere", "about", config.redact("about"))
    }

    @Test
    fun aSharedReportShowsChoicesAndOnlyThatTypedTextIsSet() {
        val typed = "typed by the person"
        for (setting in Features.all.flatMap { it.allSettings }) {
            assertEquals("${setting.key} unset", setting.shared(flags()), setting.shared(flags(strings = mapOf(setting.key to ""))))
            assertFalse(setting.key, "typed" in setting.shared(flags(strings = mapOf(setting.key to typed))))
        }
        val server = Region.TH.server
        assertEquals("set", server.shared(flags(strings = mapOf(server.key to "my.own.example"))))
        val cdn = Region.TH.cdn
        val preset = cdn.presets.first { it.key.isNotEmpty() }.key
        assertEquals("a preset is no secret", preset, cdn.shared(flags(strings = mapOf(cdn.key to preset))))
        val range = Features.all.flatMap { it.allSettings }.filterIsInstance<TextSetting>().first { it.input == TextSetting.Input.NUMBER }
        assertEquals("7", range.shared(flags(strings = mapOf(range.key to "7"))))
    }

    @Test
    fun aFeatureThatIsAlwaysOnIsInUseOnceItIsSetUp() {
        val mine = checkNotNull(Features.byKey(Features.MINE_PURIFY))
        assertFalse(mine.inUse(true, flags()))
        assertTrue(mine.inUse(true, flags(strings = mapOf(Features.MINE_PURIFY_HIDDEN to "vip"))))
        val defend = checkNotNull(Features.byKey(Features.SECURITY_DEFEND))
        assertFalse(defend.inUse(true, flags()))
        val other = checkNotNull(Features.byKey(Features.HIDE_BOTTOM_BAR))
        assertEquals(listOf(true, false), listOf(other.inUse(true, flags()), other.inUse(false, flags())))
    }

    @Test
    fun ownServersShortKeywordsAndPathsAreTakenOutWherePublicOnesStay() {
        assertEquals("cannot reach https://*** from ***", Redact.message("cannot reach https://my.nas.example:8443/api from 192.168.1.20"))
        assertEquals("https://api.bilibili.com/x/v2 fine", Redact.message("https://api.bilibili.com/x/v2 fine"))
        for (path in listOf("/data/user/0/tv.danmaku.bili/files/BV1.txt", "/storage/emulated/0/Movies/家.mp4", "/sdcard/me/x")) {
            assertFalse(path, Redact.message("open failed: $path").let { "BV1" in it || "家" in it || "/me/" in it })
        }
        assertFalse("some.one@example.org" in Redact.message("from some.one@example.org"))
        val keywords = Features.all.flatMap { it.allSettings }.filterIsInstance<LinesSetting>().first().key
        config.reload(flags(strings = mapOf(keywords to "猫\nab")))
        assertEquals("a short one in Chinese goes everywhere, one in Latin letters as a word", "about *** and 小***咪", config.redact("about ab and 小猫咪"))
    }

    @Test
    fun aWholeCredentialGoesNotOnlyItsFirstWord() {
        val secret = "s3cr3tPART"
        for (text in listOf(
            "Authorization: Bearer $secret.more-$secret/x==", "authorization=Basic $secret==", "{\"Authorization\": \"Bearer $secret\"}", "Proxy-Authorization: Digest a=1, b=$secret",
            "Cookie: SESSDATA=abc; other=$secret; bili_jct=$secret", "Set-Cookie: a=$secret; Path=/", "sent bearer $secret to it", "x-api-key: $secret", "jwt eyJhbGci.$secret.$secret",
            "password: $secret", "access_token=$secret&x=1", "https://user:$secret@api.bilibili.com/x", "https://api.bilibili.com/x?a=$secret",
        )) {
            for (told in listOf(Redact.message(text), Redact.shared(text))) assertFalse("$text -> $told", secret in told)
            assertTrue("a log line with it is looked at: $text", Redact.mayIdentify(text))
        }
    }

    @Test
    fun anAddressTellsNoIdAndInTheLogNoMoreThanItsServer() {
        for (text in listOf(
            "https://space.bilibili.com/12345678/video", "https://www.bilibili.com/video/BV1xx411c7mD?p=2", "bilibili://space/12345678", "https://www.bilibili.com/bangumi/play/ep733316",
            "http://i0.hdslb.com/bfs/archive/0123456789abcdef0123456789abcdef01234567.jpg", "space.bilibili.com/12345678",
        )) {
            val told = Redact.shared("cannot open $text now")
            assertFalse(told, Regex("\\d{4}|://|BV1|0123").containsMatchIn(told))
            assertTrue(told, told.startsWith("cannot open ") && told.endsWith(" now"))
        }
        assertEquals("https://space.bilibili.com/***/video", Redact.message("https://space.bilibili.com/12345678/video"))
        assertEquals("ClassNotFoundException: com.bilibili.lib.Foo", Redact.shared("ClassNotFoundException: com.bilibili.lib.Foo"))
        assertEquals("api.bilibili.com/*** timed out", Redact.shared("https://api.bilibili.com/x/v2/feed timed out"))
    }

    @Test
    fun anErrorKeepsItsTypeAndTheModulesFramesWhateverItQuotes() {
        val secret = "someone's own words"
        val cause = java.io.IOException("$secret token=abc123")
        cause.stackTrace = arrayOf(StackTraceElement("java.io.Reader", "read", "Reader.java", 3))
        val foreign = java.net.UnknownHostException(secret).apply { initCause(cause) }
        foreign.stackTrace = arrayOf(StackTraceElement("java.net.Inet", "lookup", "Inet.java", 7), StackTraceElement("a.b", "c", "BiliEnhancerHost", 12))
        val thrown = Thrown.feature("feed_ad", foreign, config::redact)
        assertEquals("UnknownHostException", thrown.error)
        assertFalse(thrown.toString(), secret in thrown.toString() || "abc123" in thrown.toString())
        assertTrue(thrown.frames.toString(), "at a.b.c(BiliEnhancerHost:12)" in thrown.frames && "Caused by: java.io.IOException" in thrown.frames)
        assertEquals(Program.HOST, thrown.program)
        assertEquals("IllegalStateException: gone", Thrown.describe(IllegalStateException("gone")))
        assertEquals("ClassNotFoundException: a.B", Thrown.describe(ClassNotFoundException("a.B")))
    }

    @Test
    fun aTraceFromAFileCannotCarryAnythingButFrames() {
        val read = Thrown("feature x", "Error: BV1xx411c7mD", listOf("at a.b(BiliEnhancerUi:3)", "my password is x", "Caused by: a.B: mid=42", "at a.b(c) and more"), 1).checked()
        assertEquals(listOf("at a.b(BiliEnhancerUi:3)", "at ***", "Caused by: a.B: mid=***", "at ***"), read.frames)
        assertEquals("Error: ***", read.error)
        assertEquals(Program.UI, read.program)
    }

    @Test
    fun theLogLinesTheDeviceScriptsReadPassUntouched() {
        for (line in listOf(
            "start process=tv.danmaku.bili framework=LSPosed 2.2.1 build=release host=9250300", "config source=remote", "config changed",
            "point com.bilibili.pegasus.data.base.PegasusResponse.<init>(java.util.List,n120): installed",
            "point moss: installed by fingerprint, the name said: simulated by the debug settings",
        )) assertEquals(line, if (Redact.mayIdentify(line)) Redact.text(line) else line)
    }
}
