package com.splitscreen.os.apps

import android.app.Activity
import android.app.ActivityOptions
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * 把应用放进指定矩形区域：优先自由窗口模式 + 精确 bounds，
 * 失败时退化为普通全屏启动。
 */
object AppLauncher {

    private const val WM_FREEFORM = 5

    /** 启动单个应用到指定区域 */
    fun launchInBounds(activity: Activity, pkg: String, bounds: Rect): Boolean {
        val intent = InstalledApps.launchIntent(activity, pkg) ?: return false
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            activity.startActivity(intent, optionsFor(bounds))
            true
        } catch (_: Throwable) {
            try {
                activity.startActivity(intent)
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    /** 按左右两块区域同时启动两个应用，右侧延后一点等左侧就位 */
    fun startBoth(
        activity: Activity,
        leftPkg: String,
        leftBounds: Rect,
        rightPkg: String,
        rightBounds: Rect,
        onDone: (Boolean) -> Unit
    ) {
        val okLeft = launchInBounds(activity, leftPkg, leftBounds)
        Handler(Looper.getMainLooper()).postDelayed({
            val okRight = launchInBounds(activity, rightPkg, rightBounds)
            onDone(okLeft && okRight)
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

    /** 本机能力自检，用于界面上给出真实提示 */
    fun capability(activity: Activity): String {
        val pm = activity.packageManager
        val freeform = pm.hasSystemFeature("android.software.freeform_window_management")
        return "Android ${Build.VERSION.RELEASE} · " + (if (freeform) "自由窗口 支持" else "自由窗口 不支持")
    }
}
