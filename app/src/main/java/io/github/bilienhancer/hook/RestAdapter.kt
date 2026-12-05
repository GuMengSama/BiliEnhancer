package io.github.bilienhancer.hook

import io.github.bilienhancer.core.AdapterKind
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.Router
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Hooks static `retrofit2.Response.success(Object, okhttp3.Response)`. Every okretro, BiliCall and plain retrofit
 * success passes here after the converter, with the parsed body and the raw response that carries the URL.
 */
class RestAdapter(xposed: XposedInterface, private val router: Router, log: Logger) : HookPoint(AdapterKind.REST.id, xposed, log) {
    private lateinit var request: Method
    private lateinit var url: Method
    private lateinit var encodedPath: Method

    override fun find(classLoader: ClassLoader): Executable {
        val rawType = classLoader.load("okhttp3.Response")
        val target = classLoader.load("retrofit2.Response").publicMethod("success", Any::class.java, rawType)
        if (!Modifier.isStatic(target.modifiers)) throw HookMissing("retrofit2.Response.success is not static")
        request = rawType.publicMethod("request")
        url = request.returnType.publicMethod("url")
        encodedPath = url.returnType.publicMethod("encodedPath")
        return target
    }

    override fun intercept(chain: XposedInterface.Chain): Any? {
        if (!router.isActive(AdapterKind.REST)) return chain.proceed()
        val args = chain.args
        val replaced = try {
            val path = encodedPath.invoke(url.invoke(request.invoke(args[1]))) as String
            router.trace(AdapterKind.REST, path, "JSON")
            val body = args[0]
            if (body == null) null else router.applyRest(path, body).takeUnless { it === body }
        } catch (t: Throwable) {
            warnOnce("could not read the request path", t)
            null
        }
        return if (replaced == null) chain.proceed() else chain.proceed(arrayOf(replaced, args[1]))
    }
}
