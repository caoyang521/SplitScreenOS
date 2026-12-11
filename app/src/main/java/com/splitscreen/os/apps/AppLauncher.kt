package com.splitscreen.os.apps

import android.app.Activity
import android.app.ActivityOptions
import android.graphics.Rect
import android.os.Build

/**
 * 启动设备上已安装的应用。
 * 优先请求「自由窗口 + 指定边界」，让应用浮在分屏窗口区域内；
 * 设备不支持时自动退化为全屏启动。
 */
object AppLauncher {

    const val RESULT_FREEFORM = 1
    const val RESULT_FULLSCREEN = 2
    const val RESULT_FAILED = 0

    private const val WINDOWING_MODE_FREEFORM = 5

    fun launch(activity: Activity, packageName: String, bounds: Rect?): Int {
        val intent = InstalledApps.launchIntent(activity, packageName)
            ?: return RESULT_FAILED

        if (bounds != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                val options = ActivityOptions.makeBasic()
                options.setLaunchBounds(bounds)
                // setLaunchWindowingMode 在不同版本可见性不同，走反射兼容
                try {
                    ActivityOptions::class.java
                        .getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                        .invoke(options, WINDOWING_MODE_FREEFORM)
                } catch (_: Throwable) {
                }
                activity.startActivity(intent, options.toBundle())
                return RESULT_FREEFORM
            } catch (_: Throwable) {
                // 落到全屏
            }
        }

        return try {
            activity.startActivity(intent)
            RESULT_FULLSCREEN
        } catch (_: Throwable) {
            RESULT_FAILED
        }
    }
}
