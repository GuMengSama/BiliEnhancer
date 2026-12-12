package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PointNamesTest {
    @Test
    fun aNestedClassKeepsItsOuterClass() {
        assertEquals("C.D.m(Y, int)", PointNames.short("a.b.C\$D.m(x.Y,int)"))
        assertEquals(
            "MainDialogManager.addDialog(MainDialogManager.DialogManagerInfo, Context)",
            PointNames.short("com.bilibili.app.dialogmanager.MainDialogManager.addDialog(com.bilibili.app.dialogmanager.MainDialogManager\$DialogManagerInfo,android.content.Context)"),
        )
    }

    @Test
    fun anIdThatIsNotAMethodIdComesBackUnchanged() {
        for (id in AdapterKind.entries.map { it.id } + listOf("", "plain", "m(x)", "a.b(", "a.b)", "a.b.c")) {
            assertEquals(id, PointNames.short(id))
        }
    }
}
