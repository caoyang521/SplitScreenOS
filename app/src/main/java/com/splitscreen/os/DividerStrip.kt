package com.splitscreen.os

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/**
 * 极细分隔线：只有 1px 竖线 + 中间三个小点，其余全透明。
 * 控件的可触摸宽度（约 20dp）比可见线条宽，便于拖动，但视觉上几乎不可见。
 */
class DividerStrip(context: Context) : View(context) {

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x33FFFFFF
        strokeWidth = 1f
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x59FFFFFF }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        canvas.drawLine(cx, 0f, cx, height.toFloat(), line)
        val cy = height / 2f
        for (i in -1..1) {
            canvas.drawCircle(cx, cy + i * 13f, 1.4f, dot)
        }
    }
}
