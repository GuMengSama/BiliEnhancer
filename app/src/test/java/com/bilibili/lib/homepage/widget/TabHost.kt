package com.bilibili.lib.homepage.widget

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * Bilibili's bottom bar as of 9.26. Every measure gives a skin's tabs their bottom [lift] back, and keeps the [container]
 * above the part of the [skin]'s picture that reaches below it, without asking for the container's layout.
 */
class TabHost(context: Context, private val container: LinearLayout, private val skin: View, private val lift: Int) : FrameLayout(context) {
    private val params = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)

    init {
        addView(skin)
        addView(LinearLayout(context).apply { addView(container, params) })
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        params.bottomMargin = if (skin.visibility == View.VISIBLE) 40 else 0
        for (i in 0 until container.childCount) {
            val tab: View = container.getChildAt(i)
            if (tab.paddingBottom != lift) tab.setPadding(0, 0, 0, lift)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
