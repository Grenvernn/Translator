package com.gametrans.app.service

import android.content.Context
import android.util.AttributeSet
import android.widget.ScrollView

class ResultScrollView(context: Context, attrs: AttributeSet) : ScrollView(context, attrs) {
    var maximumHeight: Int = Int.MAX_VALUE

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val availableHeight = if (heightMode == MeasureSpec.UNSPECIFIED) {
            maximumHeight
        } else {
            MeasureSpec.getSize(heightMeasureSpec).coerceAtMost(maximumHeight)
        }
        val boundedMode = if (heightMode == MeasureSpec.EXACTLY) heightMode else MeasureSpec.AT_MOST
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(availableHeight, boundedMode))
    }
}
