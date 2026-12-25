package io.github.bilienhancer.core

import java.lang.reflect.Modifier
import java.math.BigDecimal
import java.util.WeakHashMap
import kotlin.math.abs

/** Bilibili ships two players: the Android one, and the KMP one it is moving video pages to. Each has its own copy of the speed code. */
internal object PlaySpeed {
    private const val EXPERIMENT = "utils.LongPressSpeedExperiment"

    /** The speed a long press plays at. Names here are 9.25's. */
    val pressSpeed = MethodRef("twf2", "b", listOf("com.bilibili.lib.media.resource.MediaResource"))
    val kmpPressSpeed = MethodRef("dk10", "a", listOf("squ2", "java.lang.Float"))

    /** `LongPressSpeedConfig(group)`, built once from the experiment group the server put this device in. */
    val group = MethodRef("e2k1", "<init>", listOf("com.bilibili.playerbizcommonv2.$EXPERIMENT"))
    val kmpGroup = MethodRef("f2k1", "<init>", listOf("com.bilibili.playerbizcommon3.$EXPERIMENT"))

    /** Whether a stream of that many frames a second may play at 3x, 0 when the caller does not know. */
    val frameRate = MethodRef("twf2", "c", listOf("float"))
    val kmpFrameRate = MethodRef("uwf2", "a", listOf("float"))

    /** A long press starting. The Android player answers whether it took the press, the KMP one the speed, null when it did not. */
    val press = MethodRef("com.bilibili.ship.theseus.united.player.TripleSpeedService\$runOldTripleSpeed\$1\$listener\$1", "onLongPress", listOf("android.view.MotionEvent"))
    val kmpPress = MethodRef("com.bilibili.ship.theseus2.united.player.TripleSpeedService\$a", "a")

    /** Every touch on the player. */
    val touch = MethodRef("com.bilibili.playerbizcommon.gesture.GestureService", "dispatchTouchEvent", listOf("android.view.MotionEvent"))
    val kmpTouch = MethodRef(
        "com.bilibili.ship.theseus2.united.player.gesture.TheseusPlayerGestureService", "A",
        listOf("com.bilibili.ship.theseus2.united.player.gesture.TheseusPlayerTouchAction", "long", "long", "int", "long"),
    )

    fun same(a: Float, b: Float): Boolean = abs(a - b) < 0.01f

    /** `3x`, `1.25x`. */
    fun label(speed: Float): String = BigDecimal(speed.toString()).stripTrailingZeros().toPlainString() + "x"
}

private const val STEPS = 4

/** Up to 3x: the native players play anything faster at 3x, and at 2x from 50 frames a second up. */
private val customSpeed = IntSetting("long_press_speed_value", "长按倍速", 2..3 * STEPS, 3 * STEPS) { PlaySpeed.label(it / STEPS.toFloat()) }

internal val longPressSpeed = Feature(
    key = Features.LONG_PRESS_SPEED,
    title = "自定义长按倍速",
    summary = "50 帧以上的视频最高 2x",
    category = Category.PLAYER,
    topic = Topic.PLAYER_SPEED,
    setting = customSpeed,
    rules = listOf(PlaySpeed.pressSpeed, PlaySpeed.kmpPressSpeed).map { point ->
        Rule.Method(point) { Outcome.Return(customSpeed.value / STEPS.toFloat()) }
    },
)

/** The group with 3x in its menu for each group without, and the long press speed that the move would otherwise change. */
private enum class Group(val with3x: String, val pressSpeed: Float?) {
    TripleSpeed("Speed2And3x", 3f),
    Speed1_5("Speed2And3x", 1.5f),

    /** The KMP player's name for [Speed1_5]. */
    Speed1Point5("Speed2And3x", 1.5f),
    Speed2("Speed2And3x", null),
    SmartLongPress("SmartLongPressAnd3x", null),
}

/** One player's move to a group with 3x. Each player reads its own group, at its own time. */
private class GroupMove(config: MethodRef, pressSpeed: MethodRef) {
    @Volatile private var keptPressSpeed: Float? = null

    val rules = listOf(
        Rule.Method(config, decide = ::move),
        // Only after the call: the first one may be what builds the config.
        Rule.Method(pressSpeed) { Outcome.Transform { native -> keptPressSpeed ?: native } },
    )

    private fun move(call: Call): Outcome {
        val now = call.args[0] as Enum<*>
        val group = Group.entries.firstOrNull { it.name == now.name } ?: return Outcome.Proceed
        val target = now.javaClass.enumConstants!!.first { it.name == group.with3x }
        keptPressSpeed = group.pressSpeed
        return Outcome.Rewrite(listOf(target))
    }
}

/**
 * Bilibili refuses 3x for an unknown frame rate too: streams that are not DASH have none, and the KMP vertical page's
 * menu never passes one. Its refusal from 50 frames a second up stays: letting it through would show 3x and play at 2x.
 */
internal val tripleSpeed = Feature(
    key = Features.TRIPLE_SPEED,
    title = "解锁 3 倍速",
    summary = "不含 50 帧以上和已缓存的视频",
    category = Category.PLAYER,
    topic = Topic.PLAYER_SPEED,
    needsRestart = true,
    rules = GroupMove(PlaySpeed.group, PlaySpeed.pressSpeed).rules +
        GroupMove(PlaySpeed.kmpGroup, PlaySpeed.kmpPressSpeed).rules +
        listOf(PlaySpeed.frameRate, PlaySpeed.kmpFrameRate).map { point ->
            Rule.Method(point) { call -> if (call.args[0] == 0f) Outcome.Return(true) else Outcome.Proceed }
        },
)

/** A player's speed: what plays now, the long press included, and the speed it goes back to after one. */
internal interface SpeedControl {
    /** The same object for every press on one player. */
    val player: Any

    fun current(): Float

    fun setNormal(speed: Float)
}

/**
 * Locking makes the long press speed the player's normal one, as picking it in the speed menu would, so the release,
 * a pause and a seek all keep it. The next long press puts the speed before back. Main thread only.
 */
internal class SpeedLock(private val tell: (String) -> Unit) {
    private class Press(val control: SpeedControl, val normal: Float) {
        var startX = Float.NaN
        var startY = 0f
    }

    private class Locked(val speed: Float, val normal: Float)

    private var press: Press? = null

    /** By player: a page under the current one keeps its lock. */
    private val locks = WeakHashMap<Any, Locked>()

    val pressing: Boolean get() = press != null

    /** Ends the lock of [control]'s player, if it still plays at the locked speed. True when it did. */
    fun unlock(control: SpeedControl): Boolean {
        val held = locks.remove(control.player) ?: return false
        if (!PlaySpeed.same(control.current(), held.speed)) return false
        control.setNormal(held.normal)
        tell("已恢复 ${PlaySpeed.label(held.normal)}")
        return true
    }

    /** A long press took hold of [control]'s player, which played at [normal] before. */
    fun pressed(control: SpeedControl, normal: Float) {
        press = Press(control, normal)
    }

    fun released() {
        press = null
    }

    /** The finger is at [x], [y] on a player [height] tall. The first call of a press marks where the slide starts. */
    fun moved(x: Float, y: Float, height: Int) {
        val press = press ?: return
        if (press.startX.isNaN()) {
            press.startX = x
            press.startY = y
            return
        }
        val down = y - press.startY
        if (height <= 0 || down < height * SLIDE || down < abs(x - press.startX)) return
        val speed = press.control.current()
        // The player applies the speed a moment after the press starts.
        if (PlaySpeed.same(speed, press.normal)) return
        this.press = null
        press.control.setNormal(speed)
        locks[press.control.player] = Locked(speed, press.normal)
        // Without the number: from 50 frames a second up a set 3x plays at 2x.
        tell("已锁定倍速，再次长按恢复")
    }

    private companion object {
        /** The share of the player's height to slide down. */
        const val SLIDE = 0.2f
    }
}

object SpeedLockHost {
    /** Shows a short message. Set once by the host runtime before the hooks install. */
    @Volatile var tell: (String) -> Unit = {}
}

private val lock = SpeedLock { SpeedLockHost.tell(it) }

/** [player]'s only `float ()` and only `void (float)`: R8 renames both in every version. */
private class ReflectedSpeed(override val player: Any) : SpeedControl {
    private val float = Float::class.javaPrimitiveType!!
    private val methods = player.javaClass.declaredMethods.filterNot { Modifier.isStatic(it.modifiers) || it.isSynthetic }
    private val read = methods.single { it.returnType == float && it.parameterCount == 0 }
    private val write = methods.single { it.returnType == Void.TYPE && it.parameterTypes.contentEquals(arrayOf(float)) }

    override fun current(): Float = read.invoke(player) as Float

    override fun setNormal(speed: Float) {
        write.invoke(player, speed)
    }
}

private val OWN_PACKAGES = listOf("com.bilibili.ship.", "kntr.")

private fun Any.values(wanted: (Class<*>) -> Boolean): Sequence<Any> =
    javaClass.declaredFields.asSequence().filter { !Modifier.isStatic(it.modifiers) && wanted(it.type) }.mapNotNull { it.isAccessible = true; it.get(this) }

/** The speed control two fields away from [listener]: its service, then that service's player. */
private fun speedOf(listener: Any): SpeedControl {
    val own = { type: Class<*> -> OWN_PACKAGES.any(type.name::startsWith) }
    for (player in listener.values(own).flatMap { it.values(own) }) {
        player.values { it.simpleName == "PlaySpeedControllerImpl" }.firstOrNull()?.let { return ReflectedSpeed(it) }
        // The Android player's manager keeps its setter on the player.
        if (player.values { it.simpleName == "PlaySpeedManagerImpl" }.any()) return ReflectedSpeed(player)
    }
    error("no speed control behind ${listener.javaClass.name}")
}

private fun pressRule(point: MethodRef, handled: Any?, took: (Any?) -> Boolean) = Rule.Method(point) { call ->
    val control = speedOf(checkNotNull(call.receiver))
    if (lock.unlock(control)) return@Method Outcome.Return(handled)
    val normal = control.current()
    Outcome.Transform { result -> result.also { if (took(it)) lock.pressed(control, normal) } }
}

private const val ACTION_MOVE = 2

private fun androidTouch(call: Call): Outcome {
    if (!lock.pressing) return Outcome.Proceed
    val event = checkNotNull(call.args[0])
    fun Any.read(getter: String): Any = javaClass.getMethod(getter).invoke(this)!!
    if (event.read("getActionMasked") != ACTION_MOVE) {
        lock.released()
        return Outcome.Proceed
    }
    val height = checkNotNull(call.receiver).read("getGestureHeight") as Int
    lock.moved(event.read("getX") as Float, event.read("getY") as Float, height)
    return Outcome.Watched
}

/** The KMP player reports a second finger as one more move, not as an action of its own. */
internal fun isSlide(action: Enum<*>, fingers: Int): Boolean = action.name == "Move" && fingers == 1

/** The position packs two floats and the size two ints, x and width in the high half. */
private fun kmpTouch(call: Call): Outcome {
    if (!lock.pressing) return Outcome.Proceed
    if (!isSlide(call.args[0] as Enum<*>, fingers = call.args[3] as Int)) {
        lock.released()
        return Outcome.Proceed
    }
    val position = call.args[1] as Long
    lock.moved(Float.fromBits((position ushr 32).toInt()), Float.fromBits(position.toInt()), (call.args[4] as Long).toInt())
    return Outcome.Watched
}

internal val speedLock = Feature(
    key = Features.SPEED_LOCK,
    title = "长按下滑锁定倍速",
    summary = "长按加速时向下滑动，松手后保持倍速。再次长按恢复。不含竖屏视频",
    category = Category.PLAYER,
    topic = Topic.PLAYER_SPEED,
    rules = listOf(
        pressRule(PlaySpeed.press, handled = true) { it == true },
        pressRule(PlaySpeed.kmpPress, handled = null) { it != null },
        Rule.Method(PlaySpeed.touch, decide = ::androidTouch),
        Rule.Method(PlaySpeed.kmpTouch, decide = ::kmpTouch),
    ),
)
