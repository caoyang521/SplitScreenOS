package com.splitscreen.os.apps

import android.app.Activity
import android.app.ActivityOptions
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * 让两个已安装应用在同一屏幕上并排铺满：
 * 1) 先用指定 bounds 启动左侧应用（支持自由窗口的设备会直接落在左半屏）；
 * 2) 再用 FLAG_ACTIVITY_LAUNCH_ADJACENT 启动右侧应用，让系统把它分到旁边。
 * 设备完全不支持多窗口时，只能退化为先后全屏启动。
 */
object AppLauncher {

    private const val WINDOWING_MODE_FREEFORM = 5

    fun startSplit(activity: Activity, left: String, right: String, onDone: (String) -> Unit) {
        val leftIntent = InstalledApps.launchIntent(activity, left)
            ?: return onDone("左侧应用无法启动")
        val rightIntent = InstalledApps.launchIntent(activity, right)
            ?: return onDone("右侧应用无法启动")

        val dm = activity.resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels
        val leftBounds = Rect(0, 0, w / 2, h)
        val rightBounds = Rect(w / 2, 0, w, h)

        leftIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val leftLaunched = try {
            activity.startActivity(leftIntent, optionsFor(leftBounds))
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

        // 给系统一点时间把左侧应用放进分屏任务，再请求相邻启动
        Handler(Looper.getMainLooper()).postDelayed({
            rightIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            rightIntent.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
            try {
                activity.startActivity(rightIntent, optionsFor(rightBounds))
                onDone("已请求并排分屏")
            } catch (_: Throwable) {
                try {
                    activity.startActivity(rightIntent)
                    onDone("右侧已启动，但系统可能不支持并排")
                } catch (_: Throwable) {
                    onDone("右侧应用启动失败")
                }
            }
        }, 700)
    }

    private fun optionsFor(bounds: Rect): android.os.Bundle {
        val options = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            options.setLaunchBounds(bounds)
        }
        try {
            ActivityOptions::class.java
                .getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                .invoke(options, WINDOWING_MODE_FREEFORM)
        } catch (_: Throwable) {
        }
        return options.toBundle()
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
