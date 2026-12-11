package com.splitscreen.os.util

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

/** dp -> px */
fun Int.dp(ctx: Context): Int = TypedValue.applyDimension(
    TypedValue.COMPLEX_UNIT_DIP, this.toFloat(), ctx.resources.displayMetrics
).toInt()

/** 圆角纯色背景 */
fun roundedBg(color: Int, radiusDp: Int = 14, stroke: Int = 0, strokeColor: Int = 0): GradientDrawable {
    return GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusDp.toFloat()
        setColor(color)
        if (stroke > 0) setStroke(stroke, strokeColor)
    }
}

/** 渐变背景 */
fun gradientBg(colors: IntArray, radiusDp: Int = 14, stroke: Int = 0, strokeColor: Int = 0): GradientDrawable {
    return GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors).apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusDp.toFloat()
        if (stroke > 0) setStroke(stroke, strokeColor)
    }
}

const val C_BG0 = 0xFF07090D.toInt()
const val C_BG2 = 0xFF141A23.toInt()
const val C_PANEL = 0xF2161C26.toInt()
const val C_PANEL2 = 0xFF1E2634.toInt()
const val C_STROKE = 0x1AFFFFFF.toInt()
const val C_STROKE_STRONG = 0x33FFFFFF.toInt()
const val C_TEXT = 0xFFE8EDF5.toInt()
const val C_TEXT_DIM = 0xFF9AA6B8.toInt()
const val C_TEXT_FAINT = 0xFF5F6B7D.toInt()
const val C_ACCENT = 0xFF39D0FF.toInt()
const val C_ACCENT2 = 0xFF7C5CFF.toInt()
const val C_OK = 0xFF3DD68C.toInt()
const val C_WARN = 0xFFFFB547.toInt()
const val C_DANGER = 0xFFFF6B6B.toInt()

/** LinearLayout.LayoutParams 快捷构造（dp） */
fun mlp(ctx: Context, w: Int, h: Int, weight: Float = 0f,
        ml: Int = 0, mt: Int = 0, mr: Int = 0, mb: Int = 0): LinearLayout.LayoutParams {
    return LinearLayout.LayoutParams(px(ctx, w), px(ctx, h), weight).apply {
        setMargins(ml.dp(ctx), mt.dp(ctx), mr.dp(ctx), mb.dp(ctx))
    }
}

/** FrameLayout.LayoutParams 快捷构造（dp） */
fun flp(ctx: Context, w: Int, h: Int, gravity: Int = -1,
        ml: Int = 0, mt: Int = 0, mr: Int = 0, mb: Int = 0): FrameLayout.LayoutParams {
    return FrameLayout.LayoutParams(px(ctx, w), px(ctx, h), gravity).apply {
        setMargins(ml.dp(ctx), mt.dp(ctx), mr.dp(ctx), mb.dp(ctx))
    }
}

/** 负数 dp 视为 MATCH_PARENT(-1)/WRAP_CONTENT(-2) 直传，其余按 dp 换算 */
private fun px(ctx: Context, v: Int): Int = if (v < 0) v else v.dp(ctx)

fun View.pad(ctx: Context, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) {
    setPadding(l.dp(ctx), t.dp(ctx), r.dp(ctx), b.dp(ctx))
}

const val MP = -1 // LayoutParams.MATCH_PARENT
const val WC = -2 // LayoutParams.WRAP_CONTENT
const val T_GRAV_CENTER = android.view.Gravity.CENTER
const val T_GRAV_START = android.view.Gravity.START
const val T_GRAV_END = android.view.Gravity.END
const val T_GRAV_TOP = android.view.Gravity.TOP
const val T_GRAV_BOTTOM = android.view.Gravity.BOTTOM

fun argb(r: Int, g: Int, b: Int): Int = Color.rgb(r, g, b)
