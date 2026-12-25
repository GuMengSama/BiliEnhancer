package tv.danmaku.biliplayerv2.widget

import android.view.View

interface IFunctionWidget {
    fun getTag(): String
}

abstract class AbsFunctionWidget : IFunctionWidget {
    abstract fun getView(): View
}
