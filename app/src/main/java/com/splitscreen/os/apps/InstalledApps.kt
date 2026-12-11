package com.splitscreen.os.apps

import android.content.Context
import android.content.Intent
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

    /** 该包是否可以直接启动 */
    fun launchIntent(context: Context, packageName: String): Intent? {
        val pm: PackageManager = context.packageManager
        val intent = pm.getLaunchIntentForPackage(packageName) ?: return null
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return intent
    }
}
