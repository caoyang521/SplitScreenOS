package com.splitscreen.os.apps

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager

/**
 * 用自由窗口把两个应用各自塞进半屏。
 *
 * 车机没有系统分屏时，LAUNCH_ADJACENT 会被忽略，只能用 freeform + 精确 bounds。
 * 前置条件是系统里两个开关为 1（由 ADB 写入一次）：
 *   force_resizable_activities = 1   让未声明可调整大小的应用也能进窗口
 *   enable_freeform_support = 1      打开自由窗口
 *
 * 顶部偏移 topOffsetDp：自由窗口的标题栏在最上面，把 window 顶边往上推，
 * 让标题栏落到屏幕外，内容就能贴住屏幕顶部。
 */
object AppLauncher {

    private const val WM_FREEFORM = 5
    private const val WM_MULTI_WINDOW = 6

    fun startPair(
        ctx: Context,
        left: String,
        right: String,
        ratio: Float,
        topOffsetDp: Int,
        onDone: (String) -> Unit
    ) {
        val b = screenBounds(ctx)
        val split = (b.width() * ratio).toInt().coerceIn(b.width() / 8, b.width() * 7 / 8)
        val off = dp(ctx, topOffsetDp)
        val lRect = Rect(0, -off, split, b.height())
        val rRect = Rect(split, -off, b.width(), b.height())

        val okLeft = launchFreeform(ctx, left, lRect)
        Handler(Looper.getMainLooper()).postDelayed({
            val okRight = launchFreeform(ctx, right, rRect)
            onDone(
                when {
                    okLeft && okRight -> "已按 ${(ratio * 100).toInt()}% 铺开；拖中间的紫色细条可改比例"
                    okLeft -> "右侧应用没能进入窗口，可能仍不支持多窗口"
                    else -> "启动失败，请检查应用是否可启动"
                }
            )
        }, 700)
    }

    /** 悬浮条拖动后重排：按新比例重新放置两个窗口 */
    fun reflow(ctx: Context, left: String, right: String, ratio: Float, topOffsetDp: Int) {
        val b = screenBounds(ctx)
        val split = (b.width() * ratio).toInt().coerceIn(b.width() / 8, b.width() * 7 / 8)
        val off = dp(ctx, topOffsetDp)
        launchFreeform(ctx, left, Rect(0, -off, split, b.height()))
        launchFreeform(ctx, right, Rect(split, -off, b.width(), b.height()))
    }

    private fun launchFreeform(ctx: Context, pkg: String, bounds: Rect): Boolean {
        val intent = InstalledApps.launchIntent(ctx, pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val options = ActivityOptions.makeBasic()
        try {
            options.setLaunchBounds(bounds)
        } catch (_: Throwable) {
        }
        // 先按自由窗口请求，被拒再退到多窗口
        if (!tryLaunch(ctx, intent, options, WM_FREEFORM)) {
            if (!tryLaunch(ctx, intent, options, WM_MULTI_WINDOW)) {
                return try {
                    ctx.startActivity(intent, options.toBundle())
                    true
                } catch (_: Throwable) {
                    false
                }
            }
        }
        return true
    }

    private fun tryLaunch(
        ctx: Context,
        intent: Intent,
        options: ActivityOptions,
        windowingMode: Int
    ): Boolean = try {
        ActivityOptions::class.java
            .getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
            .invoke(options, windowingMode)
        ctx.startActivity(intent, options.toBundle())
        true
    } catch (_: Throwable) {
        false
    }

    fun screenBounds(ctx: Context): Rect {
        @Suppress("DEPRECATION")
        val dm = DisplayMetrics().also {
            (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                .defaultDisplay.getRealMetrics(it)
        }
        return Rect(0, 0, dm.widthPixels, dm.heightPixels)
    }

    fun dp(ctx: Context, value: Int): Int = (value * ctx.resources.displayMetrics.density).toInt()
}
