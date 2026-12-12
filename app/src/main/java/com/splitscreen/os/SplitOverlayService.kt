package com.splitscreen.os

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.splitscreen.os.apps.AppLauncher
import com.splitscreen.os.apps.InstalledApps
import com.splitscreen.os.util.dp
import com.splitscreen.os.util.roundedBg
import kotlin.math.abs

/**
 * 悬浮层：
 * - 一条极细、近乎透明的分隔线，拖动时用 ADB 实时改两个任务栈 bounds；
 * - 每个窗口右上角一个透明按钮，点开后可切换应用 / 全屏显示 / 退出分屏。
 * 按 HOME 或长按分隔线 → 还原全屏与状态栏策略并退出。
 */
class SplitOverlayService : Service() {

    private lateinit var wm: WindowManager
    private val ui = Handler(Looper.getMainLooper())

    private var strip: DividerStrip? = null
    private var leftBtn: TextView? = null
    private var rightBtn: TextView? = null
    private var scrim: View? = null
    private var panel: LinearLayout? = null

    private var leftPkg: String? = null
    private var rightPkg: String? = null
    private var dividerX = 0
    private var screenW = 0

    /** 当前被单独全屏显示的应用，null 表示正常并排 */
    private var fullscreenPkg: String? = null

    private var downRawX = 0f
    private var downX = 0
    private var moved = false
    private var resizePending = false

    private val longPress = Runnable { if (!moved) exit() }

    private val homeReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_CLOSE_SYSTEM_DIALOGS) {
                val reason = intent.getStringExtra("reason")
                if (reason == "homekey" || reason == "recentapps") exit()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = getSharedPreferences("split", MODE_PRIVATE)
        leftPkg = prefs.getString("left", null)
        rightPkg = prefs.getString("right", null)
        val rect = AppLauncher.screenRect(this)
        screenW = rect.width()
        dividerX = prefs.getInt("dividerX", screenW / 2).coerceIn(screenW / 6, screenW * 5 / 6)

        if (strip == null) {
            wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            addStrip()
            addButtons()
            try {
                registerReceiver(
                    homeReceiver,
                    IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS).apply { priority = 1000 }
                )
            } catch (_: Throwable) {
            }
        } else {
            layoutAll()
        }
        return START_STICKY
    }

    /* ---------------- 悬浮视图 ---------------- */

    private fun addStrip() {
        val width = 20.dp(this)
        val view = DividerStrip(this).apply {
            setOnTouchListener { _, event -> onTouch(event) }
        }
        val params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dividerX - width / 2
            y = 0
        }
        try {
            wm.addView(view, params)
            strip = view
        } catch (_: Throwable) {
        }
    }

    private fun addButtons() {
        leftBtn = makeButton(SIDE_LEFT)
        rightBtn = makeButton(SIDE_RIGHT)
    }

    private fun makeButton(side: Int): TextView {
        val size = 40.dp(this)
        val button = TextView(this).apply {
            text = "✕"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(0x99FFFFFF.toInt())
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x1FFFFFFF)
            }
        }
        val params = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (side == SIDE_LEFT) dividerX else screenW - size
            y = 0
        }
        button.setOnClickListener { showMenu(side) }
        try {
            wm.addView(button, params)
        } catch (_: Throwable) {
        }
        return button
    }

    /** 分隔条位置变化后，同步按钮位置并控制分隔条可见性 */
    private fun layoutAll() {
        val size = 40.dp(this)
        val margin = 10.dp(this)

        strip?.let { v ->
            val p = v.layoutParams as? WindowManager.LayoutParams
            if (p != null) {
                p.x = dividerX - p.width / 2
                v.visibility = if (fullscreenPkg == null) View.VISIBLE else View.GONE
                try {
                    wm.updateViewLayout(v, p)
                } catch (_: Throwable) {
                }
            }
        }
        leftBtn?.let { b ->
            val p = b.layoutParams as? WindowManager.LayoutParams
            if (p != null) {
                p.x = dividerX - 14.dp(this) - size
                p.y = margin
                try {
                    wm.updateViewLayout(b, p)
                } catch (_: Throwable) {
                }
            }
        }
        rightBtn?.let { b ->
            val p = b.layoutParams as? WindowManager.LayoutParams
            if (p != null) {
                p.x = screenW - margin - size
                p.y = margin
                try {
                    wm.updateViewLayout(b, p)
                } catch (_: Throwable) {
                }
            }
        }
    }

    /* ---------------- 分隔条拖动 ---------------- */

    private fun onTouch(event: MotionEvent): Boolean {
        val params = strip?.layoutParams as? WindowManager.LayoutParams ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dismissMenu()
                downRawX = event.rawX
                downX = params.x
                moved = false
                ui.removeCallbacks(longPress)
                ui.postDelayed(longPress, 800)
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                if (!moved && abs(dx) > 6) {
                    moved = true
                    ui.removeCallbacks(longPress)
                }
                if (moved) {
                    val half = strip!!.width / 2
                    params.x = (downX + dx.toInt()).coerceIn(screenW / 6 - half, screenW * 5 / 6 - half)
                    try {
                        wm.updateViewLayout(strip, params)
                    } catch (_: Throwable) {
                    }
                    dividerX = params.x + half
                    scheduleLiveResize()
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                ui.removeCallbacks(longPress)
                if (moved) {
                    getSharedPreferences("split", MODE_PRIVATE).edit()
                        .putInt("dividerX", dividerX).apply()
                    doResize()
                    layoutAll()
                }
            }
        }
        return true
    }

    private fun scheduleLiveResize() {
        if (resizePending) return
        resizePending = true
        ui.postDelayed({
            resizePending = false
            doResize()
        }, 90)
    }

    private fun doResize() {
        if (fullscreenPkg != null) return
        val l = leftPkg ?: return
        val r = rightPkg ?: return
        val x = dividerX
        Thread { AppLauncher.resizeStacks(this, l, r, x) }.start()
    }

    /* ---------------- 右上角按钮菜单 ---------------- */

    private fun showMenu(side: Int) {
        dismissMenu()
        val pkg = (if (side == SIDE_LEFT) leftPkg else rightPkg) ?: return
        val name = InstalledApps.resolve(this, pkg)?.label ?: pkg
        val isFull = fullscreenPkg == pkg

        val size = 40.dp(this)
        val margin = 10.dp(this)

        val scrimView = View(this).apply {
            setBackgroundColor(0x05000000)
            setOnClickListener { dismissMenu() }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(0xF01A2230.toInt(), 12)
            setPadding(6.dp(this@SplitOverlayService), 6.dp(this@SplitOverlayService), 6.dp(this@SplitOverlayService), 6.dp(this@SplitOverlayService))
            addView(menuTitle(name))
            addView(menuItem("切换应用") { switchApp(side) })
            addView(menuItem(if (isFull) "恢复并排" else "全屏显示") { toggleFullscreen(side) })
            addView(menuItem("退出分屏") { exit() })
        }

        val scrimParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }

        val panelW = 168.dp(this)
        val anchorX = if (side == SIDE_LEFT) dividerX - 14.dp(this) - size else screenW - margin - size
        val panelParams = WindowManager.LayoutParams(
            panelW,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = anchorX.coerceIn(0, screenW - panelW)
            y = margin + size + 6.dp(this@SplitOverlayService)
        }

        try {
            wm.addView(scrimView, scrimParams)
            wm.addView(box, panelParams)
            scrim = scrimView
            panel = box
        } catch (_: Throwable) {
            dismissMenu()
        }
    }

    private fun menuTitle(name: String): TextView = TextView(this).apply {
        text = name
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        setTextColor(0x99AABBCC.toInt())
        setSingleLine()
        gravity = Gravity.CENTER_VERTICAL
        setPadding(14.dp(this@SplitOverlayService), 8.dp(this@SplitOverlayService), 14.dp(this@SplitOverlayService), 8.dp(this@SplitOverlayService))
    }

    private fun menuItem(text: String, action: () -> Unit): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        setTextColor(0xFFE8EDF5.toInt())
        gravity = Gravity.CENTER_VERTICAL
        setPadding(14.dp(this@SplitOverlayService), 11.dp(this@SplitOverlayService), 14.dp(this@SplitOverlayService), 11.dp(this@SplitOverlayService))
        setOnClickListener {
            dismissMenu()
            action()
        }
    }

    private fun dismissMenu() {
        scrim?.let {
            try {
                wm.removeView(it)
            } catch (_: Throwable) {
            }
        }
        panel?.let {
            try {
                wm.removeView(it)
            } catch (_: Throwable) {
            }
        }
        scrim = null
        panel = null
    }

    private fun switchApp(side: Int) {
        try {
            startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("pickSide", side)
            })
        } catch (_: Throwable) {
        }
    }

    private fun toggleFullscreen(side: Int) {
        val pkg = (if (side == SIDE_LEFT) leftPkg else rightPkg) ?: return
        val l = leftPkg ?: return
        val r = rightPkg ?: return
        if (fullscreenPkg == pkg) {
            fullscreenPkg = null
            Thread { AppLauncher.resizeStacks(this, l, r, dividerX) }.start()
        } else {
            fullscreenPkg = pkg
            Thread {
                AppLauncher.bringToFront(this, pkg)
                try {
                    Thread.sleep(450)
                } catch (_: Throwable) {
                }
                AppLauncher.fullscreen(this, pkg)
            }.start()
        }
        layoutAll()
    }

    private fun exit() {
        ui.removeCallbacks(longPress)
        dismissMenu()
        val l = leftPkg
        val r = rightPkg
        Thread {
            if (l != null && r != null) AppLauncher.restoreStacks(this, l, r)
            else AppLauncher.clearImmersive(this)
        }.start()
        stopSelf()
    }

    override fun onDestroy() {
        ui.removeCallbacks(longPress)
        dismissMenu()
        try {
            unregisterReceiver(homeReceiver)
        } catch (_: Throwable) {
        }
        listOfNotNull(strip, leftBtn, rightBtn).forEach {
            try {
                wm.removeView(it)
            } catch (_: Throwable) {
            }
        }
        strip = null
        leftBtn = null
        rightBtn = null
        super.onDestroy()
    }

    private companion object {
        const val SIDE_LEFT = 0
        const val SIDE_RIGHT = 1
    }
}
