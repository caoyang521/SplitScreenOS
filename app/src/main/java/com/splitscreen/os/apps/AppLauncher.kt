package com.splitscreen.os.apps

import android.app.Activity
import android.app.ActivityOptions
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper

enum class SplitMode { AUTO, SIDE, TOP }

/**
 * 两种进入分屏的方式：
 *
 * AUTO（系统分屏）：先把左侧应用全屏启动，再带 FLAG_ACTIVITY_LAUNCH_ADJACENT +
 * SPLIT_SCREEN_SECONDARY 启动右侧，由系统自己生成两个铺满半屏的任务，
 * 分隔条是系统的，可以直接拖动改大小。
 *
 * SIDE/TOP（自由窗口）：两个应用分别以自由窗口模式按精确半屏坐标启动，
 * 比例可调；若固件保留了窗口装饰，拖窗口边缘就能改大小。
 */
object AppLauncher {

    private const val WM_SPLIT_PRIMARY = 3
    private const val WM_SPLIT_SECONDARY = 4
    private const val WM_FREEFORM = 5

    fun startSplit(
        activity: Activity,
        left: String,
        right: String,
        mode: SplitMode,
        ratio: Float,
        onDone: (String) -> Unit
    ) {
        when (mode) {
            SplitMode.AUTO -> startSystemSplit(activity, left, right, onDone)
            SplitMode.SIDE -> startFreeform(activity, left, right, true, ratio, onDone)
            SplitMode.TOP -> startFreeform(activity, left, right, false, ratio, onDone)
        }
    }

    /* ---------------- 系统分屏 ---------------- */
    private fun startSystemSplit(
        activity: Activity,
        left: String,
        right: String,
        onDone: (String) -> Unit
    ) {
        val leftIntent = InstalledApps.launchIntent(activity, left)
            ?: return onDone("左侧应用无法启动")
        val rightIntent = InstalledApps.launchIntent(activity, right)
            ?: return onDone("右侧应用无法启动")

        leftIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val primaryOptions = ActivityOptions.makeBasic()
        trySetWindowingMode(primaryOptions, WM_SPLIT_PRIMARY)
        val leftLaunched = try {
            activity.startActivity(leftIntent, primaryOptions.toBundle())
            true
        } catch (_: Throwable) {
            try {
                activity.startActivity(leftIntent)
                true
            } catch (_: Throwable) {
                false
            }
        }
        if (!leftLaunched) return onDone("左侧应用启动失败")

        Handler(Looper.getMainLooper()).postDelayed({
            rightIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            rightIntent.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
            val secondaryOptions = ActivityOptions.makeBasic()
            trySetWindowingMode(secondaryOptions, WM_SPLIT_SECONDARY)
            try {
                activity.startActivity(rightIntent, secondaryOptions.toBundle())
                onDone("已请求系统分屏：两个窗口各占一半，拖动中间分隔条可改大小")
            } catch (_: Throwable) {
                try {
                    activity.startActivity(rightIntent)
                    onDone("系统未接受分屏请求，右侧已全屏打开；请切换到「左右」或「上下」再试")
                } catch (_: Throwable) {
                    onDone("右侧应用启动失败")
                }
            }
        }, 900)
    }

    /* ---------------- 自由窗口 ---------------- */
    private fun startFreeform(
        activity: Activity,
        left: String,
        right: String,
        horizontal: Boolean,
        ratio: Float,
        onDone: (String) -> Unit
    ) {
        val leftIntent = InstalledApps.launchIntent(activity, left)
            ?: return onDone("左侧应用无法启动")
        val rightIntent = InstalledApps.launchIntent(activity, right)
            ?: return onDone("右侧应用无法启动")

        val screen = screenRect(activity)
        val first: Rect
        val second: Rect
        if (horizontal) {
            val split = (screen.width() * ratio).toInt()
            first = Rect(screen.left, screen.top, screen.left + split, screen.bottom)
            second = Rect(screen.left + split, screen.top, screen.right, screen.bottom)
        } else {
            val split = (screen.height() * ratio).toInt()
            first = Rect(screen.left, screen.top, screen.right, screen.top + split)
            second = Rect(screen.left, screen.top + split, screen.right, screen.bottom)
        }

        leftIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val leftLaunched = try {
            activity.startActivity(leftIntent, freeformOptions(first))
            true
        } catch (_: Throwable) {
            try {
                activity.startActivity(leftIntent)
                true
            } catch (_: Throwable) {
                false
            }
        }
        if (!leftLaunched) return onDone("左侧应用启动失败")

        Handler(Looper.getMainLooper()).postDelayed({
            rightIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                activity.startActivity(rightIntent, freeformOptions(second))
                val pct = (ratio * 100).toInt()
                val dir = if (horizontal) "左右" else "上下"
                onDone("已按$dir ${pct}% / ${100 - pct}% 铺满启动；若窗口有边框，拖边缘可继续改大小")
            } catch (_: Throwable) {
                try {
                    activity.startActivity(rightIntent)
                    onDone("右侧已全屏打开，固件可能不支持自由窗口")
                } catch (_: Throwable) {
                    onDone("右侧应用启动失败")
                }
            }
        }, 700)
    }

    private fun freeformOptions(bounds: Rect): android.os.Bundle {
        val options = ActivityOptions.makeBasic()
        try {
            options.setLaunchBounds(bounds)
        } catch (_: Throwable) {
        }
        trySetWindowingMode(options, WM_FREEFORM)
        return options.toBundle()
    }

    private fun trySetWindowingMode(options: ActivityOptions, mode: Int) {
        try {
            ActivityOptions::class.java
                .getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                .invoke(options, mode)
        } catch (_: Throwable) {
        }
    }

    private fun screenRect(activity: Activity): Rect {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                return activity.windowManager.currentWindowMetrics.bounds
            } catch (_: Throwable) {
            }
        }
        val dm = activity.resources.displayMetrics
        return Rect(0, 0, dm.widthPixels, dm.heightPixels)
    }

    /** 本机能力自检，用于界面上给出真实提示 */
    fun capability(activity: Activity): String {
        val pm = activity.packageManager
        val freeform = pm.hasSystemFeature("android.software.freeform_window_management")
        val pip = pm.hasSystemFeature("android.software.picture_in_picture")
        val secondary = pm.hasSystemFeature("android.software.activities_on_secondary_displays")
        val parts = mutableListOf<String>()
        parts.add("Android ${Build.VERSION.RELEASE}")
        parts.add(if (freeform) "自由窗口 支持" else "自由窗口 不支持")
        parts.add(if (secondary) "副屏 支持" else "副屏 不支持")
        parts.add(if (pip) "画中画 支持" else "画中画 不支持")
        return parts.joinToString(" · ")
    }
}
