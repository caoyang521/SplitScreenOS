package com.splitscreen.os

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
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
 * 强制双栏分屏：左右各占一半，中间分隔条可拖动调整比例。
 * 不分模式、不做能力判断，统一按指定区域强制启动应用。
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

    private lateinit var paneRow: LinearLayout
    private lateinit var leftPane: Pane
    private lateinit var rightPane: Pane
    private lateinit var divider: FrameLayout
    private lateinit var footer: TextView

    private val rowLocation = IntArray(2)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        immersive()

        val prefs = getSharedPreferences("split", MODE_PRIVATE)
        leftPkg = prefs.getString("left", null)
        rightPkg = prefs.getString("right", null)
        ratio = prefs.getFloat("ratio", 0.5f).coerceIn(0.2f, 0.8f)

        paneRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(C_BG0)
            layoutParams = LinearLayout.LayoutParams(MP, 0, 1f).apply {
                setMargins(6.dp(this@MainActivity), 6.dp(this@MainActivity), 6.dp(this@MainActivity), 0)
            }
        }
        leftPane = Pane(this, "左").apply {
            layoutParams = LinearLayout.LayoutParams(0, MP, ratio)
            onPick = { pick(LEFT) }
            onOpen = { launchLeft() }
            onClear = { setSide(LEFT, null) }
        }
        rightPane = Pane(this, "右").apply {
            layoutParams = LinearLayout.LayoutParams(0, MP, 1f - ratio)
            onPick = { pick(RIGHT) }
            onOpen = { launchRight() }
            onClear = { setSide(RIGHT, null) }
        }
        divider = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(16.dp(this@MainActivity), MP)
            addView(View(this@MainActivity).apply {
                layoutParams = FrameLayout.LayoutParams(4.dp(this@MainActivity), 72.dp(this@MainActivity), Gravity.CENTER)
                background = roundedBg(0x66FFFFFF, 2)
            })
            setOnTouchListener(dividerTouch())
        }
        paneRow.addView(leftPane)
        paneRow.addView(divider)
        paneRow.addView(rightPane)

        footer = TextView(this).apply {
            text = "拖动中间分隔条调整比例 · 松手自动重排"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTextColor(C_TEXT_FAINT)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(MP, WC).apply {
                topMargin = 6.dp(this@MainActivity)
                bottomMargin = 6.dp(this@MainActivity)
            }
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("强制分屏状态")
                    .setMessage(
                        if (ForceSplit.isForced(this@MainActivity)) {
                            "已开启系统级强制可调整大小，应用会被强制放进左右两半。\n\n若某个应用仍然独占全屏，说明它自身写死了全屏布局。"
                        } else {
                            ForceSplit.adbSteps
                        }
                    )
                    .setPositiveButton("知道了", null)
                    .show()
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C_BG0)
            addView(paneRow)
            addView(footer)
        }
        setContentView(root)

        // 有权限就静默把强制开关写进去
        if (ForceSplit.hasPermission(this) && !ForceSplit.isForced(this)) {
            ForceSplit.enable(this)
        }

        refreshPanes()
        refreshFooter()
        loadApps { }
    }

    override fun onResume() {
        super.onResume()
        refreshFooter()
    }

    /* ---------------- 分隔条拖动 ---------------- */
    private fun dividerTouch(): View.OnTouchListener = View.OnTouchListener { view, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                view.parent.requestDisallowInterceptTouchEvent(true)
                paneRow.getLocationOnScreen(rowLocation)
                true
            }
            MotionEvent.ACTION_MOVE -> {
                val w = paneRow.width.toFloat()
                if (w > 0f) {
                    val r = ((e.rawX - rowLocation[0]) / w).coerceIn(0.2f, 0.8f)
                    applyRatio(r)
                }
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                view.parent.requestDisallowInterceptTouchEvent(false)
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
        refreshFooter()
    }

    /** 松手后按新比例把两个应用重新摆好 */
    private fun relayoutIfLaunched() {
        val l = leftPkg
        val r = rightPkg
        if (l == null || r == null || !launchedLeft || !launchedRight) return
        handler.postDelayed({
            paneRow.post {
                val leftBounds = boundsOf(leftPane)
                val rightBounds = boundsOf(rightPane)
                AppLauncher.startBoth(this, l, leftBounds, r, rightBounds) { ok ->
                    if (!ok) toast("重排未完全成功，设备可能限制了窗口大小")
                }
            }
        }, 120)
    }

    private fun boundsOf(view: View): Rect {
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        return Rect(loc[0], loc[1], loc[0] + view.width, loc[1] + view.height)
    }

    /* ---------------- 启动 ---------------- */
    private fun launchLeft() {
        val pkg = leftPkg ?: return
        val ok = AppLauncher.launchInBounds(this, pkg, boundsOf(leftPane))
        launchedLeft = ok
        if (!ok) toast("左侧应用启动失败")
        refreshPanes()
    }

    private fun launchRight() {
        val pkg = rightPkg ?: return
        val ok = AppLauncher.launchInBounds(this, pkg, boundsOf(rightPane))
        launchedRight = ok
        if (!ok) toast("右侧应用启动失败")
        refreshPanes()
    }

    /* ---------------- 卡片/面板状态 ---------------- */
    private fun refreshPanes() {
        leftPane.bind(leftPkg, launchedLeft)
        rightPane.bind(rightPkg, launchedRight)
    }

    private fun refreshFooter() {
        val p = (ratio * 100).toInt()
        val base = "左 $p% / 右 ${100 - p}% · 拖动分隔条松手自动重排"
        footer.text = if (ForceSplit.isForced(this)) base else "$base\n强制分屏未开启，点此查看 ADB 授权"
        footer.setTextColor(if (ForceSplit.isForced(this)) C_TEXT_FAINT else C_WARN)
    }

    private fun setSide(side: Int, pkg: String?) {
        if (side == LEFT) {
            leftPkg = pkg
            launchedLeft = false
        } else {
            rightPkg = pkg
            launchedRight = false
        }
        getSharedPreferences("split", MODE_PRIVATE).edit()
            .putString(if (side == LEFT) "left" else "right", pkg)
            .apply()
        refreshPanes()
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
                if (side == LEFT) launchLeft() else launchRight()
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

    private fun row(icon: Drawable?, title: String, subtitle: String?, onClick: () -> Unit): View =
        LinearLayout(this).apply {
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

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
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

    /* ---------------- 单栏面板 ---------------- */
    private class Pane(context: Context, private val caption: String) : LinearLayout(context) {

        var onPick: (() -> Unit)? = null
        var onOpen: (() -> Unit)? = null
        var onClear: (() -> Unit)? = null

        private val iconView = ImageView(context)
        private val nameView: TextView
        private val headName: TextView
        private val body: FrameLayout
        private val emptyView: LinearLayout

        init {
            orientation = VERTICAL
            background = roundedBg(C_PANEL, 12, 1, C_STROKE)

            headName = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(C_TEXT)
                setTypeface(typeface, Typeface.BOLD)
                setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LayoutParams(0, WC, 1f)
            }

            val head = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                pad(context, 10, 5, 8, 5)
                setOnLongClickListener {
                    onClear?.invoke()
                    true
                }
            }
            head.addView(TextView(context).apply {
                text = caption
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
                setTextColor(C_ACCENT)
                pad(context, 0, 0, 6, 0)
            })
            head.addView(headName)
            head.addView(TextView(context).apply {
                text = "换"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(C_TEXT_DIM)
                gravity = Gravity.CENTER
                pad(context, 8, 4, 8, 4)
                background = roundedBg(0x14FFFFFF, 8)
                setOnClickListener { onPick?.invoke() }
            })
            addView(head)
            addView(View(context).apply {
                layoutParams = LayoutParams(MP, 1.dp(context))
                setBackgroundColor(C_STROKE)
            })

            body = FrameLayout(context).apply {
                layoutParams = LayoutParams(MP, 0, 1f)
            }
            addView(body)

            nameView = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(C_TEXT)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END
            }

            emptyView = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(MP, MP)
                isClickable = true
                setOnClickListener { onPick?.invoke() }
                addView(TextView(context).apply {
                    text = "点击选择应用"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(C_TEXT_DIM)
                    gravity = Gravity.CENTER
                })
            }
            body.addView(emptyView)
        }

        fun bind(pkg: String?, launched: Boolean) {
            body.removeAllViews()
            if (pkg == null) {
                headName.text = "未选择"
                body.addView(emptyView)
                return
            }
            val app = InstalledApps.resolve(context, pkg)
            headName.text = app?.label ?: pkg
            if (launched) {
                body.addView(LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(MP, MP)
                    isClickable = true
                    setOnClickListener { onOpen?.invoke() }
                    addView(TextView(context).apply {
                        text = "已在此区域打开"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                        setTextColor(C_OK)
                        gravity = Gravity.CENTER
                    })
                    addView(TextView(context).apply {
                        text = "点此重新打开 · 左上「换」可替换"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                        setTextColor(C_TEXT_FAINT)
                        gravity = Gravity.CENTER
                        layoutParams = LayoutParams(WC, WC).apply { topMargin = 4.dp(context) }
                    })
                })
            } else {
                body.addView(LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(MP, MP)
                    isClickable = true
                    setOnClickListener { onOpen?.invoke() }
                    addView(ImageView(context).apply {
                        setImageDrawable(app?.icon)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        layoutParams = LayoutParams(52.dp(context), 52.dp(context))
                    })
                    addView(nameView.apply { text = app?.label ?: pkg })
                    addView(TextView(context).apply {
                        text = "点击打开到这个区域"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                        setTextColor(C_TEXT_FAINT)
                        gravity = Gravity.CENTER
                        layoutParams = LayoutParams(WC, WC).apply { topMargin = 4.dp(context) }
                    })
                })
            }
        }
    }

    private companion object {
        const val LEFT = 0
        const val RIGHT = 1
    }
}
