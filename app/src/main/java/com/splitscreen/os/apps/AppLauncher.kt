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
 * 强制把三个应用横向并排铺满屏幕：先正常启动，再用本地 ADB 执行
 * `am stack resize <stackId> <bounds>` 把各自的任务栈强制改到三分之一屏。
 *
 * am stack resize 是系统级命令，走 ActivityManager/WindowManager，不看应用是否声明
 * 可调整大小，因此在不支持并排的原厂车机上也能强制把任意 App 摆成左右分屏。
 * 三窗口只是把两条分隔线之间的两段也各占一份，底层命令完全一样。
 */
object AppLauncher {

    private const val ADB_HOST = "127.0.0.1"
    private const val ADB_PORT = 5555
    private const val ADB_TIMEOUT = 3500
    private const val GAP_PX = 8 // 相邻窗口之间留的缝，避免贴边触控冲突

    /** 分隔线距屏幕边缘 / 两条分隔线之间的最小距离，保证每个窗口至少这么宽 */
    private fun minEdge(screenW: Int) = screenW / 8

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

    /** 默认两条分隔线的位置：三等分 */
    fun defaultDividers(ctx: Context): Pair<Int, Int> {
        val w = screenRect(ctx).width()
        return w / 3 to w * 2 / 3
    }

    /**
     * 启动左中右三个应用，随后用 ADB 把它们的任务栈 resize 到三段屏幕。
     */
    fun startTriple(
        ctx: Context,
        left: String,
        center: String,
        right: String,
        x1: Int,
        x2: Int,
        onDone: (String) -> Unit
    ) {
        val rect = screenRect(ctx)
        val (a, b) = clampDividers(rect.width(), x1, x2)
        launchApp(ctx, left, boundsAt(rect, a, b, 0))
        Handler(Looper.getMainLooper()).postDelayed({
            launchApp(ctx, center, boundsAt(rect, a, b, 1))
        }, 600)
        Handler(Looper.getMainLooper()).postDelayed({
            launchApp(ctx, right, boundsAt(rect, a, b, 2))
        }, 1200)
        Handler(Looper.getMainLooper()).postDelayed({
            val ok = resizeTriple(ctx, left, center, right, a, b)
            onDone(
                if (ok) "已按左中右三段铺开，拖中间两条细线可调比例"
                else "窗口没并排成功，请确认执行过 adb tcpip 5555"
            )
        }, 2400)
    }

    /** 分隔线拖动：按新位置实时 resize 三个任务栈（不重启应用） */
    fun resizeTriple(
        ctx: Context,
        left: String,
        center: String,
        right: String,
        x1: Int,
        x2: Int
    ): Boolean {
        val rect = screenRect(ctx)
        val (a, b) = clampDividers(rect.width(), x1, x2)
        val ids = listOf(findTaskId(ctx, left), findTaskId(ctx, center), findTaskId(ctx, right))
        var ok = false
        for (i in 0..2) {
            val id = ids[i] ?: continue
            val r = boundsAt(rect, a, b, i)
            ok = resizeOne(ctx, id, r.left, r.top, r.right, r.bottom) || ok
        }
        return ok
    }

    /** 退出：把三个任务栈还原成全屏，并清掉沉浸策略 */
    fun restoreTriple(ctx: Context, left: String, center: String, right: String) {
        val rect = screenRect(ctx)
        listOf(left, center, right).forEach { pkg ->
            findTaskId(ctx, pkg)?.let { resizeOne(ctx, it, 0, 0, rect.right, rect.height()) }
        }
        runAdb("settings delete global policy_control 2>/dev/null; echo ok")
    }

    /** 对这三个应用隐藏状态栏/导航栏（沉浸），回桌面自动恢复 */
    fun applyImmersive(ctx: Context, pkgs: List<String>) {
        val clean = pkgs.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return
        runAdb("settings put global policy_control immersive.full=${clean.joinToString(",")}; echo ok")
    }

    fun clearImmersive(ctx: Context) {
        runAdb("settings delete global policy_control 2>/dev/null; echo ok")
    }

    /** 第 index（0=左 1=中 2=右）个窗口该占的位置 */
    fun boundsFor(ctx: Context, x1: Int, x2: Int, index: Int): Rect {
        val rect = screenRect(ctx)
        val (a, b) = clampDividers(rect.width(), x1, x2)
        return boundsAt(rect, a, b, index)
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

    /* ---------------- 几何 ---------------- */

    /** 把两条分隔线夹到合法范围：每条距边缘 ≥ minEdge，两条之间 ≥ minEdge */
    private fun clampDividers(screenW: Int, x1: Int, x2: Int): Pair<Int, Int> {
        val m = minEdge(screenW)
        var a = x1
        var b = x2
        if (a > b) { val t = a; a = b; b = t }
        a = a.coerceIn(m, screenW - 2 * m)
        b = b.coerceIn(a + m, screenW - m)
        a = a.coerceIn(m, b - m)
        return a to b
    }

    /** 第 index 段窗口的 bounds（x1/x2 已是夹过的值） */
    private fun boundsAt(rect: Rect, x1: Int, x2: Int, index: Int): Rect {
        val g = GAP_PX / 2
        val h = rect.height()
        return when (index) {
            0 -> Rect(0, 0, x1 - g, h)
            1 -> Rect(x1 + g, 0, x2 - g, h)
            else -> Rect(x2 + g, 0, rect.right, h)
        }
    }

    /** 拖动时只检查单条分隔线的合法范围（另一条不动） */
    fun clampOne(screenW: Int, which: Int, x1: Int, x2: Int, value: Int): Int {
        val m = minEdge(screenW)
        return if (which == 0) value.coerceIn(m, x2 - m)
        else value.coerceIn(x1 + m, screenW - m)
    }

    /** 一次性把两条分隔线都夹到合法范围（启动/恢复时用） */
    fun clampDividersForService(screenW: Int, x1: Int, x2: Int): Pair<Int, Int> =
        clampDividers(screenW, x1, x2)

    /* ---------------- ADB 底层 ---------------- */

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
