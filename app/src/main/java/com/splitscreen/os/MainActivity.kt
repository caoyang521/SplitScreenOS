package com.splitscreen.os

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.splitscreen.os.apps.AppLauncher
import com.splitscreen.os.apps.ForceSplit
import com.splitscreen.os.apps.InstalledApp
import com.splitscreen.os.apps.InstalledApps
import com.splitscreen.os.util.*

/**
 * 选两个应用 → 一键进入系统分屏。
 * 铺满与比例调节交给系统分屏，中间分隔条可直接拖。
 */
class MainActivity : Activity() {

    private var apps: List<InstalledApp> = emptyList()
    private var loading = false
    private var onLoaded: ((List<InstalledApp>) -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())

    private var leftPkg: String? = null
    private var rightPkg: String? = null

    private lateinit var leftPane: Pane
    private lateinit var rightPane: Pane
    private lateinit var startButton: TextView
    private lateinit var footer: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fullscreen()

        val prefs = getSharedPreferences("split", MODE_PRIVATE)
        leftPkg = prefs.getString("left", null)
        rightPkg = prefs.getString("right", null)

        leftPane = Pane(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, MP, 1f)
            onPick = { pick(LEFT) }
        }
        rightPane = Pane(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, MP, 1f)
            onPick = { pick(RIGHT) }
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(MP, 0, 1f)
            addView(leftPane)
            addView(View(this@MainActivity).apply {
                layoutParams = LinearLayout.LayoutParams(2.dp(this@MainActivity), MP)
                setBackgroundColor(0x33FFFFFF)
            })
            addView(rightPane)
        }

        startButton = TextView(this).apply {
            text = "开始分屏"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(0xFF04121A.toInt())
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            pad(this@MainActivity, 0, 13, 0, 13)
            background = gradientBg(intArrayOf(C_ACCENT, C_ACCENT2), 10)
            layoutParams = LinearLayout.LayoutParams(MP, WC).apply {
                setMargins(10.dp(this@MainActivity), 8.dp(this@MainActivity), 10.dp(this@MainActivity), 6.dp(this@MainActivity))
            }
            setOnClickListener { startSplit(false) }
            setOnLongClickListener {
                startSplit(true)
                true
            }
        }

        footer = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            setTextColor(C_TEXT_FAINT)
            gravity = Gravity.CENTER
            pad(this@MainActivity, 10, 0, 10, 8)
            setOnClickListener { showForceHelp() }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C_BG0)
            addView(row)
            addView(startButton)
            addView(footer)
        }
        setContentView(root)

        if (ForceSplit.hasPermission(this) && !ForceSplit.isForced(this)) {
            ForceSplit.enable(this)
        }

        refreshPanes()
        refreshFooter()
        loadApps { startWizard() }
    }

    /**
     * 第一步先选应用：左边没选就先选左，选完自动接着选右，
     * 两边都选好后直接进入分屏。
     */
    private fun startWizard() {
        when {
            leftPkg == null -> showPickerSequential(LEFT)
            rightPkg == null -> showPickerSequential(RIGHT)
        }
    }

    private fun showPickerSequential(side: Int) {
        loadApps { list -> showPicker(side, list, sequential = true) }
    }

    override fun onResume() {
        super.onResume()
        ForceSplit.restoreImmersive(this)
        refreshFooter()
    }

    /* ---------------- 启动分屏 ---------------- */
    private fun startSplit(freeform: Boolean) {
        val l = leftPkg
        val r = rightPkg
        if (l == null || r == null) {
            toast("请先选好左右两个应用")
            return
        }
        if (l == r) {
            toast("左右不能是同一个应用")
            return
        }
        // 只对这两个应用隐藏状态栏，避免顶部留白；回桌面自动恢复
        ForceSplit.applyImmersiveScoped(this, listOf(l, r, packageName))
        startButton.isEnabled = false
        val done: (String) -> Unit = { msg ->
            startButton.isEnabled = true
            toast(msg)
        }
        if (freeform) {
            AppLauncher.startFreeformPair(this, l, r, done)
        } else {
            AppLauncher.startSystemSplit(this, l, r, done)
        }
    }

    /* ---------------- 状态 ---------------- */
    private fun refreshPanes() {
        leftPane.bind(leftPkg)
        rightPane.bind(rightPkg)
    }

    private fun refreshFooter() {
        footer.text = if (ForceSplit.isForced(this)) {
            "长按「开始分屏」= 自由窗口模式 · 点此处设置"
        } else {
            "强制分屏未开启 · 点此授权（白名单外的应用需要）"
        }
        footer.setTextColor(if (ForceSplit.isForced(this)) C_TEXT_FAINT else C_WARN)
    }

    private fun setSide(side: Int, pkg: String?) {
        if (side == LEFT) leftPkg = pkg else rightPkg = pkg
        getSharedPreferences("split", MODE_PRIVATE).edit()
            .putString(if (side == LEFT) "left" else "right", pkg)
            .apply()
        refreshPanes()
    }

    private fun showForceHelp() {
        val forced = ForceSplit.isForced(this)
        val builder = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("强制分屏设置")
            .setMessage(
                if (forced) {
                    "强制分屏：已开启\n\n开始分屏时会只对这两个应用隐藏状态栏，回到桌面后系统状态栏自动恢复。"
                } else {
                    "强制分屏：未开启\n\n${ForceSplit.adbSteps(this)}"
                }
            )
            .setPositiveButton("关闭", null)
        if (ForceSplit.hasPermission(this) && !forced) {
            builder.setNeutralButton("一键开启") { _, _ ->
                val msg = ForceSplit.enable(this)
                refreshFooter()
                toast(msg)
            }
        }
        builder.show()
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

    private fun pick(side: Int) {
        loadApps { list -> showPicker(side, list) }
    }

    private fun showPicker(side: Int, list: List<InstalledApp>, sequential: Boolean = false) {
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(MP, (resources.displayMetrics.heightPixels * 0.55).toInt())
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            pad(this@MainActivity, 6, 6, 6, 6)
        }
        scroll.addView(column)

        var dialogRef: AlertDialog? = null
        fun close() = dialogRef?.dismiss()

        if (list.isEmpty()) {
            column.addView(TextView(this).apply {
                text = "没有读取到已安装应用"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(C_TEXT_FAINT)
                pad(this@MainActivity, 10, 14, 10, 14)
            })
        }

        for (app in list) {
            column.addView(row(app.icon, app.label, app.packageName) {
                setSide(side, app.packageName)
                close()
                if (sequential) {
                    handler.postDelayed({
                        if (side == LEFT && rightPkg == null) {
                            showPickerSequential(RIGHT)
                        } else if (leftPkg != null && rightPkg != null) {
                            startSplit(false)
                        }
                    }, 250)
                }
            })
        }

        val step = if (sequential) {
            if (side == LEFT) "第 1 步 · 左侧应用" else "第 2 步 · 右侧应用"
        } else {
            if (side == LEFT) "左侧应用" else "右侧应用"
        }
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(step)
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

    private fun row(icon: Drawable?, title: String, subtitle: String?, onClick: () -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            pad(this@MainActivity, 8, 9, 8, 9)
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
            }
            val texts = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, WC, 1f)
            }
            texts.addView(TextView(this@MainActivity).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTextColor(C_TEXT)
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

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    /* ---------------- 全屏 ---------------- */
    private fun fullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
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
        if (hasFocus) fullscreen()
    }

    /* ---------------- 半屏选择面板 ---------------- */
    private class Pane(context: Context) : FrameLayout(context) {

        var onPick: (() -> Unit)? = null

        private val iconView = ImageView(context)
        private val nameView = TextView(context)
        private val hintView = TextView(context)
        private val emptyView = TextView(context)

        init {
            setBackgroundColor(0xFF0A1218.toInt())
            isClickable = true
            setOnClickListener { onPick?.invoke() }

            emptyView.apply {
                text = "＋ 选择应用"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(C_TEXT_DIM)
                gravity = Gravity.CENTER
                layoutParams = LayoutParams(MP, MP)
            }
            addView(emptyView)

            val content = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LayoutParams(MP, MP)
            }
            iconView.apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LayoutParams(64.dp(context), 64.dp(context))
            }
            nameView.apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(C_TEXT)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                layoutParams = LayoutParams(MP, WC).apply { topMargin = 10.dp(context) }
            }
            hintView.apply {
                text = "点击更换"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setTextColor(C_TEXT_FAINT)
                gravity = Gravity.CENTER
                layoutParams = LayoutParams(WC, WC).apply { topMargin = 4.dp(context) }
            }
            content.addView(iconView)
            content.addView(nameView)
            content.addView(hintView)
            addView(content)
        }

        fun bind(pkg: String?) {
            if (pkg == null) {
                emptyView.visibility = VISIBLE
                iconView.visibility = GONE
                nameView.visibility = GONE
                hintView.visibility = GONE
                return
            }
            val app = InstalledApps.resolve(context, pkg)
            emptyView.visibility = GONE
            iconView.visibility = VISIBLE
            nameView.visibility = VISIBLE
            hintView.visibility = VISIBLE
            iconView.setImageDrawable(app?.icon)
            nameView.text = app?.label ?: pkg
        }
    }

    private companion object {
        const val LEFT = 0
        const val RIGHT = 1
    }
}
