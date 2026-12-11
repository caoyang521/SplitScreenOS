package com.splitscreen.os

import android.app.Activity
import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.splitscreen.os.apps.AppLauncher
import com.splitscreen.os.apps.InstalledApps
import com.splitscreen.os.apps.Widgets
import com.splitscreen.os.util.*

/**
 * 单个分屏窗口。
 * 内容用 spec 描述：
 *   null          -> 空窗口
 *   widget:music  -> 内置车机小组件
 *   app:包名       -> 设备上真实安装的应用（窗口内启动卡片）
 */
class PaneView(context: Context) : LinearLayout(context) {

    private val iconView: TextView
    private val nameView: TextView
    private val content: FrameLayout
    private val bgDrawable: GradientDrawable

    var contentSpec: String? = null
        private set
    var paneIndex: Int = 0

    var onSwap: (() -> Unit)? = null
    var onClose: (() -> Unit)? = null
    var onIconDragStart: ((Int, Float, Float) -> Unit)? = null
    var onIconDragMove: ((Float, Float) -> Unit)? = null
    var onIconDragEnd: ((Float, Float, Boolean) -> Unit)? = null
    /** 长按标题图标拖拽，或拖到其他窗口换内容 */
    var onSpecChanged: (() -> Unit)? = null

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
        setContent(null)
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

    /* ---------------- 长按标题图标拖拽 ---------------- */
    private fun installIconDrag() {
        iconView.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastRawX = ev.rawX; lastRawY = ev.rawY
                    downRawX = ev.rawX; downRawY = ev.rawY
                    dragging = false
                    if (contentSpec != null) handler.postDelayed(dragStarter, 350)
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
        if (contentSpec != null) {
            dragging = true
            onIconDragStart?.invoke(paneIndex, lastRawX, lastRawY)
        }
    }

    /* ---------------- 设置窗口内容 ---------------- */
    fun setContent(spec: String?) {
        contentSpec = spec
        content.removeAllViews()
        when {
            spec == null -> showEmpty()
            spec.startsWith("app:") -> showApp(spec.removePrefix("app:"))
            spec.startsWith("widget:") -> showWidget(spec.removePrefix("widget:"))
            else -> showWidget(spec) // 兼容旧的无前缀写法
        }
    }

    private fun showEmpty() {
        nameView.text = "空窗口"
        iconView.text = "＋"
        iconView.setTextColor(C_TEXT_DIM)
        iconView.background = roundedBg(0x10FFFFFF, 7, 1, 0x30FFFFFF)
        content.addView(emptyView())
    }

    private fun showWidget(id: String) {
        val widget = Widgets.get(id)
        nameView.text = widget?.name ?: id
        iconView.text = widget?.emoji ?: "?"
        iconView.setTextColor(C_TEXT)
        iconView.background = widget?.let { gradientBg(it.colors, 7) } ?: roundedBg(0x20FFFFFF, 7)
        widget?.let { def ->
            val v = def.create(context)
            content.addView(v, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
    }

    private fun showApp(packageName: String) {
        val app = InstalledApps.resolve(context, packageName)
        nameView.text = app?.label ?: packageName
        iconView.text = ""
        iconView.background = app?.icon ?: gradientBg(intArrayOf(C_ACCENT2, C_ACCENT), 7)
        content.addView(appCard(packageName, app?.label ?: packageName, app?.icon))
    }

    /* ---------------- 真实应用卡片 ---------------- */
    private fun appCard(packageName: String, label: String, icon: android.graphics.drawable.Drawable?): View {
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        val wrap = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            pad(context, 16, 18, 16, 18)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        }

        val bigIcon = ImageView(context).apply {
            setImageDrawable(icon)
            layoutParams = LinearLayout.LayoutParams(64.dp(context), 64.dp(context))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        wrap.addView(bigIcon)
        wrap.addView(TextView(context).apply {
            text = label
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(C_TEXT)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 10.dp(context)
            }
        })
        wrap.addView(TextView(context).apply {
            text = packageName
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(C_TEXT_FAINT)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 2.dp(context)
            }
        })

        val status = TextView(context).apply {
            text = "点击下方按钮加载此应用"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(C_TEXT_DIM)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 12.dp(context)
            }
        }
        wrap.addView(status)

        val btnRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 12.dp(context)
            }
        }
        fun actionBtn(text: String, primary: Boolean, action: () -> Unit) {
            btnRow.addView(TextView(context).apply {
                this.text = text
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(if (primary) 0xFF04121A.toInt() else C_TEXT)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                pad(context, 16, 9, 16, 9)
                background = if (primary) gradientBg(intArrayOf(C_ACCENT, C_ACCENT2), 10)
                else roundedBg(0x14FFFFFF, 10, 1, C_STROKE)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = 5.dp(context); rightMargin = 5.dp(context)
                }
                setOnClickListener { action() }
            })
        }
        actionBtn("在窗口中打开", true) {
            status.text = "正在启动…"
            status.setTextColor(C_ACCENT)
            launchApp(packageName, status, splitBounds = true)
        }
        actionBtn("全屏打开", false) {
            status.text = "正在全屏启动…"
            status.setTextColor(C_TEXT_DIM)
            launchApp(packageName, status, splitBounds = false)
        }
        wrap.addView(btnRow)

        wrap.addView(TextView(context).apply {
            text = "车机支持自由窗口时，应用会显示在本窗口区域；否则以全屏方式运行，返回后回到分屏视图"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10f)
            setTextColor(C_TEXT_FAINT)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 10.dp(context)
            }
        })

        scroll.addView(wrap)
        return scroll
    }

    private fun launchApp(packageName: String, status: TextView, splitBounds: Boolean) {
        val activity = context as? Activity ?: return
        var bounds: Rect? = null
        if (splitBounds && width > 0 && height > 0) {
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            bounds = Rect(loc[0], loc[1], loc[0] + width, loc[1] + height)
        }
        val result = AppLauncher.launch(activity, packageName, bounds)
        status.text = when (result) {
            AppLauncher.RESULT_FREEFORM -> "已在窗口区域启动（自由窗口）"
            AppLauncher.RESULT_FULLSCREEN -> "已全屏启动，返回后回到分屏"
            else -> "启动失败：系统限制了跨应用启动"
        }
        status.setTextColor(
            when (result) {
                AppLauncher.RESULT_FREEFORM -> C_OK
                AppLauncher.RESULT_FULLSCREEN -> C_WARN
                else -> C_DANGER
            }
        )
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
            text = "点击选择要显示的 App"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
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
        bgDrawable.setStroke(if (over) 2.dp(context) else 1.dp(context),
            if (over) C_ACCENT else C_STROKE)
        invalidate()
    }
}
