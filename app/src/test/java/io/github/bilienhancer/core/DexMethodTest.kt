package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DexMethodTest {
    @Test
    fun readsEveryPrimitiveAndArrays() {
        assertEquals(
            listOf("boolean", "byte", "char", "short", "int", "long", "float", "double", "[I", "[[J", "[Ljava.lang.String;", "[[Ljava.util.Map\$Entry;"),
            DexMethod.parse("La/B;->m(ZBCSIJFD[I[[J[Ljava/lang/String;[[Ljava/util/Map\$Entry;)Ljava/lang/Object;")!!.params,
        )
    }

    @Test
    fun theDescriptorEncodesWhatParseRead() {
        val descriptors = listOf(
            "Lkntr/base/moss/ignet/impl/grpc/GrpcEngine;->a(Laiz0;Lbhz0;[BLbnt0;Lqhz0;)V",
            "La/B;->m(ZBCSIJFD[I[[J[Ljava/lang/String;[[Ljava/util/Map\$Entry;)Ljava/lang/Object;",
            "Lcom/bilibili/Outer\$Inner;-><init>()V",
            "La/B;->m(Lx/Y;)[[I",
            "La/B;->m()[Lx/Y;",
            "La/B;->m()J",
            "Lm;->a()Lv;",
        )
        for (descriptor in descriptors) assertEquals(descriptor, DexMethod.parse(descriptor)!!.descriptor)
    }

    @Test
    fun aClassNamedLikeAPrimitiveWouldReadBackAsThePrimitiveSoItIsNotADescriptor() {
        for (name in listOf("int", "void", "boolean", "double")) {
            assertNull(name, DexMethod.parse("La/B;->m(L$name;)V"))
            assertNull(name, DexMethod.parse("La/B;->m()L$name;"))
        }
        assertEquals(listOf("[Lint;"), DexMethod.parse("La/B;->m([Lint;)V")!!.params)
        assertEquals("int", DexMethod.parse("Lint;->m()V")!!.className)
    }

    @Test
    fun whatIsNotADescriptorIsNull() {
        for (bad in listOf(
            "La/B;->m()", "La/B;->m()VV", "La/B;->m()X", "La/B;->m()Lx/Y",
            "La/B;->m(L[Ljava/lang/String;)V", "La/B;->m()L[I;", "L[La/B;->m()V",
            "", "garbage", "a.B.m()", "La/B;m()V", "La/B;->()V", "L;->m()V", "La/B;->m(V)V", "La/B;->m(L;)V",
            "La/B;->m(La/C)V", "La/B;->m([)V", "La.B;->m()V", "La/B;->m(La.C;)V", "La;b;->m()V", "La/B;->m(I", "La/B;->mI)V", "Ia/B;->m()V", "La/B;->m()V extra",
        )) {
            assertNull(bad, DexMethod.parse(bad))
        }
    }
}
