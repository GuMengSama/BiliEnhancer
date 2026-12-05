package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DexMethodTest {
    @Test
    fun readsTheOwnerTheNameTheParameterTypesAndTheReturnTypeAsClassGetNameSpellsThem() {
        assertEquals(
            DexMethod("kntr.base.moss.ignet.impl.grpc.GrpcEngine", "a", listOf("aiz0", "bhz0", "[B", "bnt0", "qhz0"), "void"),
            DexMethod.parse("Lkntr/base/moss/ignet/impl/grpc/GrpcEngine;->a(Laiz0;Lbhz0;[BLbnt0;Lqhz0;)V"),
        )
    }

    @Test
    fun readsEveryPrimitiveAndArrays() {
        assertEquals(
            listOf("boolean", "byte", "char", "short", "int", "long", "float", "double", "[I", "[[J", "[Ljava.lang.String;", "[[Ljava.util.Map\$Entry;"),
            DexMethod.parse("La/B;->m(ZBCSIJFD[I[[J[Ljava/lang/String;[[Ljava/util/Map\$Entry;)Ljava/lang/Object;")!!.params,
        )
    }

    @Test
    fun aNestedClassKeepsItsDollarAndAConstructorKeepsItsName() {
        val parsed = DexMethod.parse("Lcom/bilibili/app/preferences/BiliPreferencesActivity\$BiliPreferencesFragment;-><init>()V")!!
        assertEquals("com.bilibili.app.preferences.BiliPreferencesActivity\$BiliPreferencesFragment", parsed.className)
        assertEquals("<init>", parsed.name)
        assertEquals(emptyList<String>(), parsed.params)
    }

    @Test
    fun theReturnTypeIsSpelledLikeAParameterAndVoidIsVoid() {
        val returns = listOf("V" to "void", "I" to "int", "[B" to "[B", "[[Lx/Y;" to "[[Lx.Y;", "Lx/Y;" to "x.Y")
        for ((code, spelled) in returns) assertEquals(spelled, DexMethod.parse("La/B;->m()$code")!!.returnType)
    }

    @Test
    fun needsAReturnType() {
        assertNull(DexMethod.parse("La/B;->m()"))
        assertNull(DexMethod.parse("La/B;->m()VV"))
        assertNull(DexMethod.parse("La/B;->m()X"))
        assertNull(DexMethod.parse("La/B;->m()Lx/Y"))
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
    fun theDescriptorOfASpelledMethodIsTheDexOne() {
        val method = DexMethod("a.B\$C", "m", listOf("int", "[Ljava.lang.String;", "d.E"), "void")
        assertEquals("La/B\$C;->m(I[Ljava/lang/String;Ld/E;)V", method.descriptor)
        assertEquals(method, DexMethod.parse(method.descriptor))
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
    fun aClassDescriptorDoesNotStartWithAnArrayBracket() {
        assertNull(DexMethod.parse("La/B;->m(L[Ljava/lang/String;)V"))
        assertNull(DexMethod.parse("La/B;->m()L[I;"))
        assertNull(DexMethod.parse("L[La/B;->m()V"))
    }

    @Test
    fun whatIsNotADescriptorIsNull() {
        for (bad in listOf(
            "", "garbage", "a.B.m()", "La/B;m()V", "La/B;->()V", "L;->m()V", "La/B;->m(V)V", "La/B;->m(L;)V",
            "La/B;->m(La/C)V", "La/B;->m([)V", "La.B;->m()V", "La/B;->m(La.C;)V", "La;b;->m()V", "La/B;->m(I", "La/B;->mI)V", "Ia/B;->m()V", "La/B;->m()V extra",
        )) {
            assertNull(bad, DexMethod.parse(bad))
        }
    }
}
