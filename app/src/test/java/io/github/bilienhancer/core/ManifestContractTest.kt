package io.github.bilienhancer.core

import io.github.libxposed.api.XposedModule
import java.io.File
import java.util.Properties
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManifestContractTest {
    private val manifest = File("src/main/AndroidManifest.xml").also { assertTrue("run from the module directory: ${it.absolutePath}", it.isFile) }.readText()

    @Test
    fun theReportProviderListensOnTheContractAuthorityAndIsExported() {
        val provider = Regex("<provider[^>]*ReportProvider[^>]*>").find(manifest)?.value
        assertTrue("no ReportProvider in the manifest", provider != null)
        assertTrue(provider, "android:authorities=\"${Contract.REPORT_AUTHORITY}\"" in provider!!)
        assertTrue(provider, "android:exported=\"true\"" in provider)
        assertTrue(provider, "android:name=\".app.ReportProvider\"" in provider)
    }

    @Test
    fun theConfigProviderListensOnTheContractAuthorityAndIsExported() {
        val provider = Regex("<provider[^>]*ConfigProvider[^>]*>").find(manifest)?.value
        assertTrue("no ConfigProvider in the manifest", provider != null)
        assertTrue(provider, "android:authorities=\"${Contract.CONFIG_AUTHORITY}\"" in provider!!)
        assertTrue(provider, "android:exported=\"true\"" in provider)
        assertTrue(provider, "android:name=\".app.ConfigProvider\"" in provider)
    }

    @Test
    fun theSettingsActivityIsTheOneTheHostOpens() {
        assertTrue("android:name=\"${Contract.SETTINGS_ACTIVITY.removePrefix(Contract.MODULE_PACKAGE)}\"" in manifest)
    }

    @Test
    fun manifestRequestsNoPermissions() {
        assertFalse("module app must not declare any <uses-permission>", "<uses-permission" in manifest)
    }

    @Test
    fun manifestWiresUiComponentFactoryAndHostQueries() {
        assertTrue("android:appComponentFactory=\"io.github.bilienhancer.app.UiComponentFactory\"" in manifest)
        assertTrue("<package android:name=\"${Contract.HOST_PACKAGE}\" />" in manifest)
        assertTrue("<package android:name=\"top.nkbe.npatch\" />" in manifest)
        assertTrue("<provider android:authorities=\"top.nkbe.npatch.remote\" />" in manifest)
    }

    @Test
    fun xposedMetadataMatchesModernApiContract() {
        val xposedDir = File("src/main/resources/META-INF/xposed")
        val props = Properties().apply { File(xposedDir, "module.prop").inputStream().use(::load) }
        assertEquals("101", props.getProperty("minApiVersion"))
        assertEquals("102", props.getProperty("targetApiVersion"))
        assertEquals("true", props.getProperty("staticScope"))
        assertEquals("protective", props.getProperty("exceptionMode"))

        val scope = File(xposedDir, "scope.list").readLines().map(String::trim).filter(String::isNotEmpty)
        assertEquals(listOf(Contract.HOST_PACKAGE), scope)

        val initClasses = File(xposedDir, "java_init.list").readLines().map(String::trim).filter(String::isNotEmpty)
        assertEquals(listOf("io.github.bilienhancer.hook.BiliEnhancerModule"), initClasses)
        val entry = Class.forName(initClasses.single())
        assertTrue("${entry.name} must extend XposedModule", XposedModule::class.java.isAssignableFrom(entry))
    }

    @Test
    fun hostKeepRulesKeepXposedEntryAndComponentFactory() {
        val rules = File("host-rules.pro").also { assertTrue(it.isFile) }.readText()
        assertTrue("host-rules.pro must keep BiliEnhancerModule", "io.github.bilienhancer.hook.BiliEnhancerModule" in rules)
        assertTrue("host-rules.pro must keep UiComponentFactory", "io.github.bilienhancer.app.UiComponentFactory" in rules)
    }
}
