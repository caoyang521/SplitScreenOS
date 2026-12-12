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
import com.splitscreen.os.apps.InstalledApp
import com.splitscreen.os.apps.InstalledApps
import com.splitscreen.os.util.*

/**
 * 选两个应用 → 用本地 ADB 执行 am stack resize，强制把任意应用摆成左右半屏。
 * 车机不支持并排也不影响：resize 是系统级命令，不看应用声明。
 */
class MainActivity : Activity() {

    private var apps: List<InstalledApp> = emptyList()
    private var loading = false
    private var onLoaded: ((List<InstalledApp>) -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())

    private var leftPkg: String? = null
    private var rightPkg: String? = null
    private var dividerX = 0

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
        val rect = AppLauncher.screenRect(this)
        dividerX = prefs.getInt("dividerX", rect.width() / 2)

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
                refreshStatus()
                toast("正在重新检测本地 ADB 连接…")
                true
            }
        }

        footer = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            setTextColor(C_TEXT_FAINT)
            gravity = Gravity.CENTER
            pad(this@MainActivity, 10, 0, 10, 8)
            setOnClickListener { showAdbHelp() }
        }

        statusView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            gravity = Gravity.CENTER
            pad(this@MainActivity, 8, 6, 8, 6)
            setOnClickListener { showAdbHelp() }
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

        refreshPanes()
        refreshFooter()
        refreshStatus()

        val pickSide = intent.getIntExtra("pickSide", -1)
        if (pickSide == LEFT || pickSide == RIGHT) {
            loadApps { list -> showPicker(pickSide, list, applyAfterPick = true) }
        } else {
            loadApps { startWizard() }
        }
    }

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
        refreshStatus()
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
        reallyStart(l, r)
    }

    private fun reallyStart(l: String, r: String) {
        // 对这两个应用隐藏状态栏/导航栏，回桌面由悬浮条监听 HOME 自动还原
        Thread { AppLauncher.applyImmersive(this, listOf(l, r)) }.start()

        ensureOverlay()
        val prefs = getSharedPreferences("split", MODE_PRIVATE)
        val rect = AppLauncher.screenRect(this)
        if (dividerX == 0) dividerX = rect.width() / 2
        prefs.edit().putInt("dividerX", dividerX).apply()

        startButton.isEnabled = false
        AppLauncher.startPair(this, l, r, dividerX) { msg ->
            startButton.isEnabled = true
            toast(msg)
        }
        // 选应用界面先退到后台，露出刚启动的两个窗口
        handler.postDelayed({ moveTaskToBack(true) }, 400)
    }

    /** 只替换某一侧的应用：启动新应用 → 重新 resize 两个窗口 */
    private fun applySide(side: Int, pkg: String) {
        val l = leftPkg
        val r = rightPkg
        val prefs = getSharedPreferences("split", MODE_PRIVATE)
        if (dividerX == 0) dividerX = AppLauncher.screenRect(this).width() / 2
        prefs.edit().putInt("dividerX", dividerX).apply()
        if (l == null || r == null) {
            startSplit()
            return
        }
        Thread { AppLauncher.applyImmersive(this, listOf(l, r)) }.start()
        ensureOverlay()
        AppLauncher.launchSingle(this, pkg, AppLauncher.boundsFor(this, dividerX, side == LEFT))
        handler.postDelayed({
            Thread { AppLauncher.resizeStacks(this, l, r, dividerX) }.start()
        }, 1300)
    }

    /** 中间的紫色分隔条需要悬浮窗权限 */
    private fun ensureOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            toast("开启「悬浮窗」权限后，中间的紫色条才能拖动调比例")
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

    /* ---------------- 状态 ---------------- */
    private fun refreshPanes() {
        leftPane.bind(leftPkg)
        rightPane.bind(rightPkg)
    }

    private fun refreshFooter() {
        footer.text = "长按「开始分屏」= 重新检测 ADB · 点此看开启方法 · 分屏后拖中间紫条改比例"
        footer.setTextColor(C_TEXT_FAINT)
    }

    /** 顶部状态条：检测本地 adbd 是否可达，不猜 */
    private fun refreshStatus() {
        statusView.text = "检测本地 ADB 连接…"
        statusView.setTextColor(C_TEXT_DIM)
        Thread {
            val ready = AppLauncher.isAdbReady()
            handler.post {
                if (ready) {
                    statusView.text = "本地 ADB 已就绪 · 任意应用可强制并排"
                    statusView.setTextColor(C_OK)
                    statusView.setBackgroundColor(0x00000000)
                } else {
                    statusView.text = "未连到本地 adb（点此开启，只需一次 adb tcpip 5555）"
                    statusView.setTextColor(C_WARN)
                    statusView.setBackgroundColor(0x22FF9800)
                }
            }
        }.start()
    }

    private fun setSide(side: Int, pkg: String?) {
        if (side == LEFT) leftPkg = pkg else rightPkg = pkg
        getSharedPreferences("split", MODE_PRIVATE).edit()
            .putString(if (side == LEFT) "left" else "right", pkg)
            .apply()
        refreshPanes()
    }

    private fun showAdbHelp() {
        statusView.text = "检测本地 ADB 连接…"
        Thread {
            val ready = AppLauncher.isAdbReady()
            handler.post { showAdbHelpDialog(ready) }
        }.start()
    }

    private fun showAdbHelpDialog(ready: Boolean) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (ready) "本地 ADB：已就绪" else "本地 ADB：未连接")
            .setMessage(
                if (ready) {
                    "已连到车机本地的 adbd，任意应用都能强制并排分屏。\n\n" +
                        "分屏后拖中间的紫色竖条改比例；按桌面键（HOME）自动还原全屏与状态栏。"
                } else {
                    "本应用通过连车机本地的 adbd 执行 am stack resize 来强制分屏，需要先让 adbd 监听端口（一次性）：\n\n" +
                        "1. 车机开启开发者选项 + USB 调试，用电脑连上\n" +
                        "2. 电脑执行：\n   adb tcpip 5555\n" +
                        "3. 拔掉线也没关系，回到本应用长按「开始分屏」重新检测\n\n" +
                        "授权只需一次。若车机弹出「允许 USB 调试」请勾选始终允许。"
                }
            )
            .setPositiveButton("关闭") { _, _ -> refreshStatus() }
            .setNegativeButton("复制 adb tcpip 5555") { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("adb", "adb tcpip 5555"))
                toast("已复制：adb tcpip 5555")
            }
            .show()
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

    private fun showPicker(
        side: Int,
        list: List<InstalledApp>,
        sequential: Boolean = false,
        applyAfterPick: Boolean = false
    ) {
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
                when {
                    applyAfterPick -> handler.postDelayed({ applySide(side, app.packageName) }, 220)
                    sequential -> handler.postDelayed({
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
    }
}
