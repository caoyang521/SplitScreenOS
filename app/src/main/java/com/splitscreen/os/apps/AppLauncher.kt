package com.splitscreen.os.apps

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper

/**
 * 进入分屏：
 * 1) 先把左侧应用全屏启动；
 * 2) 再用 FLAG_ACTIVITY_LAUNCH_ADJACENT + SPLIT_SCREEN_SECONDARY 启动右侧，
 *    由系统把两个应用并排铺满，分隔条是系统的，可直接拖动改比例。
 *
 * 备用：自由窗口模式（长按按钮触发），按精确半屏坐标启动。
 */
object AppLauncher {

    private const val WM_SPLIT_PRIMARY = 3
    private const val WM_SPLIT_SECONDARY = 4
    private const val WM_FREEFORM = 5

    fun startSystemSplit(ctx: Context, left: String, right: String, onDone: (String) -> Unit) {
        val leftIntent = InstalledApps.launchIntent(ctx, left)
            ?: return onDone("左侧应用无法启动")
        val rightIntent = InstalledApps.launchIntent(ctx, right)
            ?: return onDone("右侧应用无法启动")

        leftIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val primary = ActivityOptions.makeBasic()
        trySetWindowingMode(primary, WM_SPLIT_PRIMARY)
        val leftOk = try {
            ctx.startActivity(leftIntent, primary.toBundle())
            true
        } catch (_: Throwable) {
            try {
                ctx.startActivity(leftIntent)
                true
            } catch (_: Throwable) {
                false
            }
        }
        if (!leftOk) return onDone("左侧应用启动失败")

        Handler(Looper.getMainLooper()).postDelayed({
            rightIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            rightIntent.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
            val secondary = ActivityOptions.makeBasic()
            trySetWindowingMode(secondary, WM_SPLIT_SECONDARY)
            try {
                ctx.startActivity(rightIntent, secondary.toBundle())
                onDone("已进入系统分屏，拖动中间分隔条可改比例")
            } catch (_: Throwable) {
                try {
                    ctx.startActivity(rightIntent)
                    onDone("右侧已全屏打开；可长按按钮改用自由窗口模式")
                } catch (_: Throwable) {
                    onDone("右侧应用启动失败")
                }
            }
        }, 900)
    }

    /** 备用：两个自由窗口按半屏坐标铺满，比例固定 50% */
    fun startFreeformPair(ctx: Context, left: String, right: String, onDone: (String) -> Unit) {
        val b = screenBounds(ctx)
        val mid = b.width() / 2
        val l = Rect(b.left, b.top, b.left + mid, b.bottom)
        val r = Rect(b.left + mid, b.top, b.right, b.bottom)
        val okLeft = launchFreeform(ctx, left, l)
        Handler(Looper.getMainLooper()).postDelayed({
            val okRight = launchFreeform(ctx, right, r)
            onDone(if (okLeft && okRight) "已按左右各半启动（自由窗口）" else "自由窗口启动不完整")
        }, 650)
    }

    private fun launchFreeform(ctx: Context, pkg: String, bounds: Rect): Boolean {
        val intent = InstalledApps.launchIntent(ctx, pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val options = ActivityOptions.makeBasic()
        try {
            options.setLaunchBounds(bounds)
        } catch (_: Throwable) {
        }
        trySetWindowingMode(options, WM_FREEFORM)
        return try {
            ctx.startActivity(intent, options.toBundle())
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

    private fun trySetWindowingMode(options: ActivityOptions, mode: Int) {
        try {
            ActivityOptions::class.java
                .getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                .invoke(options, mode)
        } catch (_: Throwable) {
        }
    }

    fun screenBounds(ctx: Context): Rect {
        @Suppress("DEPRECATION")
        val dm = android.util.DisplayMetrics().also {
            (ctx.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager)
                .defaultDisplay.getRealMetrics(it)
        }
        return Rect(0, 0, dm.widthPixels, dm.heightPixels)
    }

    fun capability(activity: android.app.Activity): String {
        val pm = activity.packageManager
        val freeform = pm.hasSystemFeature("android.software.freeform_window_management")
        return "Android ${android.os.Build.VERSION.RELEASE} · " + (if (freeform) "自由窗口 支持" else "自由窗口 不支持")
    }
}
