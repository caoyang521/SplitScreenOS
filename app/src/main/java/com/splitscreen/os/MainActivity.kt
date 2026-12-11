package com.splitscreen.os

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.splitscreen.os.apps.Apps
import com.splitscreen.os.util.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var split: SplitLayout
    private lateinit var ghost: LinearLayout
    private lateinit var clockTv: TextView
    private lateinit var dateTv: TextView
    private var pickerOverlay: View? = null

    private val handler = Handler(Looper.getMainLooper())
    private var focusedPane = 0

    private val dockItems = ArrayList<Pair<View, String>>()
    private val presetButtons = ArrayList<TextView>()

    // 拖拽状态
    private var dragAppId: String? = null
    private var dragSourcePane: Int? = null
    private var dragTargetPane: Int? = null
    private var dragActive = false
    private var dockCandidate: String? = null
    private var downX = 0f
    private var downY = 0f
    private val tmpLoc = IntArray(2)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        immersive()

        root = FrameLayout(this).apply { setBackgroundColor(C_BG0) }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(MP, MP)
        }
        column.addView(buildStatusBar())

        split = SplitLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(MP, 0, 1f)
            pad(this@MainActivity, 10, 8, 10, 8)
        }
        split.onRequestPicker = { idx -> showPicker(idx) }
        split.onPaneFocused = { idx -> focusPane(idx) }
        installPaneDrag()
        column.addView(split)

        column.addView(buildDock())

        root.addView(column)

        ghost = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            pad(this@MainActivity, 8, 6, 12, 6)
            background = roundedBg(0xF0141A24.toInt(), 12, 1, C_ACCENT)
            elevation = 20f
            layoutParams = FrameLayout.LayoutParams(WC, WC)
            visibility = View.GONE
        }
        root.addView(ghost)

        setContentView(root)

        root.setOnApplyWindowInsetsListener { v, insets ->
            v.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }

        // 默认 3 窗口布局与应用
        split.setPaneApp(0, "nav")
        split.setPaneApp(1, "music")
        split.setPaneApp(2, "climate")
        focusPane(0)

        startClock()
    }

    /* ================= 顶部状态栏 ================= */
    private fun buildStatusBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(18.dp(this@MainActivity), 0, 18.dp(this@MainActivity), 0)
            layoutParams = LinearLayout.LayoutParams(MP, 52.dp(this@MainActivity))
            background = roundedBg(0xF20A0D12.toInt(), 0)
        }

        // 左：品牌 + 布局预设
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, MP, 1f)
        }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        brand.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(10.dp(this@MainActivity), 10.dp(this@MainActivity)).apply {
                rightMargin = 9.dp(this@MainActivity)
            }
            background = roundedBg(C_ACCENT, 5)
        })
        brand.addView(TextView(this).apply {
            text = "分屏系统"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(C_TEXT)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        left.addView(brand)

        val presetGroup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(6.dp(this@MainActivity), 4.dp(this@MainActivity), 6.dp(this@MainActivity), 4.dp(this@MainActivity))
            background = roundedBg(0x08FFFFFF, 12, 1, C_STROKE)
            layoutParams = LinearLayout.LayoutParams(WC, WC).apply {
                leftMargin = 18.dp(this@MainActivity)
            }
        }
        for (m in SplitLayout.Mode.values()) {
            val b = chip(m.label)
            b.setOnClickListener {
                split.setMode(m)
                presetButtons.forEach { it.isSelected = false }
                b.isSelected = true
                updatePresetStyle()
            }
            b.isSelected = (m == SplitLayout.Mode.LEFT3)
            presetGroup.addView(b)
            presetButtons.add(b)
        }
        presetGroup.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(1.dp(this@MainActivity), 20.dp(this@MainActivity)).apply {
                leftMargin = 4.dp(this@MainActivity); rightMargin = 4.dp(this@MainActivity)
            }
            setBackgroundColor(C_STROKE)
        })
        presetGroup.addView(chip("均分").apply {
            setOnClickListener { split.equalize() }
        })
        left.addView(presetGroup)
        bar.addView(left)

        // 中：时钟
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(WC, WC)
        }
        clockTv = TextView(this).apply {
            text = "00:00"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            setTextColor(C_TEXT)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        dateTv = TextView(this).apply {
            text = "——"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(C_TEXT_DIM)
            gravity = Gravity.CENTER
        }
        center.addView(clockTv)
        center.addView(dateTv)
        bar.addView(center)

        // 右：状态图标
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, MP, 1f)
        }
        for (s in listOf("📶 5G", "📡", "🔵", "🔋 82%")) {
            right.addView(TextView(this).apply {
                text = s
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(C_TEXT_DIM)
                setPadding(7.dp(this@MainActivity), 0, 7.dp(this@MainActivity), 0)
            })
        }
        bar.addView(right)
        return bar
    }

    private fun chip(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        gravity = Gravity.CENTER
        setTextColor(C_TEXT_DIM)
        setPadding(9.dp(this@MainActivity), 6.dp(this@MainActivity), 9.dp(this@MainActivity), 6.dp(this@MainActivity))
        layoutParams = LinearLayout.LayoutParams(WC, WC).apply {
            leftMargin = 2.dp(this@MainActivity); rightMargin = 2.dp(this@MainActivity)
        }
        background = roundedBg(0x00000000, 8)
        isSelected = false
    }

    private fun updatePresetStyle() {
        presetButtons.forEach { b ->
            b.setTextColor(if (b.isSelected) C_ACCENT else C_TEXT_DIM)
            (b.background as? android.graphics.drawable.GradientDrawable)
                ?.setColor(if (b.isSelected) 0x2939D0FF else 0x00000000)
        }
    }

    /* ================= 底部应用坞 ================= */
    private fun buildDock(): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14.dp(this@MainActivity), 2.dp(this@MainActivity), 14.dp(this@MainActivity), 6.dp(this@MainActivity))
            layoutParams = LinearLayout.LayoutParams(MP, 92.dp(this@MainActivity))
            background = roundedBg(0xF2080A0E.toInt(), 0)
        }
        val sv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(MP, 0, 1f)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for (app in Apps.all) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(10.dp(this@MainActivity), 4.dp(this@MainActivity), 10.dp(this@MainActivity), 4.dp(this@MainActivity))
            }
            val icon = TextView(this).apply {
                text = app.emoji
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                gravity = Gravity.CENTER
                background = gradientBg(app.colors, 12)
                layoutParams = LinearLayout.LayoutParams(44.dp(this@MainActivity), 44.dp(this@MainActivity))
            }
            val label = TextView(this).apply {
                text = app.name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(C_TEXT_DIM)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(WC, WC).apply {
                    topMargin = 4.dp(this@MainActivity)
                }
            }
            item.addView(icon)
            item.addView(label)
            // 点击：分配到当前焦点窗口（若已占用则优先找空窗口）
            item.setOnClickListener { assignToFocused(app.id) }
            dockItems.add(item to app.id)
            row.addView(item)
        }
        sv.addView(row)
        wrap.addView(sv)
        wrap.addView(TextView(this).apply {
            text = "点击应用填入焦点窗口 · 拖动应用可拖到指定窗口 · 拖分隔条调整大小"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(C_TEXT_FAINT)
            gravity = Gravity.CENTER
        })
        return wrap
    }

    /* ================= 应用切换浮层 ================= */
    private fun showPicker(paneIndex: Int) {
        dismissPicker()
        val overlay = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(MP, MP)
            setBackgroundColor(Color.argb(140, 0, 0, 0))
            setOnClickListener { dismissPicker() }
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14.dp(this@MainActivity), 14.dp(this@MainActivity), 14.dp(this@MainActivity), 14.dp(this@MainActivity))
            background = roundedBg(0xF50F131A.toInt(), 18, 1, C_STROKE_STRONG)
            layoutParams = FrameLayout.LayoutParams(WC, WC, Gravity.CENTER)
            setOnClickListener { }
        }
        card.addView(TextView(this).apply {
            text = "选择应用"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(C_TEXT_DIM)
            setPadding(4.dp(this@MainActivity), 0, 0, 10.dp(this@MainActivity))
        })
        for (chunk in Apps.all.chunked(4)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (app in chunk) {
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(8.dp(this@MainActivity), 8.dp(this@MainActivity), 8.dp(this@MainActivity), 8.dp(this@MainActivity))
                    setOnClickListener {
                        split.setPaneApp(paneIndex, app.id)
                        focusPane(paneIndex)
                        dismissPicker()
                    }
                }
                cell.addView(TextView(this).apply {
                    text = app.emoji
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
                    gravity = Gravity.CENTER
                    background = gradientBg(app.colors, 11)
                    layoutParams = LinearLayout.LayoutParams(44.dp(this@MainActivity), 44.dp(this@MainActivity))
                })
                cell.addView(TextView(this).apply {
                    text = app.name
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setTextColor(C_TEXT_DIM)
                    gravity = Gravity.CENTER
                    setPadding(0, 5.dp(this@MainActivity), 0, 0)
                })
                row.addView(cell)
            }
            card.addView(row)
        }
        overlay.addView(card)
        root.addView(overlay)
        pickerOverlay = overlay
    }

    private fun dismissPicker() {
        pickerOverlay?.let { root.removeView(it) }
        pickerOverlay = null
    }

    /* ================= 窗口间拖拽（长按标题图标） ================= */
    private fun installPaneDrag() {
        // panes 会在 setMode 时重建，所以每次布局后重新绑定
        split.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> bindPaneDrag() }
        bindPaneDrag()
    }

    private fun bindPaneDrag() {
        for (pane in split.panes) {
            pane.onIconDragStart = { idx, rawX, rawY ->
                beginDrag(split.getPaneApp(idx), idx, rawX, rawY)
            }
            pane.onIconDragMove = { rawX, rawY -> updateDrag(rawX, rawY) }
            pane.onIconDragEnd = { rawX, rawY, cancelled ->
                if (!cancelled) updateDrag(rawX, rawY)
                endDrag()
            }
        }
    }

    private fun beginDrag(appId: String?, sourcePane: Int, rawX: Float, rawY: Float) {
        if (appId == null) return
        dragAppId = appId
        dragSourcePane = sourcePane
        dragActive = true
        showGhost(appId)
        updateDrag(rawX, rawY)
    }

    private fun showGhost(appId: String) {
        val app = Apps.get(appId) ?: return
        ghost.removeAllViews()
        ghost.addView(TextView(this).apply {
            text = app.emoji
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            background = gradientBg(app.colors, 8)
            layoutParams = LinearLayout.LayoutParams(30.dp(this@MainActivity), 30.dp(this@MainActivity)).apply {
                rightMargin = 8.dp(this@MainActivity)
            }
        })
        ghost.addView(TextView(this).apply {
            text = app.name
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(C_TEXT)
        })
        ghost.visibility = View.VISIBLE
        ghost.bringToFront()
    }

    private fun updateDrag(rawX: Float, rawY: Float) {
        if (!dragActive) return
        root.getLocationOnScreen(tmpLoc)
        ghost.translationX = rawX - tmpLoc[0] - ghost.width / 2f
        ghost.translationY = rawY - tmpLoc[1] - ghost.height / 2f
        // 支持拖到应用坞 = 取消
        val target = split.paneAt(rawX, rawY)
        val newIdx = target?.paneIndex
        if (newIdx != dragTargetPane) {
            split.panes.getOrNull(dragTargetPane ?: -1)?.setDragOver(false)
            dragTargetPane = newIdx
            target?.setDragOver(true)
        }
    }

    private fun endDrag() {
        split.panes.getOrNull(dragTargetPane ?: -1)?.setDragOver(false)
        val target = dragTargetPane
        val source = dragSourcePane
        if (target != null && source != null && target != source) {
            val a = split.getPaneApp(source)
            val b = split.getPaneApp(target)
            split.setPaneApp(source, b)
            split.setPaneApp(target, a)
            focusPane(target)
        }
        dragAppId = null; dragSourcePane = null; dragTargetPane = null
        dragActive = false
        ghost.visibility = View.GONE
    }

    /* ================= 应用坞拖拽（不阻断横向滚动） ================= */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dockCandidate = findDockApp(ev.rawX, ev.rawY)
                downX = ev.rawX; downY = ev.rawY
                dragActive = false
                dragSourcePane = null
            }
            MotionEvent.ACTION_MOVE -> {
                if (dockCandidate != null && !dragActive) {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (dx * dx + dy * dy > (28.dp(this) * 28.dp(this))) {
                        dragActive = true
                        dragAppId = dockCandidate
                        showGhost(dockCandidate!!)
                    }
                }
                if (dragActive) {
                    updateDrag(ev.rawX, ev.rawY)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragActive) {
                    updateDrag(ev.rawX, ev.rawY)
                    endDrag()
                    dockCandidate = null
                    return true
                }
                dockCandidate = null
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun findDockApp(rawX: Float, rawY: Float): String? {
        for ((view, appId) in dockItems) {
            view.getLocationOnScreen(tmpLoc)
            if (rawX >= tmpLoc[0] && rawX <= tmpLoc[0] + view.width &&
                rawY >= tmpLoc[1] && rawY <= tmpLoc[1] + view.height) {
                return appId
            }
        }
        return null
    }

    private fun assignToFocused(appId: String) {
        var target = focusedPane
        if (split.getPaneApp(target) != null) {
            val empty = (0 until split.paneCount()).firstOrNull { split.getPaneApp(it) == null }
            if (empty != null) target = empty
        }
        split.setPaneApp(target, appId)
        focusPane(target)
    }

    private fun focusPane(index: Int) {
        focusedPane = index
        split.panes.forEachIndexed { i, pane -> pane.setFocused(i == index) }
    }

    /* ================= 时钟 ================= */
    private fun startClock() {
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val dateFmt = SimpleDateFormat("M月d日 EEE", Locale.getDefault())
        val tick = object : Runnable {
            override fun run() {
                val now = Date()
                clockTv.text = timeFmt.format(now)
                dateTv.text = dateFmt.format(now)
                handler.postDelayed(this, 1000)
            }
        }
        tick.run()
    }

    /* ================= 沉浸式 ================= */
    private fun immersive() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }
}
