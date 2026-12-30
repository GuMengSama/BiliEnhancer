package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Region
import io.github.bilienhancer.core.flags
import io.github.libxposed.api.XposedInterface
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config as Robo
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Robo(sdk = [34], application = android.app.Application::class)
class AndroidLoggerTest {
    private val framework = ArrayList<Pair<String, Throwable?>>()
    private val xposed = object : XposedInterface by FakeXposed() {
        override fun log(priority: Int, tag: String?, msg: String) {
            framework.add(msg to null)
        }

        override fun log(priority: Int, tag: String?, msg: String, tr: Throwable?) {
            framework.add(msg to tr)
        }
    }
    private val config = Config(Features.all)

    @Before
    fun type() {
        config.reload(flags(strings = mapOf(Region.TH.server.key to "https://my.own.example:8443")))
    }

    @After
    fun forget() {
        config.reload(flags())
    }

    private val error = IllegalStateException("could not use my.own.example", java.io.IOException("cookie: SESSDATA=abc; BV1xx411c7mD"))

    @Test
    fun aReleaseBuildWritesNoErrorObjectAndNothingThatIdentifies() {
        val log = AndroidLogger(xposed, raw = false).apply { redact = config::redactLine }
        log.warn("request to https://my.own.example:8443/x?access_key=1 failed", error)
        log.error("feature x failed", error)
        log.info("open /data/user/0/tv.danmaku.bili/files/a BV1xx411c7mD")
        val lines = ShadowLog.getLogsForTag(AndroidLogger.TAG)
        assertTrue(lines.all { it.throwable == null } && framework.all { it.second == null })
        val all = (lines.map { it.msg } + framework.map { it.first }).joinToString("\n")
        for (secret in listOf("my.own.example", "abc", "BV1xx", "access_key=1", "/files/a")) assertFalse("$secret in $all", secret in all)
        assertTrue(all, "IllegalStateException" in all && "Caused by: java.io.IOException" in all && "at io.github.bilienhancer.hook.AndroidLoggerTest" in all)
        assertEquals(2, framework.size)
    }

    @Test
    fun aLongInstallLineIsNotCutBecauseTheDeviceScriptsReadIt() {
        val line = "point a.B.<init>(${List(40) { "java.lang.String" }.joinToString(",")}): installed"
        AndroidLogger(xposed, raw = false).info(line)
        assertEquals(line, ShadowLog.getLogsForTag(AndroidLogger.TAG).single().msg)
    }

    @Test
    fun aDebugBuildKeepsTheErrorAsItIs() {
        AndroidLogger(xposed, raw = true).warn("x", error)
        assertEquals(error, ShadowLog.getLogsForTag(AndroidLogger.TAG).single().throwable)
    }
}
