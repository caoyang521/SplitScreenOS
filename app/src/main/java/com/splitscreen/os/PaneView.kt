package com.splitscreen.os

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.splitscreen.os.apps.Apps
import com.splitscreen.os.util.*

/**
 * 单个分屏窗口：标题栏（应用图标/名称/切换/关闭） + 内容区。
 * 长按标题栏应用图标可拖拽，把应用移动到其他窗口。
 */
class PaneView(context: Context) : LinearLayout(context) {

    private val iconView: TextView
    private val nameView: TextView
    private val content: FrameLayout
    private val bgDrawable: GradientDrawable

    var appId: String? = null
        private set
    var paneIndex: Int = 0

    var onSwap: (() -> Unit)? = null
    var onClose: (() -> Unit)? = null
    var onIconDragStart: ((Int, Float, Float) -> Unit)? = null
    var onIconDragMove: ((Float, Float) -> Unit)? = null
    var onIconDragEnd: ((Float, Float, Boolean) -> Unit)? = null

    private val handler = Handler(Looper.getMainLooper())
    private var dragging = false
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var downRawX = 0f
    private var downRawY = 0f

    init {
        orientation = VERTICAL
        bgDrawable = roundedBg(C_PANEL, 18, 1, C_STROKE)
        background = bgDrawable

        iconView = TextView(context).apply {
            textSize = 15f
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(26.dp(context), 26.dp(context)).apply {
                rightMargin = 9.dp(context)
            }
        }
        nameView = TextView(context).apply {
            textSize = 13f
            setTextColor(C_TEXT)
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
        }

        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            pad(context, 10, 8, 10, 8)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        bar.addView(iconView)
        bar.addView(nameView)
        bar.addView(barBtn("▦") { onSwap?.invoke() })
        bar.addView(barBtn("✕") { onClose?.invoke() })
        addView(bar)
        addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1.dp(context))
            setBackgroundColor(C_STROKE)
        })

        content = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        addView(content)

        installIconDrag()
        setApp(null)
    }

    private fun barBtn(sym: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = sym
        textSize = 14f
        gravity = Gravity.CENTER
        setTextColor(C_TEXT_DIM)
        layoutParams = LayoutParams(30.dp(context), 30.dp(context)).apply {
            leftMargin = 4.dp(context)
        }
        background = roundedBg(0x00000000, 8)
        setOnClickListener {
            background = roundedBg(0x14FFFFFF, 8)
            postDelayed({ background = roundedBg(0x00000000, 8) }, 120)
            onClick()
        }
    }

    private fun installIconDrag() {
        iconView.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastRawX = ev.rawX; lastRawY = ev.rawY
                    downRawX = ev.rawX; downRawY = ev.rawY
                    dragging = false
                    if (appId != null) {
                        handler.postDelayed(dragStarter, 350)
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    lastRawX = ev.rawX; lastRawY = ev.rawY
                    if (!dragging) {
                        val dx = ev.rawX - downRawX
                        val dy = ev.rawY - downRawY
                        if (dx * dx + dy * dy > (24.dp(context) * 24.dp(context))) {
                            handler.removeCallbacks(dragStarter)
                        }
                    } else {
                        onIconDragMove?.invoke(ev.rawX, ev.rawY)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(dragStarter)
                    if (dragging) onIconDragEnd?.invoke(ev.rawX, ev.rawY, false)
                    dragging = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(dragStarter)
                    if (dragging) onIconDragEnd?.invoke(ev.rawX, ev.rawY, true)
                    dragging = false
                }
            }
            true
        }
    }

    private val dragStarter = Runnable {
        if (appId != null) {
            dragging = true
            onIconDragStart?.invoke(paneIndex, lastRawX, lastRawY)
        }
    }

    fun setApp(id: String?) {
        appId = id
        content.removeAllViews()
        if (id == null) {
            nameView.text = "空窗口"
            iconView.text = "＋"
            iconView.setTextColor(C_TEXT_DIM)
            iconView.background = roundedBg(0x10FFFFFF, 7, 1, 0x30FFFFFF)
            content.addView(emptyView())
        } else {
            val app = Apps.get(id)
            nameView.text = app?.name ?: id
            iconView.text = app?.emoji ?: "?"
            iconView.setTextColor(C_TEXT)
            iconView.background = app?.let { gradientBg(it.colors, 7) } ?: roundedBg(0x20FFFFFF, 7)
            app?.let { def ->
                val v = def.create(context)
                v.layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                content.addView(v)
            }
        }
        iconView.setOnClickListener {
            // 空窗口时点击图标选应用
            if (appId == null) onSwap?.invoke()
        }
    }

    private fun emptyView(): View {
        val wrap = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            pad(context, 20, 20, 20, 20)
            setOnClickListener { onSwap?.invoke() }
        }
        wrap.addView(TextView(context).apply {
            text = "＋"
            textSize = 30f
            gravity = Gravity.CENTER
            setTextColor(C_TEXT_DIM)
            background = roundedBg(0x00000000, 28, 2, 0x30FFFFFF)
            layoutParams = LayoutParams(56.dp(context), 56.dp(context))
        })
        wrap.addView(TextView(context).apply {
            text = "点击此处或 ▦ 选择应用"
            textSize = 12f
            setTextColor(C_TEXT_FAINT)
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = 12.dp(context)
            }
        })
        return wrap
    }

    fun setFocused(focused: Boolean) {
        bgDrawable.setStroke(1.dp(context), if (focused) C_STROKE_STRONG else C_STROKE)
        invalidate()
    }

    fun setDragOver(over: Boolean) {
        bgDrawable.setStroke(if (over) 2.dp(context) else 1.dp(context), if (over) C_ACCENT else C_STROKE)
        invalidate()
    }
}
