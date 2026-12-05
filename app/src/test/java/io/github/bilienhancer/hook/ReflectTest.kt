package io.github.bilienhancer.hook

import io.github.bilienhancer.core.DexMethod
import io.github.bilienhancer.core.MethodRef
import io.github.bilienhancer.fakehost.CovariantBridge
import io.github.bilienhancer.fakehost.DescriptorShapes
import io.github.bilienhancer.fakehost.Basket
import io.github.bilienhancer.fakehost.Greeter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ReflectTest {
    private fun resolve(descriptor: String) = testLoader.resolve(checkNotNull(DexMethod.parse(descriptor)) { descriptor })

    @Test
    fun aDescriptorNamesTheDeclaredMethodWhateverItsParameterTypes() {
        assertEquals(Greeter::class.java.getMethod("ping"), resolve("Lio/github/bilienhancer/fakehost/Greeter;->ping()V"))
        assertEquals(
            Greeter::class.java.getMethod("greet", String::class.java, Int::class.javaPrimitiveType),
            resolve("Lio/github/bilienhancer/fakehost/Greeter;->greet(Ljava/lang/String;I)Ljava/lang/String;"),
        )
        assertEquals(
            DescriptorShapes::class.java.getMethod(
                "shapes", Boolean::class.javaPrimitiveType, Long::class.javaPrimitiveType, ByteArray::class.java,
                Array<Array<String>>::class.java, DescriptorShapes.Inner::class.java, DescriptorShapes::class.java,
            ),
            resolve("Lio/github/bilienhancer/fakehost/DescriptorShapes;->shapes(ZJ[B[[Ljava/lang/String;Lio/github/bilienhancer/fakehost/DescriptorShapes\$Inner;Lio/github/bilienhancer/fakehost/DescriptorShapes;)V"),
        )
    }

    @Test
    fun overloadsAreToldApartByTheirParameters() {
        assertEquals(DescriptorShapes::class.java.getMethod("twice", String::class.java), resolve("Lio/github/bilienhancer/fakehost/DescriptorShapes;->twice(Ljava/lang/String;)V"))
        assertEquals(DescriptorShapes::class.java.getMethod("twice", Int::class.javaPrimitiveType), resolve("Lio/github/bilienhancer/fakehost/DescriptorShapes;->twice(I)V"))
    }

    @Test
    fun methodsThatDifferOnlyInTheReturnTypeAreToldApartByIt() {
        val declared = CovariantBridge::class.java.declaredMethods.filter { it.name == "get" }
        assertEquals(2, declared.size)
        assertEquals(declared.single { !it.isBridge }, resolve("Lio/github/bilienhancer/fakehost/CovariantBridge;->get()Ljava/lang/String;"))
        assertEquals(declared.single { it.isBridge }, resolve("Lio/github/bilienhancer/fakehost/CovariantBridge;->get()Ljava/lang/Object;"))
    }

    @Test
    fun aReturnTypeTheMethodDoesNotHaveIsHookMissingWhateverItsNameAndParameters() {
        assertEquals(
            "method io.github.bilienhancer.fakehost.CovariantBridge.get() returning int",
            assertThrows(HookMissing::class.java) { resolve("Lio/github/bilienhancer/fakehost/CovariantBridge;->get()I") }.what,
        )
        assertEquals(
            "method io.github.bilienhancer.fakehost.Greeter.greet(String, int) returning void",
            assertThrows(HookMissing::class.java) { resolve("Lio/github/bilienhancer/fakehost/Greeter;->greet(Ljava/lang/String;I)V") }.what,
        )
    }

    @Test
    fun aConstructorHasNoReturnTypeToMatch() {
        assertEquals(DescriptorShapes::class.java.getConstructor(Int::class.javaPrimitiveType), resolve("Lio/github/bilienhancer/fakehost/DescriptorShapes;-><init>(I)I"))
    }

    @Test
    fun aConstructorIsNamedInit() {
        assertEquals(DescriptorShapes::class.java.getConstructor(Int::class.javaPrimitiveType), resolve("Lio/github/bilienhancer/fakehost/DescriptorShapes;-><init>(I)V"))
    }

    @Test
    fun whatIsNotThereIsHookMissingThatNamesIt() {
        assertEquals("class a.Gone", assertThrows(HookMissing::class.java) { resolve("La/Gone;->m()V") }.what)
        assertEquals("class a.Gone", assertThrows(HookMissing::class.java) { resolve("Lio/github/bilienhancer/fakehost/Greeter;->ping(La/Gone;)V") }.what)
        assertEquals(
            "method io.github.bilienhancer.fakehost.Greeter.pong(int) returning void",
            assertThrows(HookMissing::class.java) { resolve("Lio/github/bilienhancer/fakehost/Greeter;->pong(I)V") }.what,
        )
        assertEquals(
            "constructor io.github.bilienhancer.fakehost.Greeter(int)",
            assertThrows(HookMissing::class.java) { resolve("Lio/github/bilienhancer/fakehost/Greeter;-><init>(I)V") }.what,
        )
    }

    @Test
    fun aMethodRefNamedInitResolvesTheConstructorAndAnyOtherNameTheMethod() {
        val basket = "io.github.bilienhancer.fakehost.Basket"
        assertEquals(
            Basket::class.java.getConstructor(List::class.java, Int::class.javaPrimitiveType),
            testLoader.resolve(MethodRef(basket, "<init>", listOf("java.util.List", "int"))),
        )
        assertEquals(Greeter::class.java.getMethod("ping"), testLoader.resolve(MethodRef("io.github.bilienhancer.fakehost.Greeter", "ping")))
        assertEquals(
            "constructor $basket(int)",
            assertThrows(HookMissing::class.java) { testLoader.resolve(MethodRef(basket, "<init>", listOf("int"))) }.what,
        )
    }

    @Test
    fun resolvingRunsNoStaticInitializer() {
        resolve("Lio/github/bilienhancer/hook/Booby;->m()V")
        assertEquals(0, BoobyInits.count)
    }

    @Test
    fun anExecutableShowsItsOwnerNameAndParameterTypes() {
        assertEquals("io.github.bilienhancer.fakehost.Greeter.greet(java.lang.String,int)", resolve("Lio/github/bilienhancer/fakehost/Greeter;->greet(Ljava/lang/String;I)Ljava/lang/String;").show())
        assertEquals("io.github.bilienhancer.fakehost.DescriptorShapes.<init>(int)", resolve("Lio/github/bilienhancer/fakehost/DescriptorShapes;-><init>(I)V").show())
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
