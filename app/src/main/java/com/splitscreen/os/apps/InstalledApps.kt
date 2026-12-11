package com.splitscreen.os.apps

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable

/** 设备上已安装、可从桌面启动的应用 */
data class InstalledApp(
    val packageName: String,
    val activityName: String,
    val label: String,
    val icon: Drawable
) {
    /** 窗口内容标识：app:包名 */
    val spec: String get() = "app:$packageName"
}

object InstalledApps {

    /** 读取所有可启动应用（建议在子线程调用） */
    fun load(context: Context): List<InstalledApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            pm.queryIntentActivities(intent, 0)
        } catch (e: Exception) {
            emptyList()
        }
        val self = context.packageName
        return resolved.asSequence()
            .filter { it.activityInfo != null && it.activityInfo.packageName != self }
            .map { ri ->
                val ai = ri.activityInfo
                InstalledApp(
                    packageName = ai.packageName,
                    activityName = ai.name,
                    label = ai.loadLabel(pm).toString(),
                    icon = ai.loadIcon(pm)
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    /** 按包名补一个 InstalledApp（用于恢复历史窗口内容） */
    fun resolve(context: Context, packageName: String): InstalledApp? {
        val pm = context.packageManager
        val info = try {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, 0)
        } catch (e: Exception) {
            return null
        }
        val label = info.applicationInfo?.loadLabel(pm)?.toString() ?: packageName
        val icon = info.applicationInfo?.loadIcon(pm) ?: pm.defaultActivityIcon
        return InstalledApp(packageName, "", label, icon)
    }

    /**
     * 该应用的启动页是否声明了可调整大小。
     * 车机自带分屏的白名单本质就是这个标志；未声明时不开强制分屏只会被全屏覆盖。
     */
    fun isSplitCapable(context: Context, packageName: String): Boolean {
        val pm = context.packageManager
        val intent = try {
            pm.getLaunchIntentForPackage(packageName)
        } catch (_: Throwable) {
            null
        } ?: return false
        val info = try {
            pm.resolveActivity(intent, 0)
        } catch (_: Throwable) {
            null
        }?.activityInfo ?: return false
        val mode = try {
            ActivityInfo::class.java.getField("resizeMode").getInt(info)
        } catch (_: Throwable) {
            -1
        }
        // 0 = RESIZEABLE, 2 = RESIZEABLE_VIA_SDK_VERSION, 3 = FORCED；
        // 读不到时按「支持」处理，避免误挡用户
        return mode == -1 || mode == 0 || mode == 2 || mode == 3
    }

    /** 该包是否可以直接启动 */
    fun launchIntent(context: Context, packageName: String): Intent? {
        val pm: PackageManager = context.packageManager
        val intent = pm.getLaunchIntentForPackage(packageName) ?: return null
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return intent
    }
}
