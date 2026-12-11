package com.splitscreen.os.apps

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper

/**
 * 把应用放进指定矩形区域。
 * 优先「自由窗口 + 精确 bounds」，失败退化为普通启动。
 * 全部以 Context 为入口，方便悬浮窗服务在应用之上重排。
 */
object AppLauncher {

    private const val WM_FREEFORM = 5

    fun launchOne(ctx: Context, pkg: String, bounds: Rect): Boolean {
        val intent = InstalledApps.launchIntent(ctx, pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(intent, optionsFor(bounds))
            true
        } catch (_: Throwable) {
            try {
                ctx.startActivity(intent)
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    /** 左右两个应用同时启动，右侧稍延迟等左侧就位 */
    fun launchPair(
        ctx: Context,
        leftPkg: String,
        leftBounds: Rect,
        rightPkg: String,
        rightBounds: Rect,
        onDone: ((Boolean) -> Unit)? = null
    ) {
        val okLeft = launchOne(ctx, leftPkg, leftBounds)
        Handler(Looper.getMainLooper()).postDelayed({
            val okRight = launchOne(ctx, rightPkg, rightBounds)
            onDone?.invoke(okLeft && okRight)
        }, 650)
    }

    private fun optionsFor(bounds: Rect): android.os.Bundle {
        val options = ActivityOptions.makeBasic()
        try {
            options.setLaunchBounds(bounds)
        } catch (_: Throwable) {
        }
        try {
            ActivityOptions::class.java
                .getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                .invoke(options, WM_FREEFORM)
        } catch (_: Throwable) {
        }
        return options.toBundle()
    }

    fun screenBounds(ctx: Context): Rect {
        @Suppress("DEPRECATION")
        val dm = android.util.DisplayMetrics().also {
            (ctx.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager)
                .defaultDisplay.getRealMetrics(it)
        }
        return Rect(0, 0, dm.widthPixels, dm.heightPixels)
    }

    fun boundsFor(ctx: Context, ratio: Float, left: Boolean): Rect {
        val b = screenBounds(ctx)
        val split = (b.width() * ratio).toInt()
        return if (left) {
            Rect(b.left, b.top, b.left + split, b.bottom)
        } else {
            Rect(b.left + split, b.top, b.right, b.bottom)
        }
    }

    /** 本机能力自检，用于界面上给出真实提示 */
    fun capability(activity: android.app.Activity): String {
        val pm = activity.packageManager
        val freeform = pm.hasSystemFeature("android.software.freeform_window_management")
        return "Android ${android.os.Build.VERSION.RELEASE} · " + (if (freeform) "自由窗口 支持" else "自由窗口 不支持")
    }
}
