package com.splitscreen.os

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.splitscreen.os.apps.AppLauncher
import com.splitscreen.os.apps.InstalledApp
import com.splitscreen.os.apps.InstalledApps
import com.splitscreen.os.util.*

/**
 * 极简车机分屏：左右两个窗口铺满全屏。
 * 每个窗口可选择一个已安装应用，点 ▶ 打开；中间分隔条可拖动，双击恢复 50/50。
 */
class MainActivity : Activity() {

    private lateinit var split: SplitLayout

    private var apps: List<InstalledApp> = emptyList()
    private var loading = false
    private var onLoaded: ((List<InstalledApp>) -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        immersive()

        split = SplitLayout(this).apply {
            panes.forEachIndexed { i, pane ->
                pane.onPickApp = { pick(i) }
                pane.onOpenApp = { openApp(i) }
            }
        }
        setContentView(split)

        loadApps { }
    }

    /* ---------------- 应用列表 ---------------- */
    private fun loadApps(after: (List<InstalledApp>) -> Unit) {
        if (apps.isNotEmpty()) {
            after(apps)
            return
        }
        if (loading) {
            onLoaded = after
            return
        }
        loading = true
        Thread {
            val list = InstalledApps.load(this)
            handler.post {
                loading = false
                apps = list
                after(list)
                onLoaded?.invoke(list)
                onLoaded = null
            }
        }.start()
    }

    /* ---------------- 选择应用 ---------------- */
    private fun pick(index: Int) {
        loadApps { list -> showPicker(index, list) }
    }

    private fun showPicker(index: Int, list: List<InstalledApp>) {
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(MP, (resources.displayMetrics.heightPixels * 0.55).toInt())
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            pad(this@MainActivity, 6, 6, 6, 6)
        }
        scroll.addView(column)

        var dialogRef: AlertDialog? = null
        fun close() = dialogRef?.dismiss()

        if (split.getApp(index) != null) {
            column.addView(row(null, "清空这个窗口", null, isDanger = true) {
                split.setApp(index, null)
                close()
            })
        }

        if (list.isEmpty()) {
            column.addView(TextView(this).apply {
                text = "没有读取到已安装应用，请点右上角刷新后重试"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(C_TEXT_FAINT)
                pad(this@MainActivity, 10, 14, 10, 14)
            })
        }

        for (app in list) {
            column.addView(row(app.icon, app.label, app.packageName) {
                split.setApp(index, app.packageName)
                close()
                handler.postDelayed({ openApp(index) }, 150)
            })
        }

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("选择应用 · 窗口 ${index + 1}")
            .setView(scroll)
            .setNegativeButton("取消", null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.46).toInt(),
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        dialogRef = dialog
        dialog.show()
    }

    private fun row(
        icon: Drawable?,
        title: String,
        subtitle: String?,
        isDanger: Boolean = false,
        onClick: () -> Unit
    ): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        pad(this@MainActivity, 8, 9, 8, 9)
        background = roundedBg(0x00000000, 10)
        setOnClickListener {
            background = roundedBg(0x14FFFFFF, 10)
            onClick()
        }

        if (icon != null) {
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(34.dp(this@MainActivity), 34.dp(this@MainActivity)).apply {
                    rightMargin = 12.dp(this@MainActivity)
                }
            })
        } else {
            addView(TextView(this@MainActivity).apply {
                text = "✕"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(if (isDanger) C_DANGER else C_TEXT_DIM)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(34.dp(this@MainActivity), 34.dp(this@MainActivity)).apply {
                    rightMargin = 12.dp(this@MainActivity)
                }
            })
        }

        val texts = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, WC, 1f)
        }
        texts.addView(TextView(this@MainActivity).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(if (isDanger) C_DANGER else C_TEXT)
            setSingleLine()
        })
        if (subtitle != null) {
            texts.addView(TextView(this@MainActivity).apply {
                text = subtitle
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setTextColor(C_TEXT_FAINT)
                setSingleLine()
            })
        }
        addView(texts)
    }

    /* ---------------- 打开应用 ---------------- */
    private fun openApp(index: Int) {
        val pkg = split.getApp(index) ?: return
        val pane = split.panes[index]
        val loc = IntArray(2)
        pane.getLocationOnScreen(loc)
        val bounds = Rect(loc[0], loc[1], loc[0] + pane.width, loc[1] + pane.height)
        val result = AppLauncher.launch(this, pkg, bounds)
        pane.reportLaunch(result)
    }

    /* ---------------- 全屏沉浸 ---------------- */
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
