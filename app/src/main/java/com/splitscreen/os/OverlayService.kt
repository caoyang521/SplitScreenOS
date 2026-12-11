package com.splitscreen.os

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import com.splitscreen.os.apps.AppLauncher
import com.splitscreen.os.apps.ForceSplit
import com.splitscreen.os.util.*

/**
 * 悬浮分隔条：画在所有应用之上，拖动后按新比例重新排布左右两个应用。
 * 需要「显示在其他应用上层」权限。
 */
class OverlayService : Service() {

    companion object {
        private const val CHANNEL = "split_overlay"
        private const val NOTIF_ID = 41

        fun start(ctx: Context) {
            val i = Intent(ctx, OverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(i)
            } else {
                ctx.startService(i)
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, OverlayService::class.java))
        }
    }

    private lateinit var wm: WindowManager
    private var bar: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var ratio = 0.5f
    private var screenW = 0
    private var barW = 0
    private var downRawX = 0f
    private var downParamX = 0
    private var moved = false

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val prefs = getSharedPreferences("split", MODE_PRIVATE)
        ratio = prefs.getFloat("ratio", 0.5f).coerceIn(0.15f, 0.85f)
        // 仅在分屏的两个应用上隐藏状态栏，桌面保持原样
        ForceSplit.applyImmersiveScoped(
            this,
            listOfNotNull(prefs.getString("left", null), prefs.getString("right", null))
        )
        screenW = AppLauncher.screenBounds(this).width()
        startForegroundCompat()
        addBar()
    }

    private fun startForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "分屏调节条", NotificationManager.IMPORTANCE_MIN)
                )
            }
            val notif: Notification = Notification.Builder(this, CHANNEL)
                .setContentTitle("分屏调节条运行中")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setOngoing(true)
                .build()
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun addBar() {
        barW = 30.dp(this)
        val container = FrameLayout(this)
        container.addView(
            View(this).apply { setBackgroundColor(0x33FFFFFF) },
            FrameLayout.LayoutParams(2.dp(this), MP, Gravity.CENTER)
        )
        container.addView(
            View(this).apply { background = roundedBg(0xCC00D4AA.toInt(), 8) },
            FrameLayout.LayoutParams(10.dp(this), 64.dp(this), Gravity.CENTER)
        )

        val lp = WindowManager.LayoutParams(
            barW, MP,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenW * ratio).toInt() - barW / 2
            y = 0
        }

        container.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = e.rawX
                    downParamX = lp.x
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && kotlin.math.abs(e.rawX - downRawX) > 4f) moved = true
                    val nx = (downParamX + (e.rawX - downRawX)).toInt().coerceIn(0, screenW - barW)
                    if (nx != lp.x) {
                        lp.x = nx
                        bar?.let { wm.updateViewLayout(it, lp) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moved) {
                        ratio = ((lp.x + barW / 2f) / screenW).coerceIn(0.15f, 0.85f)
                        getSharedPreferences("split", MODE_PRIVATE).edit().putFloat("ratio", ratio).apply()
                        relaunch()
                    } else {
                        openApp()
                    }
                    true
                }
                else -> false
            }
        }
        container.setOnLongClickListener {
            stopSelf()
            true
        }

        wm.addView(container, lp)
        bar = container
        params = lp
    }

    private fun relaunch() {
        val prefs = getSharedPreferences("split", MODE_PRIVATE)
        val l = prefs.getString("left", null) ?: return
        val r = prefs.getString("right", null) ?: return
        AppLauncher.launchPair(
            this, l, AppLauncher.boundsFor(this, ratio, true),
            r, AppLauncher.boundsFor(this, ratio, false)
        )
    }

    private fun openApp() {
        val i = Intent(this, MainActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            startActivity(i)
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        bar?.let {
            try {
                wm.removeView(it)
            } catch (_: Throwable) {
            }
        }
        bar = null
        // 退出分屏，把状态栏还给系统
        ForceSplit.restoreImmersive(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
