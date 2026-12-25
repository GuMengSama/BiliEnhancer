package io.github.bilienhancer.core

private const val HALF_ONLY = 0
private const val ALL = 1

private val scope = IntSetting("end_page_scope", "去除范围", HALF_ONLY..ALL, HALF_ONLY) { if (it == ALL) "全部" else "仅半屏" }

private const val WIDGET = "tv.danmaku.biliplayerv2.widget.AbsFunctionWidget"
internal val WIDGET_SHOWN = MethodRef(WIDGET, "onWidgetShow", listOf("$WIDGET\$Configuration"))

private const val INVISIBLE = 4
private const val GONE = 8

/** The recommendations of a page. [hidden] views keep their room, as the buttons are laid out from them. */
private class Page(val half: Boolean, val hidden: List<String> = emptyList(), val gone: List<String> = emptyList(), val list: String? = null)

private val fullscreen = Page(half = false, gone = listOf("recommend_txt", "related_countdown_cancel"), list = "recycler")

private val pages = mapOf(
    "com.bilibili.ship.theseus.ugc.endpage.UGCHalfScreenEndPageWidget" to Page(half = true, hidden = listOf("video_center_container")),
    "com.bilibili.ship.theseus.ugc.endpage.UGCHorizontalFullScreenEndPageWidget" to fullscreen,
    "com.bilibili.ship.theseus.ugc.endpage.UGCVerticalFullScreenEndPageWidget" to fullscreen,
    "com.bilibili.ship.theseus.ogv.endpage.OgvPlayerEndPageHalfFunctionWidget" to
        Page(half = true, hidden = listOf("headTV", "cover", "play_IV", "title", "recommend_text", "video_stats", "charge")),
    "com.bilibili.ship.theseus.ogv.endpage.OgvPlayerEndPageFullScreenFunctionWidget" to fullscreen,
    "com.bilibili.ship.theseus.ogv.endpage.OgvPlayerEndPageVerticalFullScreenFunctionWidget" to fullscreen,
)

private fun hide(widget: Any, page: Page) {
    fun Any.read(getter: String): Any = javaClass.getMethod(getter).invoke(this)!!
    val int = Int::class.javaPrimitiveType!!
    val string = String::class.java
    val root = widget.read("getView")
    val resources = root.read("getResources")
    val app = root.read("getContext").read("getPackageName")
    val idOf = resources.javaClass.getMethod("getIdentifier", string, string, string)
    fun find(name: String): Any? =
        root.javaClass.getMethod("findViewById", int).invoke(root, idOf.invoke(resources, name, "id", app))
    fun Any.show(visibility: Int) = javaClass.getMethod("setVisibility", int).invoke(this, visibility)
    page.hidden.forEach { find(it)?.show(INVISIBLE) }
    page.gone.forEach { find(it)?.show(GONE) }
    // The portrait page shows its list again whenever cards arrive. Without an adapter the list stays empty, and binds no
    // first card, whose countdown opens that video.
    page.list?.let(::find)?.let { list ->
        list.show(GONE)
        list.javaClass.methods.single { it.name == "setAdapter" && it.parameterCount == 1 }.invoke(list, null)
    }
}

/** Whether the scope takes the recommendations off a page. */
private fun covers(half: Boolean) = half || scope.value == ALL

private const val TITLE = 3
private const val CARDS = 5
private const val FIRST_CARD = 8
private const val COUNTDOWN = 15

/** Whether the end screen composed last lost its cards, of a video and of a bangumi. Both run on the main thread only. */
private var videoCovered = false
private var bangumiCovered = false

private var countedCard: Any? = null

/**
 * The end screens drawn by Compose leave out what they get no cards for. Values are read with care, as a rule that throws
 * would turn the feature off on the other pages too.
 */
private val composeRules = listOf(
    Rule.Method(NewPage.endState, optional = true) { call ->
        val scene = call.args[0] as? Enum<*>
        val half = scene?.name == "HALF_SCREEN"
        videoCovered = scene != null && covers(half)
        if (!videoCovered) return@Method Outcome.Proceed
        // The state is built again at every change of the screen, at first without cards.
        if (!(call.args[CARDS] as? List<*>).isNullOrEmpty()) {
            val first = call.args[FIRST_CARD]
            if (first != countedCard) Blocked.add(1)
            countedCard = first
        }
        Outcome.Rewrite(call.args.toMutableList().also {
            it[TITLE] = ""
            it[CARDS] = emptyList<Any>()
            // A half screen with one has its buttons at the top, and would show them twice without it.
            if (!half) it[COUNTDOWN] = null
        })
    },
    countdownRule(NewPage.endCountdown),
    countdownRule(NewPage.oldEndCountdown),
    Rule.Method(NewPage.bangumiEnd, optional = true) { call ->
        val layout = call.args[0] as? Enum<*> ?: return@Method Outcome.Proceed
        bangumiCovered = covers(half = layout.name == "Half")
        if (bangumiCovered) Blocked.add(1)
        Outcome.Watched
    },
    Rule.Method(NewPage.bangumiEndCards, optional = true) {
        if (bangumiCovered) Outcome.Return(ArrayList<Any>()) else Outcome.Proceed
    },
)

private fun countdownRule(target: MethodRef) = Rule.Method(target, optional = true) {
    if (videoCovered) Outcome.Return(false) else Outcome.Proceed
}

internal val endPage = Feature(
    key = Features.END_PAGE,
    tally = Tally.BLOCKS,
    title = "去除播放结束推荐",
    summary = "保留重播、分享等按钮",
    category = Category.PLAYER,
    topic = Topic.PLAYER_RELATE,
    defaultOn = false,
    setting = scope,
    rules = listOf(
        // The player's one call that shows a widget. The pages set their own views visible inside it.
        Rule.Method(WIDGET_SHOWN) { call ->
            val widget = call.receiver ?: return@Method Outcome.Proceed
            val page = pages[widget.javaClass.name]?.takeIf { covers(it.half) } ?: return@Method Outcome.Proceed
            Blocked.add(1)
            Outcome.After { hide(widget, page) }
        },
    ) + composeRules,
)
