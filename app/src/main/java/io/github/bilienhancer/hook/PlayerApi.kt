package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Bvid
import io.github.bilienhancer.core.StandInId
import io.github.bilienhancer.core.VideoPage
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/** The player's public API as the host spells it, resolved once from the interfaces and classes Bilibili does not rename. */
internal class PlayerApi(private val loader: ClassLoader) {
    private val container = loader.load("tv.danmaku.biliplayerv2.IPlayerContainer")
    private val core = loader.load("tv.danmaku.biliplayerv2.service.IPlayerCoreService")
    private val observer = loader.load("tv.danmaku.biliplayerv2.service.PlayerProgressObserver")
    private val widget = loader.load("tv.danmaku.biliplayerv2.widget.IFunctionWidget")
    private val absWidget = loader.load("tv.danmaku.biliplayerv2.widget.AbsFunctionWidget")
    private val playerContainer = loader.load("tv.danmaku.biliplayerv2.PlayerContainer")

    private val getCore = container.publicMethod("getPlayerCoreService")
    // The page decides which director runs: the legacy one answers getVideoPlayDirectorService, the theseus page's V3 one throws there.
    private val getDirector = loader.load("tv.danmaku.biliplayerv2.PlayerContainerKt").publicMethod("getPlayDirector", playerContainer)
    private val getPosition = core.publicMethod("getCurrentPosition")
    private val getSpeed = runCatching { core.publicMethod("getPlaySpeed", Boolean::class.javaPrimitiveType!!) }.getOrNull()
    private val registerSeek = runCatching {
        core.publicMethod("registerSeekObserver", loader.load("tv.danmaku.biliplayerv2.service.PlayerSeekObserver"))
    }.getOrNull()
    private val seek = core.publicMethod("seekTo", Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!)
    private val register = core.publicMethod("registerPlayerProgressObserver", observer)
    private val getCurrentQuality = runCatching { core.publicMethod("getCurrentQuality") }.getOrNull()
    private val getCurrentAudioStream = runCatching { core.publicMethod("getCurrentAudioStream") }.getOrNull()
    private val getCurrentPlayUrl = runCatching { core.publicMethod("getCurrentPlayUrl", Boolean::class.javaPrimitiveType!!) }.getOrNull()
    private val getTag = widget.publicMethod("getTag")
    private val getView = absWidget.publicMethod("getView")
    private val getParams = loader.load("tv.danmaku.biliplayerv2.service.IPlayDirector").publicMethod("getCurrentPlayableParams")
    private val getDisplay = loader.load("tv.danmaku.biliplayerv2.service.Video\$PlayableParams").publicMethod("getDisplayParams")
    private val display = loader.load("tv.danmaku.biliplayerv2.service.Video\$DisplayParams")
    private val getAvid = display.publicMethod("getAvid")
    private val getCid = display.publicMethod("getCid")

    private val containerFields = HashMap<Class<*>, Field?>()

    fun core(container: Any): Any = call(getCore, container)!!

    fun director(container: Any): Any = call(getDirector, null, container)!!

    fun position(core: Any): Int = call(getPosition, core) as Int

    // The host's getPlaySpeed default argument is false. Older hosts can fall back to progress samples.
    fun speed(core: Any): Float? = getSpeed?.let { runCatching { call(it, core, false) as? Float }.getOrNull() }

    fun currentQuality(core: Any): Int =
        getCurrentQuality?.let { runCatching { (call(it, core) as? Number)?.toInt() ?: 0 }.getOrDefault(0) }
            ?.takeIf { it > 0 } ?: 0

    fun currentAudioStream(core: Any): Int =
        getCurrentAudioStream?.let { runCatching { (call(it, core) as? Number)?.toInt() ?: 0 }.getOrDefault(0) }
            ?.takeIf { it > 0 } ?: 0

    fun currentPlayUrl(core: Any, audio: Boolean): String =
        getCurrentPlayUrl?.let { runCatching { call(it, core, audio) as? String }.getOrNull() }.orEmpty()

    fun seekTo(core: Any, ms: Int) {
        call(seek, core, ms, false)
    }

    fun tag(widget: Any): String? = call(getTag, widget) as? String

    fun view(widget: Any): Any = call(getView, widget)!!

    /** The page the player has loaded, null while it has none or the video has no BV id of its own. */
    fun page(director: Any): VideoPage? {
        val params = call(getParams, director) ?: return null
        val shown = call(getDisplay, params) ?: return null
        val aid = call(getAvid, shown) as Long
        val cid = call(getCid, shown) as Long
        return if (aid in Bvid.AIDS && !StandInId.isOne(aid) && cid > 0) VideoPage(aid, cid) else null
    }

    /** The player container a function widget keeps. R8 names the field, so it is found by its type. */
    fun containerOf(widget: Any): Any? {
        val field = synchronized(containerFields) {
            containerFields.getOrPut(widget.javaClass) {
                generateSequence<Class<*>>(widget.javaClass) { it.superclass }
                    .flatMap { it.declaredFields.asSequence() }
                    .firstOrNull { playerContainer.isAssignableFrom(it.type) }
                    ?.also { it.isAccessible = true }
            }
        }
        return field?.get(widget)
    }

    /** Optional on older hosts. A real seek can be indistinguishable from normal progress at the next tick. */
    fun observeSeeks(core: Any, onSeek: (Long) -> Unit) {
        val registration = registerSeek ?: return
        try {
            val proxy = Proxy.newProxyInstance(loader, registration.parameterTypes) { self, method, args ->
                when (method.name) {
                    "onSeekStart" -> (args?.firstOrNull() as? Long)?.let(onSeek)
                    "equals" -> return@newProxyInstance self === args[0]
                    "hashCode" -> return@newProxyInstance System.identityHashCode(self)
                    "toString" -> return@newProxyInstance "BiliEnhancer.SponsorSeek"
                }
                null
            }
            call(registration, core, proxy)
        } catch (_: Exception) {
            // Progress samples still detect discontinuities on hosts without a compatible observer.
        }
    }

    /** Registers [onTick] with the core's progress clock. Equality, hash and text are the proxy's own. */
    fun observe(core: Any, onTick: (position: Int, duration: Int) -> Unit): Any {
        val proxy = Proxy.newProxyInstance(loader, arrayOf(observer)) { self, method, args ->
            when (method.name) {
                "onPlayerProgressChange" -> onTick(args[0] as Int, args[1] as Int)
                "equals" -> return@newProxyInstance self === args[0]
                "hashCode" -> return@newProxyInstance System.identityHashCode(self)
                "toString" -> return@newProxyInstance "BiliEnhancer.SponsorProgress"
            }
            null
        }
        call(register, core, proxy)
        return proxy
    }

    private fun call(method: Method, target: Any?, vararg args: Any?): Any? =
        try {
            method.invoke(target, *args)
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
}
