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
 * 悬浮层（三窗口）：
 * - 两条极细、近乎透明的分隔线，拖动时用 ADB 实时改三个任务栈 bounds；
 * - 每个窗口右上角一个透明按钮，点开后可切换应用 / 全屏显示 / 退出分屏。
 * 按 HOME 或长按分隔线 → 还原全屏与状态栏策略并退出。
 */
class SplitOverlayService : Service() {

    private lateinit var wm: WindowManager
    private val ui = Handler(Looper.getMainLooper())

    private val strips = arrayOfNulls<DividerStrip>(2)
    private val buttons = arrayOfNulls<TextView>(3)
    private var scrim: View? = null
    private var panel: LinearLayout? = null

    private val pkgs = arrayOfNulls<String>(3) // left / center / right
    private var dividerX1 = 0
    private var dividerX2 = 0
    private var screenW = 0

    /** 当前被单独全屏显示的应用，null 表示正常并排 */
    private var fullscreenPkg: String? = null

    private val downRawX = FloatArray(2)
    private val downX = IntArray(2)
    private val moved = BooleanArray(2)
    private var resizePending = false

    private val longPress = arrayOfNulls<Runnable>(2)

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
        pkgs[0] = prefs.getString("left", null)
        pkgs[1] = prefs.getString("center", null)
        pkgs[2] = prefs.getString("right", null)
        val rect = AppLauncher.screenRect(this)
        screenW = rect.width()
        val (def1, def2) = AppLauncher.defaultDividers(this)
        dividerX1 = prefs.getInt("dividerX1", def1)
        dividerX2 = prefs.getInt("dividerX2", def2)
        val (a, b) = AppLauncher.clampDividersForService(screenW, dividerX1, dividerX2)
        dividerX1 = a
        dividerX2 = b

        if (strips[0] == null) {
            wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            addStrips()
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

    private fun addStrips() {
        val width = 20.dp(this)
        for (i in 0..1) {
            longPress[i] = Runnable { if (!moved[i]) exit() }
            val view = DividerStrip(this)
            val which = i
            view.setOnTouchListener { _, event -> onTouch(which, event) }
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
                x = (if (i == 0) dividerX1 else dividerX2) - width / 2
                y = 0
            }
            try {
                wm.addView(view, params)
                strips[i] = view
            } catch (_: Throwable) {
            }
        }
    }

    private fun addButtons() {
        for (i in 0..2) buttons[i] = makeButton(i)
    }

    private fun makeButton(index: Int): TextView {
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
            x = buttonX(index, size)
            y = 0
        }
        button.setOnClickListener { showMenu(index) }
        try {
            wm.addView(button, params)
        } catch (_: Throwable) {
        }
        return button
    }

    /** 第 index 个窗口的右上角按钮 x 坐标 */
    private fun buttonX(index: Int, size: Int): Int {
        val margin = 10.dp(this)
        return when (index) {
            0 -> dividerX1 - margin - size
            1 -> dividerX2 - margin - size
            else -> screenW - margin - size
        }
    }

    /** 分隔线位置变化后，同步两条线与三个按钮的位置 */
    private fun layoutAll() {
        val size = 40.dp(this)
        val margin = 10.dp(this)
        val stripVisible = fullscreenPkg == null

        for (i in 0..1) {
            strips[i]?.let { v ->
                val p = v.layoutParams as? WindowManager.LayoutParams ?: return@let
                p.x = (if (i == 0) dividerX1 else dividerX2) - p.width / 2
                v.visibility = if (stripVisible) View.VISIBLE else View.GONE
                try {
                    wm.updateViewLayout(v, p)
                } catch (_: Throwable) {
                }
            }
        }
        for (i in 0..2) {
            buttons[i]?.let { b ->
                val p = b.layoutParams as? WindowManager.LayoutParams ?: return@let
                p.x = buttonX(i, size)
                p.y = margin
                try {
                    wm.updateViewLayout(b, p)
                } catch (_: Throwable) {
                }
            }
        }
    }

    /* ---------------- 分隔线拖动 ---------------- */

    private fun onTouch(which: Int, event: MotionEvent): Boolean {
        val strip = strips[which] ?: return false
        val params = strip.layoutParams as? WindowManager.LayoutParams ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dismissMenu()
                downRawX[which] = event.rawX
                downX[which] = params.x
                moved[which] = false
                ui.removeCallbacks(longPress[which]!!)
                ui.postDelayed(longPress[which]!!!!, 800)
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX[which]
                if (!moved[which] && abs(dx) > 6) {
                    moved[which] = true
                    ui.removeCallbacks(longPress[which]!!)
                }
                if (moved[which]) {
                    val half = strip.width / 2
                    val rawCenter = downX[which] + dx.toInt() + half
                    val center = AppLauncher.clampOne(screenW, which, dividerX1, dividerX2, rawCenter)
                    params.x = center - half
                    try {
                        wm.updateViewLayout(strip, params)
                    } catch (_: Throwable) {
                    }
                    if (which == 0) dividerX1 = center else dividerX2 = center
                    scheduleLiveResize()
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                ui.removeCallbacks(longPress[which]!!)
                if (moved[which]) {
                    getSharedPreferences("split", MODE_PRIVATE).edit()
                        .putInt("dividerX1", dividerX1)
                        .putInt("dividerX2", dividerX2)
                        .apply()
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
        val l = pkgs[0] ?: return
        val c = pkgs[1] ?: return
        val r = pkgs[2] ?: return
        val x1 = dividerX1
        val x2 = dividerX2
        Thread { AppLauncher.resizeTriple(this, l, c, r, x1, x2) }.start()
    }

    /* ---------------- 右上角按钮菜单 ---------------- */

    private fun showMenu(index: Int) {
        dismissMenu()
        val pkg = pkgs[index] ?: return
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
            addView(menuItem("切换应用") { switchApp(index) })
            addView(menuItem(if (isFull) "恢复并排" else "全屏显示") { toggleFullscreen(index) })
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
        val anchorX = buttonX(index, size)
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

    private fun switchApp(index: Int) {
        try {
            startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("pickSide", index)
            })
        } catch (_: Throwable) {
        }
    }

    private fun toggleFullscreen(index: Int) {
        val pkg = pkgs[index] ?: return
        val l = pkgs[0] ?: return
        val c = pkgs[1] ?: return
        val r = pkgs[2] ?: return
        if (fullscreenPkg == pkg) {
            fullscreenPkg = null
            Thread { AppLauncher.resizeTriple(this, l, c, r, dividerX1, dividerX2) }.start()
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
        for (i in 0..1) ui.removeCallbacks(longPress[i]!!)
        dismissMenu()
        val l = pkgs[0]
        val c = pkgs[1]
        val r = pkgs[2]
        Thread {
            if (l != null && c != null && r != null) AppLauncher.restoreTriple(this, l, c, r)
            else AppLauncher.clearImmersive(this)
        }.start()
        stopSelf()
    }

    override fun onDestroy() {
        for (i in 0..1) ui.removeCallbacks(longPress[i]!!)
        dismissMenu()
        try {
            unregisterReceiver(homeReceiver)
        } catch (_: Throwable) {
        }
        fun remove(v: View) {            try {
                wm.removeView(v)
            } catch (_: Throwable) {
            }
        }
        for (i in 0..1) strips[i]?.let { remove(it) }
        for (i in 0..2) buttons[i]?.let { remove(it) }
        for (i in 0..1) strips[i] = null
        for (i in 0..2) buttons[i] = null
        super.onDestroy()
    }
}
