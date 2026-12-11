package com.splitscreen.os

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewGroup
import com.splitscreen.os.util.*
import kotlin.math.abs

/**
 * 只有两个窗口的极简分屏容器：左右铺满，中间一条可拖动的分隔条。
 * 双击分隔条恢复 50/50。
 */
class SplitLayout(context: Context) : ViewGroup(context) {

    val panes = arrayOf(PaneView(context), PaneView(context))

    var ratio = 0.5f
        private set

    private val gap = 10.dp(context)
    private val hotZone = 26.dp(context)
    private val linePaint = Paint().apply { isAntiAlias = true; color = 0x33FFFFFF }
    private val activePaint = Paint().apply { isAntiAlias = true; color = C_ACCENT }

    private var dragging = false
    private var dividerX = 0f

    private val gestureDetector = GestureDetector(context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                ratio = 0.5f
                requestLayout()
                invalidate()
                return true
            }
        })

    init {
        setPadding(8.dp(context), 8.dp(context), 8.dp(context), 8.dp(context))
        setBackgroundColor(C_BG0)
        addView(panes[0])
        addView(panes[1])
        setWillNotDraw(false)
    }

    fun setApp(index: Int, pkg: String?) {
        panes.getOrNull(index)?.setApp(pkg)
    }

    fun getApp(index: Int): String? = panes.getOrNull(index)?.packageName

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val innerH = h - paddingTop - paddingBottom
        val avail = w - paddingLeft - paddingRight - gap
        val leftW = (avail * ratio).toInt().coerceAtLeast(1)
        val rightW = (avail - leftW).coerceAtLeast(1)
        panes[0].measure(
            MeasureSpec.makeMeasureSpec(leftW, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(innerH, MeasureSpec.EXACTLY)
        )
        panes[1].measure(
            MeasureSpec.makeMeasureSpec(rightW, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(innerH, MeasureSpec.EXACTLY)
        )
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val top = paddingTop
        val bottom = b - t - paddingBottom
        val leftW = panes[0].measuredWidth
        panes[0].layout(paddingLeft, top, paddingLeft + leftW, bottom)
        val secondLeft = paddingLeft + leftW + gap
        panes[1].layout(secondLeft, top, secondLeft + panes[1].measuredWidth, bottom)
        dividerX = paddingLeft + leftW + gap / 2f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val paint = if (dragging) activePaint else linePaint
        val halfW = if (dragging) 2.dp(context) / 2f else 1.dp(context) / 2f
        canvas.drawRoundRect(
            dividerX - halfW, paddingTop + 14.dp(context).toFloat(),
            dividerX + halfW, height - paddingBottom - 14.dp(context).toFloat(),
            2f, 2f, paint
        )
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            gestureDetector.onTouchEvent(ev)
            dragging = abs(ev.x - dividerX) <= hotZone
            if (dragging) {
                isPressed = true
                invalidate()
            }
            return dragging
        }
        return dragging
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        gestureDetector.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = abs(ev.x - dividerX) <= hotZone
                if (dragging) invalidate()
                return dragging
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                updateRatio(ev.x)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                invalidate()
                return true
            }
        }
        return dragging
    }

    private fun updateRatio(x: Float) {
        val avail = (width - paddingLeft - paddingRight - gap).toFloat()
        if (avail <= 0f) return
        val r = ((x - paddingLeft - gap / 2f) / avail).coerceIn(0.15f, 0.85f)
        if (r != ratio) {
            ratio = r
            requestLayout()
            invalidate()
        }
    }
}
