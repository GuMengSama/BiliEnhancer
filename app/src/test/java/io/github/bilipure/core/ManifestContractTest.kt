package io.github.bilipure.core

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** The manifest and [Contract] name the same components, and a mismatch would only show on a device. */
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
    fun theSettingsActivityIsTheOneTheHostOpens() {
        assertTrue("android:name=\"${Contract.SETTINGS_ACTIVITY.removePrefix(Contract.MODULE_PACKAGE)}\"" in manifest)
    }
}
