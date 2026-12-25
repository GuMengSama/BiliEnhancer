package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import io.github.bilienhancer.core.RecordingLogger
import kntr.common.compose.launcher.RouteVertexSource
import kntr.common.compose.launcher.VertexActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LiveLinksTest {
    private var on = true
    private val xposed = FakeXposed().also { guardLiveLinks(it, RecordingLogger()) { on } }
    private val create = Instrumentation::class.java.methods.single { it.name == "callActivityOnCreate" && it.parameterCount == 2 }

    private fun opened(intent: Intent): Intent {
        val activity = Robolectric.buildActivity(Activity::class.java, intent).get()
        xposed.call(create, Instrumentation(), activity, null)
        return activity.intent
    }

    @Test
    fun aRoomOpenedFromASearchResultGetsItsLinkWithoutTheWord() {
        val link = Uri.parse("bilibili://live/21?extra=a%26b&launch_id=%E6%88%91%E6%90%9C%E7%9A%84%20%E8%AF%8D&live_from=2301")

        val seen = opened(Intent(Intent.ACTION_VIEW, link).putExtra("launch_id", "我搜的 词").putExtra("live_from", "2301"))

        assertEquals("bilibili://live/21?extra=a%26b&live_from=2301", seen.dataString)
        assertNull(seen.getStringExtra("launch_id"))
        assertEquals("2301", seen.getStringExtra("live_from"))
    }

    @Test
    fun anOpenRoomGetsTheNextLinkWithoutTheWordToo() {
        class Room : Activity() {
            var next: Intent? = null
            public override fun onNewIntent(intent: Intent) { next = intent }
        }
        for (call in Instrumentation::class.java.methods.filter { it.name == "callActivityOnNewIntent" }) {
            val room = Room()
            val link = Intent(Intent.ACTION_VIEW, Uri.parse("bilibili://live/21?launch_id=abc&live_from=1")).putExtra("launch_id", "abc")

            // The system calls a hidden one, whose kind of Intent also names the caller.
            val type = call.parameterTypes[1]
            val next = if (type == Intent::class.java) link else type.getConstructor(Intent::class.java, String::class.java).newInstance(link, "")

            xposed.call(call, Instrumentation(), room, next, *arrayOfNulls(call.parameterCount - 2))

            assertEquals("bilibili://live/21?live_from=1", room.next!!.dataString)
            assertNull(room.next!!.getStringExtra("launch_id"))
        }
    }

    private fun packed(extras: Bundle): Bundle {
        val parcel = Parcel.obtain()
        parcel.writeBundle(extras)
        parcel.setDataPosition(0)
        return parcel.readBundle()!!
    }

    private fun Intent.arePacked() = "mParcelledData" in extras.toString()

    @Test
    fun theExtrasOfOtherPagesStayPacked() {
        val seen = opened(Intent(Intent.ACTION_SEND).replaceExtras(packed(Bundle().apply { putString("launch_id", "abc") })))
        assertTrue(seen.extras.toString(), seen.arePacked())
    }

    /** The extras Bilibili starts a KMP screen with. */
    private fun vertexExtras(link: String) = Bundle().apply {
        putParcelable("kntr:vertex_source", RouteVertexSource(link))
        putString("blrouter.pureurl", link)
        putBoolean("blrouter.native.start", false)
    }

    /** The new live room's link, as Bilibili's redirect builds it from the old one. */
    private fun newRoom(old: String): String = Uri.Builder().scheme("bilibili").authority("live").appendPath("cmp").appendPath("21")
        .encodedQuery(Uri.parse(old).encodedQuery).appendQueryParameter("_kntr_live_origin_url", old)
        .appendQueryParameter("-Bpt.types", "kntr-base-router").build().toString()

    private fun Intent.links(): List<String?> {
        val extras = extras!!.apply { classLoader = RouteVertexSource::class.java.classLoader }
        @Suppress("DEPRECATION") return listOf(extras.getString("blrouter.pureurl"), extras.getParcelable<RouteVertexSource>("kntr:vertex_source")?.a)
    }

    private fun openedAsVertex(extras: Bundle): Intent {
        val room = Robolectric.buildActivity(VertexActivity::class.java, Intent().replaceExtras(extras)).get()
        xposed.call(create, Instrumentation(), room, null)
        return room.intent
    }

    @Test
    fun theNewRoomGetsBothItsLinksWithoutTheWordAndWithoutItInTheOldLinkInside() {
        val link = newRoom("bilibili://live/21?extra=a%26b&launch_id=%E6%88%91%E6%90%9C%E7%9A%84%20%E8%AF%8D&live_from=2301")
        val clean = newRoom("bilibili://live/21?extra=a%26b&live_from=2301")
        assertTrue(link, Uri.encode("%E6%88%91") in link)

        for (extras in listOf(vertexExtras(link), packed(vertexExtras(link)))) {
            val seen = openedAsVertex(extras)
            assertEquals(listOf(clean, clean), seen.links())
            assertEquals(false, seen.getBooleanExtra("blrouter.native.start", true))
        }
    }

    @Test
    fun otherScreensOfTheSamePageKeepTheirExtrasPackedAndTheirLinks() {
        for (link in listOf("bilibili://search/result?launch_id=abc", newRoom("bilibili://live/21?launch_id=1000229"))) {
            val seen = openedAsVertex(packed(vertexExtras(link)))
            assertTrue(seen.extras.toString(), seen.arePacked())
            assertEquals(listOf(link, link), seen.links())
        }
        on = false
        val searched = newRoom("bilibili://live/21?launch_id=abc")
        assertEquals(listOf(searched, searched), openedAsVertex(packed(vertexExtras(searched))).links())
    }

    @Test
    fun otherLinksAndASwitchedOffFeatureKeepTheLinkAsItIs() {
        for (link in listOf("bilibili://live/21?launch_id=1000229", "bilibili://live/21", "mailto:a@b.c")) {
            assertEquals(link, opened(Intent(Intent.ACTION_VIEW, Uri.parse(link))).dataString)
        }
        on = false
        val searched = "bilibili://live/21?launch_id=abc"
        assertEquals(searched, opened(Intent(Intent.ACTION_VIEW, Uri.parse(searched))).dataString)
    }
}
