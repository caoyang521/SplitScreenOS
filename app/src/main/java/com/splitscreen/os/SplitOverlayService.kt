package com.splitscreen.os

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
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
import com.splitscreen.os.apps.ForceSplit
import kotlin.math.abs

/**
 * 悬浮的分隔条：画在两个应用之上，拖动后按新比例重新摆放两个自由窗口。
 * 轻点不做任何事，长按 800ms 关闭并还原系统状态栏策略。
 */
class SplitOverlayService : Service() {

    private lateinit var wm: WindowManager
    private var strip: View? = null
    private val handler = Handler(Looper.getMainLooper())

    private var leftPkg: String? = null
    private var rightPkg: String? = null
    private var topOffset = 0

    private var startX = 0f
    private var startTouch = 0f
    private var startY = 0f
    private var moved = false

    private val longPress = Runnable {
        if (!moved) stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = getSharedPreferences("split", MODE_PRIVATE)
        leftPkg = prefs.getString("left", null)
        rightPkg = prefs.getString("right", null)
        topOffset = prefs.getInt("topOffset", 0)

        if (strip == null) {
            wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            showStrip((prefs.getFloat("ratio", 0.5f) * screenWidth()).toInt())
        }
        return START_STICKY
    }

    private fun screenWidth(): Int = resources.displayMetrics.widthPixels
    private fun screenHeight(): Int = resources.displayMetrics.heightPixels

    private fun showStrip(x: Int) {
        val width = AppLauncher.dp(this, 7)
        val view = TextView(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = AppLauncher.dp(this@SplitOverlayService, 4).toFloat()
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
            y = 0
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
                startX = event.rawX
                startY = event.rawY
                startTouch = params.x.toFloat()
                moved = false
                handler.postDelayed(longPress, 800)
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - startX
                val dy = event.rawY - startY
                if (!moved && (abs(dx) > 12 || abs(dy) > 12)) {
                    moved = true
                    handler.removeCallbacks(longPress)
                }
                if (moved) {
                    val half = strip!!.width / 2
                    params.x = (startTouch + dx).toInt()
                        .coerceIn(screenWidth() / 8, screenWidth() * 7 / 8 - half)
                    try {
                        wm.updateViewLayout(strip, params)
                    } catch (_: Throwable) {
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPress)
                if (moved) {
                    val ratio = ((params.x + strip!!.width / 2f) / screenWidth())
                        .coerceIn(0.15f, 0.85f)
                    getSharedPreferences("split", MODE_PRIVATE).edit()
                        .putFloat("ratio", ratio).apply()
                    val l = leftPkg
                    val r = rightPkg
                    if (l != null && r != null) {
                        AppLauncher.reflow(this, l, r, ratio, topOffset)
                    }
                }
            }
        }
        return true
    }

    override fun onDestroy() {
        handler.removeCallbacks(longPress)
        strip?.let {
            try {
                wm.removeView(it)
            } catch (_: Throwable) {
            }
        }
        strip = null
        ForceSplit.restoreImmersive(this)
        super.onDestroy()
    }
}
