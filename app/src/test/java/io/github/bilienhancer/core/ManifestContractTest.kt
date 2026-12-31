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
    fun providersExportTheAuthoritiesUsedByTheHost() {
        for ((name, authority) in listOf("ReportProvider" to Contract.REPORT_AUTHORITY, "ConfigProvider" to Contract.CONFIG_AUTHORITY)) {
            val provider = checkNotNull(Regex("<provider[^>]*$name[^>]*>").find(manifest)?.value) { "no $name in the manifest" }
            assertTrue(provider, "android:authorities=\"$authority\"" in provider)
            assertTrue(provider, "android:exported=\"true\"" in provider)
            assertTrue(provider, "android:name=\".app.$name\"" in provider)
        }
    }

    @Test
    fun theSettingsActivityIsTheOneTheHostOpens() {
        assertTrue("android:name=\"${Contract.SETTINGS_ACTIVITY.removePrefix("io.github.bilienhancer")}\"" in manifest)
    }

    @Test
    fun theLauncherIconIsAnAliasSoHidingItLeavesTheSettingsActivityOpenToOthers() {
        fun tag(kind: String) = checkNotNull(Regex("<$kind\\s[^>]*>").find(manifest)?.value) { "no $kind in the manifest" }
        val name = Contract.SETTINGS_ACTIVITY.removePrefix("io.github.bilienhancer")
        val alias = tag("activity-alias")
        assertTrue(alias, "android:name=\"${Contract.LAUNCHER_ALIAS.removePrefix("io.github.bilienhancer")}\"" in alias)
        assertTrue(alias, "android:targetActivity=\"$name\"" in alias)
        for (exported in listOf(alias, tag("activity"))) assertTrue(exported, "android:exported=\"true\"" in exported)
    }

    @Test
    fun manifestRequestsOnlyInternetAndInstallingItsUpdate() {
        val permissions = Regex("""<uses-permission\s+android:name="([^"]+)"\s*/>""")
            .findAll(manifest)
            .map { it.groupValues[1] }
            .toList()
        assertEquals(listOf("android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES"), permissions)
    }

    /** A parse server on this device or a private network may be plain http, which the target SDK blocks unless a config allows it. */
    @Test
    fun theModuleAppMayTestAPlainHttpServer() {
        assertTrue("android:networkSecurityConfig=\"@xml/network_security_config\"" in manifest)
        val config = File("src/main/res/xml/network_security_config.xml").readText()
        assertTrue(config, "<base-config cleartextTrafficPermitted=\"true\" />" in config)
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
}
