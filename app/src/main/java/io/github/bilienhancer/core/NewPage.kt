package io.github.bilienhancer.core

/** The Compose video page Bilibili is moving its video pages to, with a player of its own. Names here are 9.25's. */
internal object NewPage {
    private const val SEEK = "com.bilibili.ship.theseus2.united.player.seek"
    private const val MENU = "com.bilibili.ship.theseus2.united.page.menu.DefaultMenuService"
    const val DRAW_SCOPE = "androidx.compose.ui.graphics.drawscope.DrawScope"
    private const val MODIFIER = "androidx.compose.ui.Modifier"
    private const val COMPOSER = "androidx.compose.runtime.Composer"
    private const val MINI = "com.bilibili.ship.theseus2.miniplayer"
    private const val END_UI = "video.biz.detail.ugc.endpage"
    private const val BANGUMI_END = "com.bilibili.ship.theseus2.ogv.endpage"
    private const val TEXT = "java.lang.String"
    private const val FUNCTION0 = "kotlin.jvm.functions.Function0"
    private const val FUNCTION1 = "kotlin.jvm.functions.Function1"
    private const val FUNCTION2 = "kotlin.jvm.functions.Function2"

    /** Runs at every step of the playback and answers the progress bar's next state. */
    val progress = MethodRef("$SEEK.PlayerSeekService\$14\$1", "invokeSuspend", listOf("java.lang.Object"))

    /** Draws the progress bar, whose track it fills through [flatTrack] or [roundTrack]. 9.22 has a Material progress bar's lambda by this name. */
    val bar = MethodRef("dg42", "invoke", listOf("java.lang.Object"), holds = "androidx.compose.ui.graphics.Path")

    /** `(width, scope, left, top, height, filled, color)`. 9.26 takes the scope last. */
    val flatTrack = MethodRef("$SEEK.ui.PlayerSeekBarWidgetKt", "b", listOf("float", DRAW_SCOPE, "float", "float", "float", "float", "long"))

    /** `(outerRight, left, width, scope, outerLeft, top, height, radius, filled, color)` */
    val roundTrack = MethodRef(
        "$SEEK.ui.PlayerSeekBarWidgetKt", "c",
        listOf("float", "float", "float", DRAW_SCOPE, "float", "float", "float", "float", "float", "long"),
    )

    /** Draws the thin line under the video, shown while the controls are hidden. 9.26 merged it with a lambda that scales a view. */
    val line = MethodRef("wdl2", "invoke", listOf("java.lang.Object"))

    /** Fills the player's 更多 panel. 9.26 does it in a static method that takes the menu first. */
    val menu = MethodRef(MENU, "e")

    /** A tap on an item of that panel. */
    val menuClick = MethodRef("$MENU\$keepPlaybackSettingsPanelShowing\$2\$1\$5\$1\$1", "invoke", listOf("ym32"))

    /** Builds the 更多 panel of the landscape full screen, which its last argument closes. */
    val fullMenu = MethodRef("com.bilibili.ship.theseus2.united.player.settings.FullscreenPlayerSettings", "a", listOf("boolean", "kotlin.jvm.functions.Function0"))

    /** Lays that panel out: `(fillHeight, modifier, content, composer, changed)`. */
    val fullMenuLayout = MethodRef("ctk0", "f", listOf("boolean", MODIFIER, "kotlin.jvm.functions.Function3", COMPOSER, "int"))

    /** Composes a video's title: `(text, color, expanded, overflow, inline, onTextLayout, modifier, composer, changed)`. */
    val title = MethodRef(
        "znz2", "c",
        listOf("androidx.compose.ui.text.AnnotatedString", "long", "boolean", "int", "java.util.Map", "kotlin.jvm.functions.Function1", MODIFIER, COMPOSER, "int"),
    )

    /** The small window's player takes up the video in its argument, null for none. */
    val window = MethodRef("$MINI.MiniPlayerPlaybackSession", "L", listOf("com.bilibili.ship.theseus2.keel.player.TheseusPlayableImpl"))

    /** Composes that window for its session, the first argument, again at every step of the playback. */
    val windowContent = MethodRef("$MINI.MiniPlayerVertexFactoryKt", "b", listOf(
        "$MINI.MiniPlayerPlaybackSession", "$MINI.l", "ojq1", "java.lang.String", "boolean", FUNCTION0, FUNCTION0, FUNCTION1, FUNCTION2,
        FUNCTION0, FUNCTION0, FUNCTION1, FUNCTION1, "boolean", FUNCTION0, MODIFIER, COMPOSER, "int", "int",
    ))

    /** Composes the window's progress bar: `(changed, position, length, composer, modifier)`. */
    val windowBar = MethodRef("$MINI.MiniPlayerVertexFactoryKt", "g", listOf("int", "long", "long", COMPOSER, MODIFIER))

    /**
     * Builds what a video's end screen composes from: `(scene, windowSize, halfScreenLayout, title, back, cards,
     * animateInsertion, animateRemoval, firstCard, actions, author, chargeRank, expanded, exposeRatio, scroll, countdown)`.
     * The old page has the same end screen for some users.
     */
    val endState = MethodRef("x2z2", "<init>", listOf(
        "$END_UI.UGCEndPageDisplayScene", "$END_UI.UGCEndPageWindowSize", "$END_UI.UGCEndPageHalfScreenLayout", TEXT, TEXT, "java.util.List",
        "boolean", "boolean", TEXT, "rwy2", "vwy2", "exy2", "boolean", "float", "float", "y1z2",
    ))

    /** Whether that screen counts down to its first card, asked again at every second. */
    val endCountdown = MethodRef("com.bilibili.ship.theseus2.ugc.endpage.UGCEndPageContinuousPlayService", "a")

    /** The same on the old page. */
    val oldEndCountdown = MethodRef("com.bilibili.ship.theseus.ugc.endpage.UGCEndPageExperimentService", "m")

    /** Shows a bangumi's end screen in a layout. Runs again without one when the coroutine goes on. */
    val bangumiEnd = MethodRef("$BANGUMI_END.OgvEndPageService", "c", listOf("$BANGUMI_END.OgvEndPageLayout", "kotlin.coroutines.Continuation"))

    /** The cards of that screen, of which the first one's countdown opens it. An `ArrayList`, as callers cast it to one. */
    val bangumiEndCards = MethodRef("$BANGUMI_END.OgvEndPageActionOwner", "d")

    /** The milliseconds of a `kotlin.time.Duration`'s raw value: nanoseconds, or milliseconds when the lowest bit is set. */
    fun millis(duration: Long): Int =
        (if (duration and 1L == 0L) (duration shr 1) / NANOS else duration shr 1).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()

    /** The raw value of a `kotlin.time.Duration` of [ms]. */
    fun duration(ms: Int): Long = ms * NANOS shl 1

    private const val NANOS = 1_000_000L
}

/** Where the progress bar being drawn has its track, in pixels of its canvas. */
data class BarTrack(val left: Float, val top: Float, val width: Float, val height: Float)

/** The track of the bar being drawn, null between two bars. Drawing runs on the main thread only. */
private var track: BarTrack? = null

/** The host's `DrawScope`, null until a line was drawn. */
private var drawScope: Class<*>? = null

/** [draw] gets the scope a bar was drawn on and its track there, null for all of the scope. */
internal fun newBarRules(draw: (scope: Any, track: BarTrack?) -> Unit): List<Rule.Method> = listOf(
    Rule.Method(NewPage.flatTrack) { call ->
        val (width, left, top, height) = call.args.filterIsInstance<Float>()
        track = BarTrack(left, top, width, height)
        Outcome.Proceed
    },
    Rule.Method(NewPage.roundTrack) { call ->
        track = BarTrack(call.float(1), call.float(5), call.float(2), call.float(6))
        Outcome.Proceed
    },
    Rule.Method(NewPage.bar) { call ->
        track = null
        Outcome.After { track?.let { draw(checkNotNull(call.args[0]), it) } }
    },
    Rule.Method(NewPage.line) { call ->
        val scope = checkNotNull(call.args[0])
        // Not Class.forName: R8 renames a Compose class named in it to the module's own copy.
        val type = drawScope ?: call.loader.loadClass(NewPage.DRAW_SCOPE).also { drawScope = it }
        if (type.isInstance(scope)) Outcome.After { draw(scope, null) } else Outcome.Proceed
    },
)

private fun Call.float(index: Int) = args[index] as Float

/** [seen] gets the step that ran, which holds the page's player, and the progress bar state it answered. */
internal fun newPlayerRule(seen: (step: Any, state: Any) -> Unit) = Rule.Method(NewPage.progress) { call ->
    Outcome.Transform { state -> state.also { seen(checkNotNull(call.receiver), checkNotNull(it)) } }
}

/** [playing] gets the session of the small window that plays a video, or is about to. [marked] answers its bar's modifier. */
internal fun newWindowRules(playing: (session: Any) -> Unit, marked: (modifier: Any) -> Any?): List<Rule.Method> = listOf(
    Rule.Method(NewPage.window, optional = true) { call ->
        if (call.args[0] != null) playing(checkNotNull(call.receiver))
        Outcome.Watched
    },
    Rule.Method(NewPage.windowContent, optional = true) { call ->
        playing(checkNotNull(call.args[0]))
        Outcome.Watched
    },
    Rule.Method(NewPage.windowBar, optional = true) { call ->
        val modifier = marked(checkNotNull(call.args[4]))
        if (modifier == null) Outcome.Proceed else Outcome.Rewrite(call.args.toMutableList().also { it[4] = modifier })
    },
)

/** [badged] gets the arguments the new page composes a title with, and answers others to put the badge in front, or null. */
internal fun newTitleRule(badged: (loader: ClassLoader, args: List<Any?>) -> List<Any?>?) = Rule.Method(NewPage.title, optional = true) { call ->
    badged(call.loader, call.args)?.let(Outcome::Rewrite) ?: Outcome.Proceed
}
