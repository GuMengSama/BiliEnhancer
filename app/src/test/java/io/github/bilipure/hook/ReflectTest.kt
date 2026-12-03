package io.github.bilipure.hook

import io.github.bilipure.core.DexMethod
import io.github.bilipure.core.MethodRef
import io.github.bilipure.fakehost.CovariantBridge
import io.github.bilipure.fakehost.DescriptorShapes
import io.github.bilipure.fakehost.Basket
import io.github.bilipure.fakehost.Greeter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ReflectTest {
    private fun resolve(descriptor: String) = testLoader.resolve(checkNotNull(DexMethod.parse(descriptor)) { descriptor })

    @Test
    fun aDescriptorNamesTheDeclaredMethodWhateverItsParameterTypes() {
        assertEquals(Greeter::class.java.getMethod("ping"), resolve("Lio/github/bilipure/fakehost/Greeter;->ping()V"))
        assertEquals(
            Greeter::class.java.getMethod("greet", String::class.java, Int::class.javaPrimitiveType),
            resolve("Lio/github/bilipure/fakehost/Greeter;->greet(Ljava/lang/String;I)Ljava/lang/String;"),
        )
        assertEquals(
            DescriptorShapes::class.java.getMethod(
                "shapes", Boolean::class.javaPrimitiveType, Long::class.javaPrimitiveType, ByteArray::class.java,
                Array<Array<String>>::class.java, DescriptorShapes.Inner::class.java, DescriptorShapes::class.java,
            ),
            resolve("Lio/github/bilipure/fakehost/DescriptorShapes;->shapes(ZJ[B[[Ljava/lang/String;Lio/github/bilipure/fakehost/DescriptorShapes\$Inner;Lio/github/bilipure/fakehost/DescriptorShapes;)V"),
        )
    }

    @Test
    fun overloadsAreToldApartByTheirParameters() {
        assertEquals(DescriptorShapes::class.java.getMethod("twice", String::class.java), resolve("Lio/github/bilipure/fakehost/DescriptorShapes;->twice(Ljava/lang/String;)V"))
        assertEquals(DescriptorShapes::class.java.getMethod("twice", Int::class.javaPrimitiveType), resolve("Lio/github/bilipure/fakehost/DescriptorShapes;->twice(I)V"))
    }

    @Test
    fun methodsThatDifferOnlyInTheReturnTypeAreToldApartByIt() {
        val declared = CovariantBridge::class.java.declaredMethods.filter { it.name == "get" }
        assertEquals(2, declared.size)
        assertEquals(declared.single { !it.isBridge }, resolve("Lio/github/bilipure/fakehost/CovariantBridge;->get()Ljava/lang/String;"))
        assertEquals(declared.single { it.isBridge }, resolve("Lio/github/bilipure/fakehost/CovariantBridge;->get()Ljava/lang/Object;"))
    }

    @Test
    fun aReturnTypeTheMethodDoesNotHaveIsHookMissingWhateverItsNameAndParameters() {
        assertEquals(
            "method io.github.bilipure.fakehost.CovariantBridge.get() returning int",
            assertThrows(HookMissing::class.java) { resolve("Lio/github/bilipure/fakehost/CovariantBridge;->get()I") }.what,
        )
        assertEquals(
            "method io.github.bilipure.fakehost.Greeter.greet(String, int) returning void",
            assertThrows(HookMissing::class.java) { resolve("Lio/github/bilipure/fakehost/Greeter;->greet(Ljava/lang/String;I)V") }.what,
        )
    }

    @Test
    fun aConstructorHasNoReturnTypeToMatch() {
        assertEquals(DescriptorShapes::class.java.getConstructor(Int::class.javaPrimitiveType), resolve("Lio/github/bilipure/fakehost/DescriptorShapes;-><init>(I)I"))
    }

    @Test
    fun aConstructorIsNamedInit() {
        assertEquals(DescriptorShapes::class.java.getConstructor(Int::class.javaPrimitiveType), resolve("Lio/github/bilipure/fakehost/DescriptorShapes;-><init>(I)V"))
    }

    @Test
    fun whatIsNotThereIsHookMissingThatNamesIt() {
        assertEquals("class a.Gone", assertThrows(HookMissing::class.java) { resolve("La/Gone;->m()V") }.what)
        assertEquals("class a.Gone", assertThrows(HookMissing::class.java) { resolve("Lio/github/bilipure/fakehost/Greeter;->ping(La/Gone;)V") }.what)
        assertEquals(
            "method io.github.bilipure.fakehost.Greeter.pong(int) returning void",
            assertThrows(HookMissing::class.java) { resolve("Lio/github/bilipure/fakehost/Greeter;->pong(I)V") }.what,
        )
        assertEquals(
            "constructor io.github.bilipure.fakehost.Greeter(int)",
            assertThrows(HookMissing::class.java) { resolve("Lio/github/bilipure/fakehost/Greeter;-><init>(I)V") }.what,
        )
    }

    @Test
    fun aMethodRefNamedInitResolvesTheConstructorAndAnyOtherNameTheMethod() {
        val basket = "io.github.bilipure.fakehost.Basket"
        assertEquals(
            Basket::class.java.getConstructor(List::class.java, Int::class.javaPrimitiveType),
            testLoader.resolve(MethodRef(basket, "<init>", listOf("java.util.List", "int"))),
        )
        assertEquals(Greeter::class.java.getMethod("ping"), testLoader.resolve(MethodRef("io.github.bilipure.fakehost.Greeter", "ping")))
        assertEquals(
            "constructor $basket(int)",
            assertThrows(HookMissing::class.java) { testLoader.resolve(MethodRef(basket, "<init>", listOf("int"))) }.what,
        )
    }

    @Test
    fun resolvingRunsNoStaticInitializer() {
        resolve("Lio/github/bilipure/hook/Booby;->m()V")
        assertEquals(0, BoobyInits.count)
    }

    @Test
    fun anExecutableShowsItsOwnerNameAndParameterTypes() {
        assertEquals("io.github.bilipure.fakehost.Greeter.greet(java.lang.String,int)", resolve("Lio/github/bilipure/fakehost/Greeter;->greet(Ljava/lang/String;I)Ljava/lang/String;").show())
        assertEquals("io.github.bilipure.fakehost.DescriptorShapes.<init>(int)", resolve("Lio/github/bilipure/fakehost/DescriptorShapes;-><init>(I)V").show())
    }
}

object BoobyInits {
    var count = 0
}

class Booby {
    fun m() {}

    companion object {
        init {
            BoobyInits.count++
        }
    }
}
