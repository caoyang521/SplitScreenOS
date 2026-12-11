package com.splitscreen.os

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.splitscreen.os.util.C_ACCENT
import com.splitscreen.os.util.dp

/**
 * 分屏容器：支持 2 窗口 / 3 窗口多种布局，拖拽分隔条调整窗口比例。
 */
class SplitLayout(context: Context) : ViewGroup(context) {

    enum class Mode(val paneCount: Int, val label: String) {
        LEFT3(3, "左主"),
        RIGHT3(3, "右主"),
        THREECOL(3, "三列"),
        THREEROW(3, "三行"),
        H2(2, "左右"),
        V2(2, "上下")
    }

    private data class DivHit(
        val rect: Rect,
        val vertical: Boolean,   // true: 竖分隔条，沿 X 拖动
        val ratioIdx: Int
    )

    var mode: Mode = Mode.LEFT3
        private set

    private var ratios: FloatArray = floatArrayOf(0.5f, 0.5f)

    val panes = ArrayList<PaneView>()
    private val paneRects = ArrayList<Rect>()
    private val divHits = ArrayList<DivHit>()

    private val dividerW = 6.dp(context)
    private val touchSlop = 12.dp(context)
    private var activeDiv = -1

    private val dividerPaint = Paint().apply { color = 0x24FFFFFF; isAntiAlias = true }
    private val dividerActivePaint = Paint().apply { color = C_ACCENT; isAntiAlias = true }

    private val loc = IntArray(2)
    private val hitRect = Rect()

    var onRequestPicker: ((Int) -> Unit)? = null
    var onPaneFocused: ((Int) -> Unit)? = null

    init {
        setWillNotDraw(false)
        applyMode(Mode.LEFT3, null)
    }

    fun paneCount(): Int = mode.paneCount

    fun setMode(newMode: Mode) {
        val oldApps = panes.map { it.contentSpec }
        applyMode(newMode, oldApps)
    }

    private fun applyMode(newMode: Mode, oldApps: List<String?>?) {
        mode = newMode
        val target = newMode.paneCount
        while (panes.size < target) {
            val index = panes.size
            val pane = PaneView(context).apply {
                paneIndex = index
                onSwap = { onRequestPicker?.invoke(this.paneIndex) }
                onClose = {
                    setPaneContent(this.paneIndex, null)
                    onPaneFocused?.invoke(this.paneIndex)
                }
                setOnClickListener { onPaneFocused?.invoke(this.paneIndex) }
            }
            panes.add(pane)
        }
        removeAllViews()
        for (i in 0 until target) {
            val pane = panes[i]
            pane.paneIndex = i
            val app = oldApps?.getOrNull(i)
            pane.setContent(app)
            addView(pane)
        }
        ratios = defaultRatios(newMode)
        requestLayout()
        invalidate()
    }

    private fun defaultRatios(m: Mode): FloatArray = when (m) {
        Mode.H2, Mode.V2 -> floatArrayOf(0.5f)
        Mode.LEFT3, Mode.RIGHT3 -> floatArrayOf(0.5f, 0.5f)
        Mode.THREECOL, Mode.THREEROW -> floatArrayOf(0.333f, 0.667f)
    }

    fun equalize() {
        ratios = defaultRatios(mode)
        requestLayout(); invalidate()
    }

    fun setPaneContent(index: Int, spec: String?) {
        panes.getOrNull(index)?.setContent(spec)
    }

    fun getPaneContent(index: Int): String? = panes.getOrNull(index)?.contentSpec

    /** 屏幕坐标命中的窗口 */
    fun paneAt(screenX: Float, screenY: Float): PaneView? {
        getLocationOnScreen(loc)
        val lx = screenX - loc[0]
        val ly = screenY - loc[1]
        for (i in paneRects.indices) {
            if (paneRects[i].contains(lx.toInt(), ly.toInt())) return panes.getOrNull(i)
        }
        return null
    }

    /* ---------------- 测量 / 布局 ---------------- */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        computeRects(w, h)
        for (i in panes.indices) {
            val r = paneRects[i]
            panes[i].measure(
                MeasureSpec.makeMeasureSpec((r.width()).coerceAtLeast(0), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((r.height()).coerceAtLeast(0), MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        computeRects(r - l, b - t)
        for (i in panes.indices) {
            val rect = paneRects[i]
            panes[i].layout(rect.left, rect.top, rect.right, rect.bottom)
        }
    }

    private fun computeRects(w: Int, h: Int) {
        paneRects.clear(); divHits.clear()
        if (w <= 0 || h <= 0) return
        val half = dividerW / 2
        val ox = paddingLeft; val oy = paddingTop
        val iw = (w - paddingLeft - paddingRight).coerceAtLeast(1)
        val ih = (h - paddingTop - paddingBottom).coerceAtLeast(1)

        fun rect(l: Int, t: Int, rr: Int, b: Int) {
            paneRects.add(Rect(ox + l, oy + t, ox + rr, oy + b))
        }
        fun div(l: Int, t: Int, rr: Int, b: Int, vertical: Boolean, idx: Int) {
            divHits.add(DivHit(Rect(ox + l, oy + t, ox + rr, oy + b), vertical, idx))
        }

        when (mode) {
            Mode.H2 -> {
                val x = (ratios[0] * iw).toInt()
                rect(0, 0, x - half, ih)
                rect(x + half, 0, iw, ih)
                div(x - half, 0, x + half, ih, true, 0)
            }
            Mode.V2 -> {
                val y = (ratios[0] * ih).toInt()
                rect(0, 0, iw, y - half)
                rect(0, y + half, iw, ih)
                div(0, y - half, iw, y + half, false, 0)
            }
            Mode.THREECOL -> {
                val x0 = (ratios[0] * iw).toInt()
                val x1 = (ratios[1] * iw).toInt()
                rect(0, 0, x0 - half, ih)
                rect(x0 + half, 0, x1 - half, ih)
                rect(x1 + half, 0, iw, ih)
                div(x0 - half, 0, x0 + half, ih, true, 0)
                div(x1 - half, 0, x1 + half, ih, true, 1)
            }
            Mode.THREEROW -> {
                val y0 = (ratios[0] * ih).toInt()
                val y1 = (ratios[1] * ih).toInt()
                rect(0, 0, iw, y0 - half)
                rect(0, y0 + half, iw, y1 - half)
                rect(0, y1 + half, iw, ih)
                div(0, y0 - half, iw, y0 + half, false, 0)
                div(0, y1 - half, iw, y1 + half, false, 1)
            }
            Mode.LEFT3 -> {
                val x = (ratios[0] * iw).toInt()
                val y = (ratios[1] * ih).toInt()
                rect(0, 0, x - half, ih)
                rect(x + half, 0, iw, y - half)
                rect(x + half, y + half, iw, ih)
                div(x - half, 0, x + half, ih, true, 0)
                div(x + half, y - half, iw, y + half, false, 1)
            }
            Mode.RIGHT3 -> {
                val x = (ratios[0] * iw).toInt()
                val y = (ratios[1] * ih).toInt()
                rect(0, 0, x - half, y - half)
                rect(0, y + half, x - half, ih)
                rect(x + half, 0, iw, ih)
                div(x - half, 0, x + half, ih, true, 0)
                div(0, y - half, x - half, y + half, false, 1)
            }
        }
    }

    /* ---------------- 分隔条绘制 ---------------- */
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (i in divHits.indices) {
            val d = divHits[i]
            val paint = if (i == activeDiv) dividerActivePaint else dividerPaint
            val cx = (d.rect.left + d.rect.right) / 2f
            val cy = (d.rect.top + d.rect.bottom) / 2f
            if (d.vertical) {
                canvas.drawRoundRect(cx - 1.5f, cy - 18.dp(context),
                    cx + 1.5f, cy + 18.dp(context), 2f, 2f, paint)
            } else {
                canvas.drawRoundRect(cx - 18.dp(context), cy - 1.5f,
                    cx + 18.dp(context), cy + 1.5f, 2f, 2f, paint)
            }
            // 整条浅色分隔线
            if (d.vertical) {
                canvas.drawRect(cx - 0.5f, d.rect.top.toFloat(), cx + 0.5f, d.rect.bottom.toFloat(), paint)
            } else {
                canvas.drawRect(d.rect.left.toFloat(), cy - 0.5f, d.rect.right.toFloat(), cy + 0.5f, paint)
            }
        }
    }

    /* ---------------- 分隔条拖拽 ---------------- */
    private fun findDivider(x: Float, y: Float): Int {
        for (i in divHits.indices) {
            hitRect.set(divHits[i].rect)
            hitRect.inset(-touchSlop, -touchSlop)
            if (hitRect.contains(x.toInt(), y.toInt())) return i
        }
        return -1
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            val i = findDivider(ev.x, ev.y)
            if (i >= 0) {
                activeDiv = i
                invalidate()
                return true
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (activeDiv < 0) return false
        val hit = divHits.getOrNull(activeDiv) ?: return false
        val ox = paddingLeft.toFloat(); val oy = paddingTop.toFloat()
        val iw = (width - paddingLeft - paddingRight).toFloat().coerceAtLeast(1f)
        val ih = (height - paddingTop - paddingBottom).toFloat().coerceAtLeast(1f)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val raw = if (hit.vertical) ev.x - ox else ev.y - oy
                val span = if (hit.vertical) iw else ih
                var nr = (raw / span).coerceIn(0.10f, 0.90f)
                if (mode == Mode.THREECOL || mode == Mode.THREEROW) {
                    if (hit.ratioIdx == 0) nr = nr.coerceAtMost(ratios[1] - 0.10f)
                    else nr = nr.coerceAtLeast(ratios[0] + 0.10f)
                }
                ratios[hit.ratioIdx] = nr
                requestLayout(); invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activeDiv = -1
                invalidate()
            }
        }
        return true
    }
}
