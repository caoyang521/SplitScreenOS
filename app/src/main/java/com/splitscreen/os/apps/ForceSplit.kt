package com.splitscreen.os.apps

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * 强制分屏开关：车机自带分屏通常有应用白名单，只放行声明了可调整大小的应用。
 * 打开 Settings.Global.force_resizable_activities 后，系统会强制把任意应用当作可调整大小，
 * 白名单外的应用也能进入并排分屏。
 *
 * 写入该设置需要 WRITE_SECURE_SETTINGS，只能通过一次 ADB 授权获得。
 */
object ForceSplit {

    const val PERMISSION = "android.permission.WRITE_SECURE_SETTINGS"

    private const val KEY_RESIZABLE = "force_resizable_activities"
    private const val KEY_FREEFORM = "enable_freeform_support"

    /** 是否已通过 ADB 授予写安全设置权限 */
    fun hasPermission(ctx: Context): Boolean = try {
        ctx.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    /** 系统的「强制可调整大小」是否已开启 */
    fun isForced(ctx: Context): Boolean = try {
        Settings.Global.getInt(ctx.contentResolver, KEY_RESIZABLE, 0) == 1
    } catch (_: Throwable) {
        false
    }

    /** 自由窗口是否已开启 */
    fun isFreeformOn(ctx: Context): Boolean = try {
        Settings.Global.getInt(ctx.contentResolver, KEY_FREEFORM, 0) == 1
    } catch (_: Throwable) {
        false
    }

    /**
     * 写入两个开关。
     * @return 面向用户的结果文本
     */
    fun enable(ctx: Context): String {
        if (!hasPermission(ctx)) {
            return "未授权，请先执行 ADB 命令"
        }
        val okResizable = try {
            Settings.Global.putInt(ctx.contentResolver, KEY_RESIZABLE, 1)
            true
        } catch (_: Throwable) {
            false
        }
        try {
            Settings.Global.putInt(ctx.contentResolver, KEY_FREEFORM, 1)
        } catch (_: Throwable) {
        }
        return when {
            !okResizable -> "写入被固件拒绝"
            isForced(ctx) -> "已开启强制分屏"
            else -> "写入未生效，固件可能锁定了该设置"
        }
    }

    val adbSteps: String
        get() = """
            车机自带分屏只放行部分应用，需要打开系统的「强制可调整大小」开关。这个开关只能通过 ADB 写入。

            步骤：
            1. 车机开启开发者选项与 USB（或无线）调试
            2. 电脑连接车机后执行：
               adb shell pm grant com.splitscreen.os android.permission.WRITE_SECURE_SETTINGS
            3. 回到本应用，点「开启强制分屏」

            如果第 2 步无法授权，可直接在电脑执行：
               adb shell settings put global force_resizable_activities 1
               adb shell settings put global enable_freeform_support 1
            执行后重开车机分屏功能即可。

            授权只需一次，重启车机后仍然有效。
        """.trimIndent()
}
