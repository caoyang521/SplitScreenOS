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
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.splitscreen.os.apps.AppLauncher
import kotlin.math.abs

/**
 * 悬浮分隔条：画在两个应用之上，拖动实时用 ADB 改两个任务栈的 bounds（不重启应用）。
 * 按 HOME / 长按分隔条 → 还原全屏与状态栏策略并退出。
 */
class SplitOverlayService : Service() {

    private lateinit var wm: WindowManager
    private var strip: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private val bg = Handler(Looper.getMainLooper())

    private var leftPkg: String? = null
    private var rightPkg: String? = null
    private var dividerX = 0
    private var screenW = 0
    private var screenH = 0

    private var startRawX = 0f
    private var startParamsX = 0
    private var moved = false
    private var resizePending = false

    private val homeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_CLOSE_SYSTEM_DIALOGS) {
                val reason = intent.getStringExtra("reason")
                if (reason == "homekey" || reason == "recentapps") {
                    exit()
                }
            }
        }
    }

    private val longPress = Runnable { if (!moved) exit() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = getSharedPreferences("split", MODE_PRIVATE)
        leftPkg = prefs.getString("left", null)
        rightPkg = prefs.getString("right", null)
        val rect = AppLauncher.screenRect(this)
        screenW = rect.width()
        screenH = rect.height()
        dividerX = prefs.getInt("dividerX", screenW / 2).coerceIn(screenW / 6, screenW * 5 / 6)

        if (strip == null) {
            wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            showStrip(dividerX)
        }
        try {
            registerReceiver(homeReceiver, IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS).apply { priority = 1000 })
        } catch (_: Throwable) {
        }
        return START_STICKY
    }

    private fun showStrip(x: Int) {
        val width = AppLauncher.dp(this, 36)
        val view = TextView(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = AppLauncher.dp(this@SplitOverlayService, 6).toFloat()
                setColor(0xCC9C27B0.toInt())
            }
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
            this.x = x - width / 2
            this.y = 0
        }
        try {
            wm.addView(view, params)
            strip = view
        } catch (_: Throwable) {
        }
    }

    private fun onTouch(event: MotionEvent): Boolean {
        val params = strip?.layoutParams as? WindowManager.LayoutParams ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startRawX = event.rawX
                startParamsX = params.x
                moved = false
                handler.removeCallbacks(longPress)
                handler.postDelayed(longPress, 800)
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - startRawX
                if (!moved && abs(dx) > 10) {
                    moved = true
                    handler.removeCallbacks(longPress)
                }
                if (moved) {
                    val half = strip!!.width / 2
                    params.x = (startParamsX + dx.toInt()).coerceIn(screenW / 6 - half, screenW * 5 / 6 - half)
                    try {
                        wm.updateViewLayout(strip, params)
                    } catch (_: Throwable) {
                    }
                    dividerX = params.x + half
                    scheduleLiveResize()
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPress)
                if (moved) {
                    getSharedPreferences("split", MODE_PRIVATE).edit()
                        .putInt("dividerX", dividerX).apply()
                    doResize()
                }
            }
        }
        return true
    }

    /** 拖动中节流 resize（不重启应用，只改 bounds），跟手 */
    private fun scheduleLiveResize() {
        if (resizePending) return
        resizePending = true
        handler.postDelayed({
            resizePending = false
            doResize()
        }, 90)
    }

    private fun doResize() {
        val l = leftPkg ?: return
        val r = rightPkg ?: return
        val x = dividerX
        Thread {
            AppLauncher.resizeStacks(this, l, r, x)
        }.start()
    }

    private fun exit() {
        handler.removeCallbacks(longPress)
        val l = leftPkg
        val r = rightPkg
        Thread {
            if (l != null && r != null) AppLauncher.restoreStacks(this, l, r)
            else AppLauncher.clearImmersive(this)
        }.start()
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(longPress)
        try {
            unregisterReceiver(homeReceiver)
        } catch (_: Throwable) {
        }
        strip?.let {
            try {
                wm.removeView(it)
            } catch (_: Throwable) {
            }
        }
        strip = null
        super.onDestroy()
    }
}
