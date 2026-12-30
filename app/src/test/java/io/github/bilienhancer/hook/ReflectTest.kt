package io.github.bilienhancer.hook

import io.github.bilienhancer.core.DexMethod
import io.github.bilienhancer.core.MethodRef
import io.github.bilienhancer.fakehost.CovariantBridge
import io.github.bilienhancer.fakehost.DescriptorShapes
import io.github.bilienhancer.fakehost.Greeter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ReflectTest {
    private fun resolve(descriptor: String) = testLoader.resolve(checkNotNull(DexMethod.parse(descriptor)) { descriptor })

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
    fun aNameThatNowBelongsToAMethodWithAnotherReturnTypeIsHookMissing() {
        val greet = MethodRef(Greeter::class.java.name, "greet", listOf("java.lang.String", "int"))
        val method = Greeter::class.java.getMethod("greet", String::class.java, Int::class.javaPrimitiveType)
        assertEquals("unchecked", method, testLoader.resolve(greet))
        assertEquals(method, testLoader.resolve(greet.copy(returns = "java.lang.String")))
        assertEquals(
            "method io.github.bilienhancer.fakehost.Greeter.greet(String, int) returning long",
            assertThrows(HookMissing::class.java) { testLoader.resolve(greet.copy(returns = "long")) }.what,
        )
    }

    @Test
    fun resolvingRunsNoStaticInitializer() {
        resolve("Lio/github/bilienhancer/hook/Booby;->m()V")
        assertEquals(0, BoobyInits.count)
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
