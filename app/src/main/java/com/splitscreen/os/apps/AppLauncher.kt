package com.splitscreen.os.apps

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import com.splitscreen.os.LocalAdb

/**
 * 强制把两个应用并排铺满屏幕：先正常启动，再用本地 ADB 执行
 * `am stack resize <stackId> <bounds>` 把各自的任务栈强制改到半屏。
 *
 * 与旧版（setLaunchBounds + 反射 windowingMode）的区别：
 * am stack resize 是系统级命令，走 ActivityManager/WindowManager，不看应用是否声明
 * 可调整大小，也不依赖 force_resizable_activities / freeform，因此在不支持并排的
 * 原厂车机上也能强制把任意 App 摆成左右半屏。
 */
object AppLauncher {

    private const val ADB_HOST = "127.0.0.1"
    private const val ADB_PORT = 5555
    private const val ADB_TIMEOUT = 3500
    private const val GAP_PX = 8 // 左右窗口之间留的缝，避免贴边触控冲突

    fun screenRect(ctx: Context): Rect {
        @Suppress("DEPRECATION")
        val dm = DisplayMetrics().also {
            (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                .defaultDisplay.getRealMetrics(it)
        }
        return Rect(0, 0, dm.widthPixels, dm.heightPixels)
    }

    fun dp(ctx: Context, value: Int): Int =
        (value * ctx.resources.displayMetrics.density).toInt()

    /** 本地 adbd 是否可达（决定能否走强制 resize 路线） */
    fun isAdbReady(): Boolean {
        var adb: LocalAdb? = null
        return try {
            adb = LocalAdb.connect(ADB_HOST, ADB_PORT, ADB_TIMEOUT)
            true
        } catch (_: Throwable) {
            false
        } finally {
            adb?.close()
        }
    }

    /**
     * 启动左右两个应用，随后用 ADB 把它们的任务栈 resize 到左右半屏。
     */
    fun startPair(
        ctx: Context,
        left: String,
        right: String,
        dividerX: Int,
        onDone: (String) -> Unit
    ) {
        val rect = screenRect(ctx)
        val div = clampDiv(rect.width(), dividerX)
        launchApp(ctx, left, Rect(0, 0, div - GAP_PX / 2, rect.height()))
        Handler(Looper.getMainLooper()).postDelayed({
            launchApp(ctx, right, Rect(div + GAP_PX / 2, 0, rect.right, rect.height()))
        }, 600)
        Handler(Looper.getMainLooper()).postDelayed({
            val ok = resizeStacks(ctx, left, right, div)
            onDone(
                if (ok) "已按左右半屏铺开，拖中间紫条可调比例"
                else "窗口没并排成功，请确认执行过 adb tcpip 5555"
            )
        }, 1700)
    }

    /** 分隔条拖动：按新 dividerX 实时 resize 两个任务栈（不重启应用） */
    fun resizeStacks(ctx: Context, left: String, right: String, dividerX: Int): Boolean {
        val rect = screenRect(ctx)
        val div = clampDiv(rect.width(), dividerX)
        val lm = div - GAP_PX / 2
        val rp = div + GAP_PX / 2
        val lId = findTaskId(ctx, left)
        val rId = findTaskId(ctx, right)
        var ok = false
        if (lId != null) ok = resizeOne(ctx, lId, 0, 0, lm, rect.height()) || ok
        if (rId != null) ok = resizeOne(ctx, rId, rp, 0, rect.right, rect.height()) || ok
        return ok
    }

    /** 退出：把两个任务栈还原成全屏，并清掉沉浸策略 */
    fun restoreStacks(ctx: Context, left: String, right: String) {
        val rect = screenRect(ctx)
        val lId = findTaskId(ctx, left)
        val rId = findTaskId(ctx, right)
        if (lId != null) resizeOne(ctx, lId, 0, 0, rect.right, rect.height())
        if (rId != null) resizeOne(ctx, rId, 0, 0, rect.right, rect.height())
        runAdb("settings delete global policy_control 2>/dev/null; echo ok")
    }

    /** 对这两个应用隐藏状态栏/导航栏（沉浸），回桌面自动恢复 */
    fun applyImmersive(ctx: Context, pkgs: List<String>) {
        val clean = pkgs.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return
        runAdb("settings put global policy_control immersive.full=${clean.joinToString(",")}; echo ok")
    }

    fun clearImmersive(ctx: Context) {
        runAdb("settings delete global policy_control 2>/dev/null; echo ok")
    }

    /** 单个窗口该占的位置（left=true 左半屏，false 右半屏） */
    fun boundsFor(ctx: Context, dividerX: Int, left: Boolean): Rect {
        val rect = screenRect(ctx)
        val div = clampDiv(rect.width(), dividerX)
        return if (left) Rect(0, 0, div - GAP_PX / 2, rect.height())
        else Rect(div + GAP_PX / 2, 0, rect.right, rect.height())
    }

    /** 只启动一个应用到指定 bounds（切换某一侧的应用时用） */
    fun launchSingle(ctx: Context, pkg: String, bounds: Rect) = launchApp(ctx, pkg, bounds)

    /** 把应用拉到前台 */
    fun bringToFront(ctx: Context, pkg: String) {
        val intent = InstalledApps.launchIntent(ctx, pkg) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(intent)
        } catch (_: Throwable) {
        }
    }

    /** 单个应用独占整块屏幕 */
    fun fullscreen(ctx: Context, pkg: String) {
        val rect = screenRect(ctx)
        val id = findTaskId(ctx, pkg) ?: return
        resizeOne(ctx, id, 0, 0, rect.right, rect.height())
    }

    private fun clampDiv(screenW: Int, dividerX: Int): Int =
        dividerX.coerceIn(screenW / 6, screenW * 5 / 6)

    /** 从 dumpsys 里找到该应用所在的 stackId / taskId */
    private fun findTaskId(ctx: Context, pkg: String): String? {
        val safe = pkg.replace("'", "")
        val id = runAdb("dumpsys activity activities | grep '$safe' | grep -o 'StackId=[0-9]*' | head -1 | cut -d= -f2")
        if (!id.isNullOrBlank()) return id
        return runAdb("dumpsys activity activities | grep '$safe' | grep -o 'taskId=[0-9]*' | head -1 | cut -d= -f2")
            ?.takeIf { it.isNotBlank() }
    }

    /** 用 am stack resize（旧）或 am task resize（Android 12+）改一个任务栈的 bounds */
    private fun resizeOne(ctx: Context, id: String, left: Int, top: Int, right: Int, bottom: Int): Boolean {
        val out = runAdb("am stack resize $id $left $top $right $bottom 2>&1; echo RC=\$?")
        if (out != null && !out.contains("not found") && !out.contains("Exception")) {
            if (out.contains("RC=0") || out.isBlank()) return true
        }
        val out2 = runAdb("am task resize $id $left $top $right $bottom 2>&1; echo RC=\$?")
        return out2 != null && (out2.contains("RC=0") || out2.isBlank())
    }

    private fun runAdb(script: String): String? {
        var adb: LocalAdb? = null
        return try {
            adb = LocalAdb.connect(ADB_HOST, ADB_PORT, ADB_TIMEOUT)
            adb.exec(script, 8000).trim()
        } catch (_: Throwable) {
            null
        } finally {
            adb?.close()
        }
    }

    /** 启动应用：带 bounds 提示；真正的定位靠后面的 am stack resize */
    private fun launchApp(ctx: Context, pkg: String, bounds: Rect) {
        val intent = InstalledApps.launchIntent(ctx, pkg) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        val opts = ActivityOptions.makeBasic()
        try {
            opts.setLaunchBounds(bounds)
        } catch (_: Throwable) {
        }
        try {
            ctx.startActivity(intent, opts.toBundle())
        } catch (_: Throwable) {
            try {
                ctx.startActivity(intent)
            } catch (_: Throwable) {
            }
        }
    }
}
