package com.bilibili.ship.theseus.ogv.endpage

import com.bilibili.ship.theseus.ugc.endpage.Child
import com.bilibili.ship.theseus.ugc.endpage.FakeView
import com.bilibili.ship.theseus.ugc.endpage.FullScreenWidget

class OgvPlayerEndPageHalfFunctionWidget {
    val view = FakeView(
        listOf("headTV", "cover", "play_IV", "title", "recommend_text", "video_stats", "charge", "next_ep_TV", "replay", "share", "share_text")
            .associateWith { Child() },
    )
}

class OgvPlayerEndPageFullScreenFunctionWidget : FullScreenWidget()

class OgvPlayerEndPageVerticalFullScreenFunctionWidget : FullScreenWidget()
