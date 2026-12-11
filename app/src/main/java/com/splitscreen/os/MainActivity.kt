package com.splitscreen.os

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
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
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.splitscreen.os.apps.AppLauncher
import com.splitscreen.os.apps.ForceSplit
import com.splitscreen.os.apps.SplitMode
import com.splitscreen.os.apps.InstalledApp
import com.splitscreen.os.apps.InstalledApps
import com.splitscreen.os.util.*

/**
 * 分屏启动器：选好左右两个已安装应用，一键让它们在同一屏幕并排铺满。
 */
class MainActivity : Activity() {

    private var apps: List<InstalledApp> = emptyList()
    private var loading = false
    private var onLoaded: ((List<InstalledApp>) -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())

    private var leftPkg: String? = null
    private var rightPkg: String? = null

    private var splitMode = SplitMode.AUTO
    private var ratio = 0.5f

    private lateinit var leftCard: AppCard
    private lateinit var rightCard: AppCard
    private lateinit var startButton: TextView
    private lateinit var tipView: TextView
    private lateinit var forceView: TextView
    private lateinit var ratioRow: LinearLayout
    private lateinit var ratioLabel: TextView
    private val chipViews = mutableListOf<TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        immersive()

        val prefs = getSharedPreferences("split", MODE_PRIVATE)
        leftPkg = prefs.getString("left", null)
        rightPkg = prefs.getString("right", null)
        splitMode = runCatching { SplitMode.valueOf(prefs.getString("mode", "AUTO")!!) }
            .getOrDefault(SplitMode.AUTO)
        ratio = prefs.getFloat("ratio", 0.5f).coerceIn(0.3f, 0.7f)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C_BG0)
            pad(this@MainActivity, 18, 14, 18, 14)
        }

        root.addView(TextView(this).apply {
            text = "分屏启动器"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(C_TEXT)
            setTypeface(typeface, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "选择左右两个应用，点开始后让它们在同一屏幕并排铺满"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(C_TEXT_DIM)
            layoutParams = LinearLayout.LayoutParams(WC, WC).apply { topMargin = 3.dp(this@MainActivity) }
        })

        val cards = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(MP, 0, 1f).apply {
                topMargin = 14.dp(this@MainActivity)
                bottomMargin = 14.dp(this@MainActivity)
            }
        }
        leftCard = AppCard(this, "左侧窗口").apply {
            layoutParams = LinearLayout.LayoutParams(0, MP, 1f).apply { rightMargin = 7.dp(this@MainActivity) }
            onPick = { pick(LEFT) }
            onClear = { setSide(LEFT, null) }
        }
        rightCard = AppCard(this, "右侧窗口").apply {
            layoutParams = LinearLayout.LayoutParams(0, MP, 1f).apply { leftMargin = 7.dp(this@MainActivity) }
            onPick = { pick(RIGHT) }
            onClear = { setSide(RIGHT, null) }
        }
        cards.addView(leftCard)
        cards.addView(rightCard)
        root.addView(cards)

        // 分屏方式：自动（系统分屏）/ 左右 / 上下（自由窗口）
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(MP, WC).apply { bottomMargin = 10.dp(this@MainActivity) }
        }
        chipViews.add(modeChip("自动", SplitMode.AUTO, modeRow, 8.dp(this)))
        chipViews.add(modeChip("左右", SplitMode.SIDE, modeRow, 8.dp(this)))
        chipViews.add(modeChip("上下", SplitMode.TOP, modeRow, 0))
        root.addView(modeRow)

        // 比例调节（仅自由窗口模式）
        ratioRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(MP, WC).apply { bottomMargin = 10.dp(this@MainActivity) }
        }
        ratioLabel = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(C_TEXT_DIM)
            layoutParams = LinearLayout.LayoutParams(WC, WC).apply { rightMargin = 10.dp(this@MainActivity) }
        }
        val seek = SeekBar(this).apply {
            max = 100
            progress = (ratio * 100).toInt()
            layoutParams = LinearLayout.LayoutParams(0, WC, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    ratio = p.coerceIn(30, 70) / 100f
                    getSharedPreferences("split", MODE_PRIVATE).edit()
                        .putFloat("ratio", ratio).apply()
                    refreshModeUi()
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        ratioRow.addView(ratioLabel)
        ratioRow.addView(seek)
        root.addView(ratioRow)

        forceView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.CENTER_VERTICAL
            pad(this@MainActivity, 12, 9, 12, 9)
            background = roundedBg(0x14FFB547, 10)
            layoutParams = LinearLayout.LayoutParams(MP, WC).apply { bottomMargin = 10.dp(this@MainActivity) }
            setOnClickListener { onForceClicked() }
        }
        root.addView(forceView)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(TextView(this).apply {
            text = "交换"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(C_TEXT)
            gravity = Gravity.CENTER
            pad(this@MainActivity, 18, 12, 18, 12)
            background = roundedBg(C_PANEL2, 12, 1, C_STROKE)
            layoutParams = LinearLayout.LayoutParams(WC, WC).apply { rightMargin = 10.dp(this@MainActivity) }
            setOnClickListener {
                val l = leftPkg
                setSide(LEFT, rightPkg)
                setSide(RIGHT, l)
            }
        })
        startButton = TextView(this).apply {
            text = "开始分屏"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(0xFF04121A.toInt())
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            pad(this@MainActivity, 0, 13, 0, 13)
            background = gradientBg(intArrayOf(C_ACCENT, C_ACCENT2), 12)
            layoutParams = LinearLayout.LayoutParams(0, WC, 1f)
            setOnClickListener { startSplit() }
        }
        actions.addView(startButton)
        root.addView(actions)

        tipView = TextView(this).apply {
            text = "点卡片选择应用 · 长按清空\n自动=系统分屏（分隔条可拖动）· 左右/上下=自由窗口按比例铺满\n${AppLauncher.capability(this@MainActivity)}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            setTextColor(C_TEXT_FAINT)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(MP, WC).apply { topMargin = 10.dp(this@MainActivity) }
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("本机多窗口能力")
                    .setMessage(AppLauncher.capability(this@MainActivity) + "\n\n若开始分屏后仍是先后全屏打开，说明该车机固件未开放第三方并排分屏。")
                    .setPositiveButton("知道了", null)
                    .show()
            }
        }
        root.addView(tipView)

        setContentView(root)
        refreshCards()
        refreshForce()
        refreshModeUi()
        loadApps { }
    }

    private fun modeChip(label: String, m: SplitMode, parent: LinearLayout, trailingMargin: Int): TextView {
        val chip = TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            gravity = Gravity.CENTER
            pad(this@MainActivity, 0, 9, 0, 9)
            layoutParams = LinearLayout.LayoutParams(0, WC, 1f).apply {
                rightMargin = trailingMargin
            }
            setOnClickListener {
                splitMode = m
                getSharedPreferences("split", MODE_PRIVATE).edit()
                    .putString("mode", m.name).apply()
                refreshModeUi()
            }
        }
        parent.addView(chip)
        return chip
    }

    private fun refreshModeUi() {
        chipViews.forEachIndexed { i, chip ->
            val selected = i == splitMode.ordinal
            chip.background = if (selected) {
                gradientBg(intArrayOf(C_ACCENT, C_ACCENT2), 10)
            } else {
                roundedBg(C_PANEL2, 10, 1, C_STROKE)
            }
            chip.setTextColor(if (selected) 0xFF04121A.toInt() else C_TEXT)
            chip.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        }
        ratioRow.visibility = if (splitMode == SplitMode.AUTO) View.GONE else View.VISIBLE
        val p = (ratio * 100).toInt()
        ratioLabel.text = if (splitMode == SplitMode.TOP) {
            "上 $p% / 下 ${100 - p}%"
        } else {
            "左 $p% / 右 ${100 - p}%"
        }
    }

    override fun onResume() {
        super.onResume()
        refreshForce()
    }

    /* ---------------- 强制分屏开关 ---------------- */
    private fun refreshForce() {
        val forced = ForceSplit.isForced(this)
        val hasPerm = ForceSplit.hasPermission(this)
        forceView.text = when {
            forced -> "强制分屏：已开启 · 白名单外的应用也能并排"
            hasPerm -> "强制分屏：未开启 · 点此一键开启"
            else -> "强制分屏：未开启 · 需一次 ADB 授权（点此查看步骤）"
        }
        forceView.setTextColor(if (forced) C_OK else C_WARN)
        forceView.background = roundedBg(if (forced) 0x143DD68C else 0x14FFB547, 10)
    }

    private fun onForceClicked() {
        if (ForceSplit.isForced(this)) {
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("强制分屏已开启")
                .setMessage("系统已把任意应用视为可调整大小，白名单外的应用也能并排。\n\n如果某个应用仍然独占全屏，请重开车机分屏或重启车机后重试。")
                .setPositiveButton("知道了", null)
                .show()
            return
        }
        if (ForceSplit.hasPermission(this)) {
            val msg = ForceSplit.enable(this)
            refreshForce()
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("开启强制分屏")
            .setMessage(ForceSplit.adbSteps)
            .setPositiveButton("我已授权，重试") { _, _ ->
                if (ForceSplit.hasPermission(this)) {
                    val msg = ForceSplit.enable(this)
                    refreshForce()
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, "仍未获得授权，请确认已执行 ADB 命令", Toast.LENGTH_LONG).show()
                }
            }
            .setNeutralButton("复制命令") { _, _ ->
                val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(
                    android.content.ClipData.newPlainText(
                        "adb",
                        "adb shell pm grant com.splitscreen.os android.permission.WRITE_SECURE_SETTINGS"
                    )
                )
                Toast.makeText(this, "已复制授权命令", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    /* ---------------- 卡片状态 ---------------- */
    private fun refreshCards() {
        leftCard.setApp(leftPkg)
        rightCard.setApp(rightPkg)
        startButton.alpha = if (leftPkg != null && rightPkg != null) 1f else 0.55f
    }

    private fun setSide(side: Int, pkg: String?) {
        if (side == LEFT) leftPkg = pkg else rightPkg = pkg
        getSharedPreferences("split", MODE_PRIVATE).edit()
            .putString(if (side == LEFT) "left" else "right", pkg)
            .apply()
        refreshCards()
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
            layoutParams = LinearLayout.LayoutParams(
                MP, (resources.displayMetrics.heightPixels * 0.55).toInt()
            )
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
            })
        }

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (side == LEFT) "选择左侧应用" else "选择右侧应用")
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

    /* ---------------- 开始分屏 ---------------- */
    private fun startSplit() {
        val l = leftPkg
        val r = rightPkg
        if (l == null || r == null) {
            Toast.makeText(this, "请先选好左右两个应用", Toast.LENGTH_SHORT).show()
            return
        }
        if (l == r) {
            Toast.makeText(this, "左右不能是同一个应用", Toast.LENGTH_SHORT).show()
            return
        }
        startButton.isEnabled = false
        val forced = ForceSplit.isForced(this)
        val targetMode = splitMode
        val targetRatio = ratio
        AppLauncher.startSplit(this, l, r, targetMode, targetRatio) { msg ->
            startButton.isEnabled = true
            val prefix = if (forced) "" else "未开启强制分屏，白名单外的应用可能仍全屏。"
            Toast.makeText(this, msg + (if (prefix.isEmpty()) "" else "\n$prefix"), Toast.LENGTH_LONG).show()
        }
    }

    /* ---------------- 沉浸 ---------------- */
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

    /* ---------------- 应用卡片 ---------------- */
    private class AppCard(context: Context, private val caption: String) : LinearLayout(context) {

        var onPick: (() -> Unit)? = null
        var onClear: (() -> Unit)? = null

        private val iconView = ImageView(context)
        private val nameView = TextView(context)

        init {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            background = roundedBg(C_PANEL, 14, 1, C_STROKE)
            isClickable = true
            setOnClickListener { onPick?.invoke() }
            setOnLongClickListener {
                onClear?.invoke()
                true
            }

            addView(TextView(context).apply {
                text = caption
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                setTextColor(C_ACCENT)
                gravity = Gravity.CENTER
            })
            iconView.apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LayoutParams(56.dp(context), 56.dp(context)).apply {
                    topMargin = 10.dp(context)
                }
            }
            addView(iconView)
            nameView.apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(C_TEXT)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LayoutParams(MP, WC).apply { topMargin = 8.dp(context) }
            }
            addView(nameView)
        }

        fun setApp(pkg: String?) {
            if (pkg == null) {
                iconView.setImageDrawable(null)
                iconView.background = roundedBg(0x14FFFFFF, 28)
                nameView.text = "点击选择应用"
                nameView.setTextColor(C_TEXT_DIM)
            } else {
                val app = InstalledApps.resolve(context, pkg)
                iconView.background = null
                iconView.setImageDrawable(app?.icon)
                nameView.text = app?.label ?: pkg
                nameView.setTextColor(C_TEXT)
            }
        }
    }

    private companion object {
        const val LEFT = 0
        const val RIGHT = 1
    }
}
