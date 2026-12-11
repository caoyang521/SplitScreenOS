package com.splitscreen.os

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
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
 * 整屏对半：一块屏幕从正中间切成左右两半，无外边距、无标题栏。
 * 中间 10dp 细条可拖动改比例；应用启动坐标取整屏的一半，不含任何内缩。
 */
class MainActivity : Activity() {

    private var apps: List<InstalledApp> = emptyList()
    private var loading = false
    private var onLoaded: ((List<InstalledApp>) -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())

    private var leftPkg: String? = null
    private var rightPkg: String? = null
    private var ratio = 0.5f
    private var launchedLeft = false
    private var launchedRight = false

    private lateinit var row: LinearLayout
    private lateinit var leftPane: Pane
    private lateinit var rightPane: Pane
    private lateinit var divider: FrameLayout
    private lateinit var dividerLine: View
    private lateinit var footer: TextView

    private val rowLocation = IntArray(2)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fullscreen()

        val prefs = getSharedPreferences("split", MODE_PRIVATE)
        leftPkg = prefs.getString("left", null)
        rightPkg = prefs.getString("right", null)
        ratio = prefs.getFloat("ratio", 0.5f).coerceIn(0.15f, 0.85f)

        leftPane = Pane(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, MP, ratio)
            onPick = { pick(0) }
            onOpen = { launchPane(0) }
            onClear = { setSide(0, null) }
        }
        rightPane = Pane(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, MP, 1f - ratio)
            onPick = { pick(1) }
            onOpen = { launchPane(1) }
            onClear = { setSide(1, null) }
        }
        dividerLine = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(2.dp(this@MainActivity), MP, Gravity.CENTER)
            setBackgroundColor(0x40FFFFFF)
        }
        divider = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(12.dp(this@MainActivity), MP)
            addView(dividerLine)
            setOnTouchListener(dividerTouch())
        }
        row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(leftPane)
            addView(divider)
            addView(rightPane)
        }

        footer = TextView(this).apply {
            text = "强制分屏未开启 · 点此授权"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            setTextColor(0xCCFFB547.toInt())
            gravity = Gravity.CENTER
            pad(this@MainActivity, 10, 4, 10, 4)
            background = roundedBg(0x99000000.toInt(), 6)
            layoutParams = FrameLayout.LayoutParams(WC, WC, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = 6.dp(this@MainActivity)
            }
            setOnClickListener { onFooterClick() }
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(C_BG0)
        }
        root.addView(row, FrameLayout.LayoutParams(MP, MP))
        root.addView(footer)
        setContentView(root)

        if (ForceSplit.hasPermission(this) && (!ForceSplit.isForced(this) || !ForceSplit.isImmersiveForced(this))) {
            ForceSplit.enable(this)
        }

        refreshPanes()
        refreshFooter()
        loadApps { }
    }

    override fun onResume() {
        super.onResume()
        // 回到本界面时收起悬浮条，避免和界面内分隔条重复
        try {
            OverlayService.stop(this)
        } catch (_: Throwable) {
        }
        refreshFooter()
    }

    /* ---------------- 分隔条 ---------------- */
    private fun dividerTouch(): View.OnTouchListener = View.OnTouchListener { view, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dividerLine.setBackgroundColor(C_ACCENT)
                row.getLocationOnScreen(rowLocation)
                true
            }
            MotionEvent.ACTION_MOVE -> {
                val w = row.width.toFloat()
                if (w > 0f) applyRatio(((e.rawX - rowLocation[0]) / w).coerceIn(0.15f, 0.85f))
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dividerLine.setBackgroundColor(0x40FFFFFF)
                getSharedPreferences("split", MODE_PRIVATE).edit().putFloat("ratio", ratio).apply()
                relayoutIfLaunched()
                true
            }
            else -> false
        }
    }

    private fun applyRatio(r: Float) {
        if (r == ratio) return
        ratio = r
        (leftPane.layoutParams as LinearLayout.LayoutParams).weight = ratio
        (rightPane.layoutParams as LinearLayout.LayoutParams).weight = 1f - ratio
        leftPane.requestLayout()
        rightPane.requestLayout()
    }

    private fun relayoutIfLaunched() {
        val l = leftPkg
        val r = rightPkg
        if (l == null || r == null || !launchedLeft || !launchedRight) return
        handler.postDelayed({
            AppLauncher.launchPair(this, l, halfBounds(true), r, halfBounds(false)) { ok ->
                if (!ok) toast("重排未完成，系统可能锁定了窗口尺寸")
            }
        }, 150)
    }

    /* ---------------- 整屏坐标 ---------------- */
    private fun halfBounds(left: Boolean): Rect = AppLauncher.boundsFor(this, ratio, left)

    /* ---------------- 启动 ---------------- */
    private fun launchPane(index: Int) {
        val pkg = (if (index == LEFT_SIDE) leftPkg else rightPkg) ?: return
        val ok = AppLauncher.launchOne(this, pkg, halfBounds(index == LEFT_SIDE))
        if (index == LEFT_SIDE) launchedLeft = ok else launchedRight = ok
        if (!ok) toast("启动失败")
        refreshPanes()
        startOverlayIfPossible()
    }

    /** 应用盖住界面后，靠悬浮分隔条继续调整比例 */
    private fun startOverlayIfPossible() {
        if (android.provider.Settings.canDrawOverlays(this)) {
            try {
                OverlayService.start(this)
            } catch (_: Throwable) {
            }
        } else {
            refreshFooter()
        }
    }

    /* ---------------- 状态 ---------------- */
    private fun refreshPanes() {
        leftPane.bind(leftPkg, launchedLeft)
        rightPane.bind(rightPkg, launchedRight)
    }

    private fun refreshFooter() {
        val forced = ForceSplit.isForced(this)
        val immersive = ForceSplit.isImmersiveForced(this)
        val overlay = android.provider.Settings.canDrawOverlays(this)
        when {
            !forced -> {
                footer.visibility = View.VISIBLE
                footer.text = "强制分屏未开启 · 点此授权"
            }
            !immersive -> {
                footer.visibility = View.VISIBLE
                footer.text = "强制全屏未开启 · 点此去掉顶部留白"
            }
            !overlay && launchedLeft && launchedRight -> {
                footer.visibility = View.VISIBLE
                footer.text = "开启悬浮调节 · 让分隔条浮在应用上方"
            }
            else -> footer.visibility = View.GONE
        }
    }

    private fun setSide(side: Int, pkg: String?) {
        if (side == 0) {
            leftPkg = pkg
            launchedLeft = false
        } else {
            rightPkg = pkg
            launchedRight = false
        }
        getSharedPreferences("split", MODE_PRIVATE).edit()
            .putString(if (side == 0) "left" else "right", pkg)
            .apply()
        refreshPanes()
    }

    private fun onFooterClick() {
        val forced = ForceSplit.isForced(this)
        val immersive = ForceSplit.isImmersiveForced(this)
        when {
            !forced || !immersive -> showForceHelp()
            !android.provider.Settings.canDrawOverlays(this) -> {
                toast("请允许「显示在其他应用上层」，用于悬浮分隔条")
                try {
                    startActivity(
                        android.content.Intent(
                            android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            android.net.Uri.parse("package:$packageName")
                        )
                    )
                } catch (_: Throwable) {
                }
            }
            else -> {
                startOverlayIfPossible()
                toast("悬浮分隔条已启动，拖动后自动重排")
            }
        }
    }

    private fun showForceHelp() {
        val forced = ForceSplit.isForced(this)
        val immersive = ForceSplit.isImmersiveForced(this)
        val state = when {
            forced && immersive -> "强制分屏：已开启\n强制全屏：已开启"
            forced -> "强制分屏：已开启\n强制全屏：未开启（顶部仍会有状态栏留白）"
            else -> "强制分屏：未开启"
        }
        val builder = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("强制分屏 / 强制全屏")
            .setMessage(if (forced && immersive) state else "$state\n\n${ForceSplit.adbSteps}")
            .setPositiveButton("关闭", null)
        if (ForceSplit.hasPermission(this) && !(forced && immersive)) {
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

    private fun showPicker(side: Int, list: List<InstalledApp>) {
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
                launchPane(side)
            })
        }

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (side == 0) "左半屏应用" else "右半屏应用")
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
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    /* ---------------- 全屏 ---------------- */
    private fun fullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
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

    /* ---------------- 单半屏 ---------------- */
    private class Pane(context: Context) : FrameLayout(context) {

        var onPick: (() -> Unit)? = null
        var onOpen: (() -> Unit)? = null
        var onClear: (() -> Unit)? = null

        private val content = LinearLayout(context)
        private val iconView = ImageView(context)
        private val nameView = TextView(context)
        private val hintView = TextView(context)
        private val emptyTitle = TextView(context)
        private val switchChip = TextView(context)

        init {
            setBackgroundColor(0xFF0A1218.toInt())

            content.orientation = LinearLayout.VERTICAL
            content.gravity = Gravity.CENTER
            content.layoutParams = LayoutParams(MP, MP)
            content.isClickable = true
            content.setOnClickListener { onOpen?.invoke() }
            content.setOnLongClickListener {
                onClear?.invoke()
                true
            }

            emptyTitle.apply {
                text = "＋ 选择应用"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(C_TEXT_DIM)
                gravity = Gravity.CENTER
            }
            iconView.apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LayoutParams(56.dp(context), 56.dp(context))
            }
            nameView.apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(C_TEXT)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                layoutParams = LayoutParams(MP, WC).apply { topMargin = 8.dp(context) }
            }
            hintView.apply {
                text = "点击打开"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setTextColor(C_TEXT_FAINT)
                gravity = Gravity.CENTER
                layoutParams = LayoutParams(WC, WC).apply { topMargin = 4.dp(context) }
            }

            content.addView(emptyTitle)
            content.addView(iconView)
            content.addView(nameView)
            content.addView(hintView)
            addView(content, LayoutParams(MP, MP))

            switchChip.apply {
                text = "换"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setTextColor(0xCCFFFFFF.toInt())
                gravity = Gravity.CENTER
                pad(context, 9, 5, 9, 5)
                background = roundedBg(0x66000000, 6)
                layoutParams = LayoutParams(WC, WC, Gravity.TOP or Gravity.END).apply {
                    topMargin = 8.dp(context)
                    rightMargin = 8.dp(context)
                }
                setOnClickListener { onPick?.invoke() }
            }
            addView(switchChip)
        }

        fun bind(pkg: String?, launched: Boolean) {
            if (pkg == null) {
                emptyTitle.visibility = VISIBLE
                iconView.visibility = GONE
                nameView.visibility = GONE
                hintView.visibility = GONE
                switchChip.visibility = GONE
                content.setOnClickListener { onPick?.invoke() }
                return
            }
            val app = InstalledApps.resolve(context, pkg)
            emptyTitle.visibility = GONE
            iconView.visibility = VISIBLE
            nameView.visibility = VISIBLE
            hintView.visibility = VISIBLE
            switchChip.visibility = VISIBLE
            iconView.setImageDrawable(app?.icon)
            nameView.text = app?.label ?: pkg
            hintView.text = if (launched) "已打开 · 点此重开" else "点击打开"
            hintView.setTextColor(if (launched) C_OK else C_TEXT_FAINT)
            content.setOnClickListener { onOpen?.invoke() }
        }
    }

    private companion object {
        const val LEFT_SIDE = 0
    }
}
