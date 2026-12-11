package com.splitscreen.os

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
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

    /** 刚发起分屏：此时的 onStop 是「去分屏」而不是「回桌面」，不能还原沉浸策略 */
    private var launchingSplit = false

    private lateinit var leftPane: Pane
    private lateinit var rightPane: Pane
    private lateinit var startButton: TextView
    private lateinit var footer: TextView
    private lateinit var statusView: TextView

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
            setOnClickListener { startSplit() }
            setOnLongClickListener {
                cycleTopOffset()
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

        statusView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            gravity = Gravity.CENTER
            pad(this@MainActivity, 8, 6, 8, 6)
            setOnClickListener { showForceHelp() }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C_BG0)
            addView(statusView)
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
        refreshStatus()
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
        refreshStatus()
    }

    /**
     * 离开界面时还原系统状态栏策略。
     * 只有在「不是刚发起分屏」的情况下才还原，所以回桌面能立刻恢复原来的显示。
     */
    override fun onStop() {
        super.onStop()
        if (!launchingSplit) ForceSplit.restoreImmersive(this)
    }

    /* ---------------- 启动分屏 ---------------- */
    private fun startSplit() {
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
        val forced = ForceSplit.isForced(this)
        val blocked = listOf(l, r).filter { !InstalledApps.isSplitCapable(this, it) }
        if (!forced && blocked.isNotEmpty()) {
            showBlockedDialog(blocked)
            return
        }
        reallyStart(l, r)
    }

    private fun reallyStart(l: String, r: String) {
        markLaunching()
        ForceSplit.applyImmersiveScoped(this, listOf(l, r))
        startButton.isEnabled = false

        val sp = getSharedPreferences("split", MODE_PRIVATE)
        val ratio = sp.getFloat("ratio", 0.5f)
        val offset = sp.getInt("topOffset", 32)
        ensureOverlay()
        AppLauncher.startPair(this, l, r, ratio, offset) { msg ->
            startButton.isEnabled = true
            toast(msg)
        }
    }

    /** 中间的紫色细条需要悬浮窗权限，没有就先引导开启 */
    private fun ensureOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            toast("开启「悬浮窗」权限后，中间的紫色细条才能拖动调比例")
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (_: Throwable) {
            }
            return
        }
        try {
            startService(Intent(this, SplitOverlayService::class.java))
        } catch (_: Throwable) {
        }
    }

    /** 长按开始分屏：在几档顶部偏移之间切换，用来把自由窗口标题栏推到屏幕外 */
    private fun cycleTopOffset() {
        val sp = getSharedPreferences("split", MODE_PRIVATE)
        val steps = intArrayOf(0, 16, 32, 48, 64)
        val cur = sp.getInt("topOffset", 32)
        val next = steps[((steps.indexOf(cur).takeIf { it >= 0 } ?: -1) + 1) % steps.size]
        sp.edit().putInt("topOffset", next).apply()
        refreshFooter()
        toast("顶部偏移 $next dp，点「开始分屏」生效")
    }

    private fun markLaunching() {
        launchingSplit = true
        handler.removeCallbacksAndMessages(LAUNCH_TOKEN)
        handler.postAtTime({ launchingSplit = false }, LAUNCH_TOKEN, android.os.SystemClock.uptimeMillis() + 3000)
    }

    /** 选中的应用不支持分屏且强制分屏没开：先把原因和命令说清楚，再让用户决定 */
    private fun showBlockedDialog(pkgs: List<String>) {
        val names = pkgs.map { InstalledApps.resolve(this, it)?.label ?: it }.joinToString("、")
        val cmd = "adb shell settings put global force_resizable_activities 1"
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("还没开强制分屏")
            .setMessage(
                "$names 没有声明可调整大小，车机分屏会把它们全屏打开并盖住另一半。\n\n" +
                    "任意应用都能分屏的前提是打开系统的强制开关，这个开关只能由 ADB 写入一次：\n\n" +
                    "① 车机开启开发者选项 + USB 调试，连电脑\n" +
                    "② 执行下面这条命令\n\n$cmd\n\n" +
                    "③ 回到本应用，点顶部状态条确认「已开启」后再分屏\n\n" +
                    "授权一次即可，重启车机后仍然有效。"
            )
            .setPositiveButton("复制命令") { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("adb", cmd))
                toast("命令已复制")
            }
            .setNeutralButton("仍要尝试") { _, _ -> reallyStart(leftPkg!!, rightPkg!!) }
            .setNegativeButton("取消", null)
            .show()
    }

    /* ---------------- 状态 ---------------- */
    private fun refreshPanes() {
        leftPane.bind(leftPkg)
        rightPane.bind(rightPkg)
    }

    private fun refreshFooter() {
        val offset = getSharedPreferences("split", MODE_PRIVATE).getInt("topOffset", 32)
        footer.text = "顶部偏移 ${offset}dp · 长按「开始分屏」切换 · 分屏后拖中间紫条改比例"
        footer.setTextColor(C_TEXT_FAINT)
    }

    /** 顶部状态条：直接显示系统里的真实开关值，不猜 */
    private fun refreshStatus() {
        val forced = ForceSplit.isForced(this)
        val freeform = ForceSplit.isFreeformOn(this)
        statusView.text = if (forced) {
            "强制分屏 已开启 · 任意应用可并排" + if (freeform) " · 自由窗口已开" else ""
        } else {
            "强制分屏 未开启（系统值 = 0）· 白名单外的应用会全屏覆盖 · 点此开启"
        }
        statusView.setTextColor(if (forced) C_TEXT_DIM else C_WARN)
        statusView.setBackgroundColor(if (forced) 0x00000000 else 0x22FF9800)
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
        val cmd = "adb shell pm grant $packageName android.permission.WRITE_SECURE_SETTINGS"
        val builder = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (forced) "强制分屏：已开启" else "强制分屏：未开启")
            .setMessage(
                if (forced) {
                    "系统当前值 force_resizable_activities = 1\n\n任意应用都能被并排分屏。开始分屏时只对这两个应用隐藏状态栏，回到桌面后系统状态栏自动恢复。"
                } else {
                    ForceSplit.adbSteps(this)
                }
            )
            .setPositiveButton("关闭", null)
        if (!forced) {
            builder.setNegativeButton("复制命令") { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("adb", cmd))
                toast("已复制授权命令")
            }
        }
        if (ForceSplit.hasPermission(this) && !forced) {
            builder.setNeutralButton("一键开启") { _, _ ->
                val msg = ForceSplit.enable(this)
                refreshFooter()
                refreshStatus()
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
            val unsupported = !ForceSplit.isForced(this) && !InstalledApps.isSplitCapable(this, app.packageName)
            val subtitle = if (unsupported) "${app.packageName} · 需先开启强制分屏" else app.packageName
            column.addView(row(app.icon, app.label, subtitle) {
                setSide(side, app.packageName)
                close()
                if (sequential) {
                    handler.postDelayed({
                        if (side == LEFT && rightPkg == null) {
                            showPickerSequential(RIGHT)
                        } else if (leftPkg != null && rightPkg != null) {
                            startSplit()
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
        val LAUNCH_TOKEN = Any()
    }
}
