package com.bilibili.ship.theseus.ugc.endpage

/** Stand-ins for the host's end page widgets, with the few View methods the rule calls. */
open class Child {
    var visibility = 0
}

class CardList : Child() {
    private var adapter: Any? = Any()

    fun setAdapter(value: Any?) {
        adapter = value
    }

    /** What the portrait page does when cards arrive. */
    fun cardsArrive() {
        visibility = 0
    }

    val showsCards get() = visibility == 0 && adapter != null
}

class FakeView(private val children: Map<String, Child>) {
    inner class Resources {
        fun getIdentifier(name: String, type: String, app: String): Int =
            if (type == "id" && app == "host") children.keys.indexOf(name) + 1 else 0
    }

    class Context {
        fun getPackageName() = "host"
    }

    fun getResources() = Resources()
    fun getContext() = Context()
    fun findViewById(id: Int): Child? = children.values.elementAtOrNull(id - 1)
    fun shown(): Set<String> = children.filterValues { it.visibility == 0 }.keys
}

class UGCHalfScreenEndPageWidget {
    val view = FakeView(listOf("video_center_container", "replay", "share").associateWith { Child() })
}

open class FullScreenWidget {
    val list = CardList()
    val view = FakeView(
        mapOf(
            "recommend_txt" to Child(), "related_countdown_cancel" to Child(), "recycler" to list,
            "replay" to Child(), "share" to Child(),
        ),
    )
}

class UGCHorizontalFullScreenEndPageWidget : FullScreenWidget()

class UGCVerticalFullScreenEndPageWidget : FullScreenWidget()
