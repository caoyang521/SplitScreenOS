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
    private const val KEY_POLICY = "policy_control"
    private const val KEY_ORIGINAL = "policy_original"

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

    /** 当前是否已有沉浸策略 */
    fun isImmersiveForced(ctx: Context): Boolean = try {
        Settings.Global.getString(ctx.contentResolver, KEY_POLICY)?.contains("immersive.full") == true
    } catch (_: Throwable) {
        false
    }

    /**
     * 只对指定应用开启沉浸（隐藏状态栏），回桌面自动恢复。
     * 原策略值会先存下来，退出分屏时还原。
     */
    fun applyImmersiveScoped(ctx: Context, packages: List<String>) {
        if (!hasPermission(ctx)) return
        val clean = packages.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return
        val sp = ctx.getSharedPreferences("split", Context.MODE_PRIVATE)
        if (!sp.contains(KEY_ORIGINAL)) {
            val origin = try {
                Settings.Global.getString(ctx.contentResolver, KEY_POLICY) ?: ""
            } catch (_: Throwable) {
                ""
            }
            sp.edit().putString(KEY_ORIGINAL, origin).apply()
        }
        try {
            Settings.Global.putString(
                ctx.contentResolver,
                KEY_POLICY,
                "immersive.full=" + clean.joinToString(",")
            )
        } catch (_: Throwable) {
        }
    }

    /** 还原到开启分屏前的策略，让桌面和其他应用恢复正常状态栏 */
    fun restoreImmersive(ctx: Context) {
        if (!hasPermission(ctx)) return
        val sp = ctx.getSharedPreferences("split", Context.MODE_PRIVATE)
        val origin = if (sp.contains(KEY_ORIGINAL)) sp.getString(KEY_ORIGINAL, "") ?: "" else ""
        try {
            Settings.Global.putString(ctx.contentResolver, KEY_POLICY, origin)
        } catch (_: Throwable) {
        }
        sp.edit().remove(KEY_ORIGINAL).apply()
    }

    val adbSteps: String
        get() = """
            需要一次性 ADB 授权，之后强制分屏会自动生效。

            步骤：
            1. 车机开启开发者选项与 USB（或无线）调试
            2. 电脑连接车机后执行：
               adb shell pm grant com.splitscreen.os android.permission.WRITE_SECURE_SETTINGS
            3. 回到本应用，点下方「一键开启」

            如果第 2 步无法授权，可直接在电脑执行这两条：
               adb shell settings put global force_resizable_activities 1
               adb shell settings put global enable_freeform_support 1

            全屏只会在分屏的两个应用上生效，回到桌面会自动恢复系统状态栏。
            授权只需一次，重启车机后仍然有效。
        """.trimIndent()
}
