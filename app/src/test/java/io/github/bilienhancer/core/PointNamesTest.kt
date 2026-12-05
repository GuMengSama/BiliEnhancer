package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PointNamesTest {
    @Test
    fun dropsPackagesFromTheOwnerAndTheParameters() {
        assertEquals("C.m(Y, int)", PointNames.short("a.b.C.m(x.Y,int)"))
        assertEquals("TeenagersMode.showDialogIfNeed(Activity)", PointNames.short("com.bilibili.teenagersmode.TeenagersMode.showDialogIfNeed(android.app.Activity)"))
    }

    @Test
    fun aNestedClassKeepsItsOuterClass() {
        assertEquals("C.D.m(Y, int)", PointNames.short("a.b.C\$D.m(x.Y,int)"))
        assertEquals(
            "MainDialogManager.addDialog(MainDialogManager.DialogManagerInfo, Context)",
            PointNames.short("com.bilibili.app.dialogmanager.MainDialogManager.addDialog(com.bilibili.app.dialogmanager.MainDialogManager\$DialogManagerInfo,android.content.Context)"),
        )
    }

    @Test
    fun aMethodWithoutParametersKeepsEmptyParentheses() {
        assertEquals("SplashListResponse.getSplashList()", PointNames.short("tv.danmaku.bili.splash.ad.model.SplashListResponse.getSplashList()"))
    }

    @Test
    fun anIdThatIsNotAMethodIdComesBackUnchanged() {
        for (id in AdapterKind.entries.map { it.id } + listOf("", "plain", "m(x)", "a.b(", "a.b)", "a.b.c")) {
            assertEquals(id, PointNames.short(id))
        }
    }

    @Test
    fun everyMethodPointOfTheRegistryLosesItsPackage() {
        for (rule in Features.all.flatMap { it.rules }.filterIsInstance<Rule.Method>()) {
            val short = PointNames.short(rule.point)
            val head = short.substringBefore('(')
            assertTrue(short, head.endsWith(".${rule.target.name}"))
            assertFalse(short, rule.target.className.substringBeforeLast('.') in short)
        }
    }
}
