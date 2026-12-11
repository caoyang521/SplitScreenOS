package com.splitscreen.os

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.splitscreen.os.apps.InstalledApps
import com.splitscreen.os.util.*

/**
 * 极简窗口：标题栏（应用图标 + 名称 + 换应用）+ 内容区（打开应用）。
 * 内容只有两种状态：已选应用 / 未选应用。
 */
class PaneView(context: Context) : LinearLayout(context) {

    private val iconView: ImageView
    private val emptyIcon: TextView
    private val iconHolder: FrameLayout
    private val nameView: TextView
    private val body: FrameLayout
    private val statusView: TextView

    var packageName: String? = null
        private set

    var onPickApp: (() -> Unit)? = null
    var onOpenApp: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        background = roundedBg(C_PANEL, 14, 1, C_STROKE)

        iconHolder = FrameLayout(context).apply {
            layoutParams = LayoutParams(26.dp(context), 26.dp(context)).apply {
                rightMargin = 8.dp(context)
            }
        }
        iconView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(MP, MP)
        }
        emptyIcon = TextView(context).apply {
            text = "＋"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(C_TEXT_DIM)
        }
        iconHolder.addView(iconView)
        iconHolder.addView(emptyIcon)

        nameView = TextView(context).apply {
            textSize = 13f
            setTextColor(C_TEXT)
            setTypeface(typeface, Typeface.BOLD)
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LayoutParams(0, WC, 1f)
        }
        statusView = TextView(context).apply {
            textSize = 10f
            setTextColor(C_TEXT_FAINT)
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LayoutParams(WC, WC).apply { rightMargin = 8.dp(context) }
        }

        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            pad(context, 10, 6, 8, 6)
            setOnClickListener { if (packageName == null) onPickApp?.invoke() }
        }
        bar.addView(iconHolder)
        bar.addView(nameView)
        bar.addView(statusView)
        bar.addView(barButton("换") { onPickApp?.invoke() })
        bar.addView(barButton("▶") { onOpenApp?.invoke() })
        addView(bar)
        addView(View(context).apply {
            layoutParams = LayoutParams(MP, 1.dp(context))
            setBackgroundColor(C_STROKE)
        })

        body = FrameLayout(context).apply {
            layoutParams = LayoutParams(MP, 0, 1f)
        }
        addView(body)

        setApp(null)
    }

    private fun barButton(text: String, onClick: () -> Unit): TextView = TextView(context).apply {
        this.text = text
        textSize = 12f
        gravity = Gravity.CENTER
        setTextColor(C_TEXT)
        pad(context, 9, 5, 9, 5)
        background = roundedBg(0x14FFFFFF, 8)
        layoutParams = LayoutParams(WC, WC).apply { leftMargin = 5.dp(context) }
        setOnClickListener {
            performClick()
            onClick()
        }
    }

    fun setApp(pkg: String?) {
        packageName = pkg
        body.removeAllViews()
        if (pkg == null) {
            iconView.visibility = View.GONE
            emptyIcon.visibility = View.VISIBLE
            nameView.text = "未选择应用"
            statusView.text = ""
            body.addView(emptyState())
        } else {
            val app = InstalledApps.resolve(context, pkg)
            iconView.visibility = View.VISIBLE
            emptyIcon.visibility = View.GONE
            iconView.setImageDrawable(app?.icon)
            nameView.text = app?.label ?: pkg
            statusView.text = ""
            body.addView(appState(pkg, app?.label ?: pkg, app?.icon))
        }
    }

    private fun showStatus(text: String, color: Int) {
        statusView.text = text
        statusView.setTextColor(color)
    }

    private fun emptyState(): View = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        layoutParams = LayoutParams(MP, MP)
        isClickable = true
        setOnClickListener { onPickApp?.invoke() }
        addView(TextView(context).apply {
            text = "点击选择应用"
            textSize = 14f
            setTextColor(C_TEXT_DIM)
            gravity = Gravity.CENTER
        })
        addView(TextView(context).apply {
            text = "从已安装应用中选一个放进这个窗口"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(C_TEXT_FAINT)
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(WC, WC).apply { topMargin = 6.dp(context) }
        })
    }

    private fun appState(pkg: String, label: String, icon: android.graphics.drawable.Drawable?): View =
        LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(MP, MP)
            pad(context, 16, 12, 16, 12)
            addView(ImageView(context).apply {
                setImageDrawable(icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LayoutParams(56.dp(context), 56.dp(context))
            })
            addView(TextView(context).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(C_TEXT)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                layoutParams = LayoutParams(WC, WC).apply { topMargin = 8.dp(context) }
            })
            addView(TextView(context).apply {
                text = "点击右上角 ▶ 打开"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setTextColor(C_TEXT_FAINT)
                gravity = Gravity.CENTER
                layoutParams = LayoutParams(WC, WC).apply { topMargin = 4.dp(context) }
            })
            addView(TextView(context).apply {
                text = "在窗口中打开"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(0xFF04121A.toInt())
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                pad(context, 20, 9, 20, 9)
                background = gradientBg(intArrayOf(C_ACCENT, C_ACCENT2), 10)
                layoutParams = LayoutParams(WC, WC).apply { topMargin = 10.dp(context) }
                setOnClickListener { onOpenApp?.invoke() }
            })
        }

    /** 供 MainActivity 回写启动结果 */
    fun reportLaunch(result: Int) {
        when (result) {
            1 -> showStatus("已在本窗口启动", C_OK)
            2 -> showStatus("已全屏启动", C_WARN)
            else -> showStatus("启动失败", C_DANGER)
        }
    }
}
