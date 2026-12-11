package com.splitscreen.os.apps

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.splitscreen.os.util.*

data class WidgetDef(
    val id: String,
    val name: String,
    val emoji: String,
    val colors: IntArray,
    val create: (Context) -> View
)

/* ---------- 小工具 ---------- */
private fun t(ctx: Context, text: CharSequence, sp: Float = 14f, color: Int = C_TEXT,
             bold: Boolean = false, gravity: Int = Gravity.CENTER): TextView {
    return TextView(ctx).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        this.gravity = gravity
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }
}

private fun lp(ctx: Context, w: Int, h: Int, weight: Float = 0f,
               ml: Int = 0, mt: Int = 0, mr: Int = 0, mb: Int = 0): LinearLayout.LayoutParams =
    mlp(ctx, w, h, weight, ml, mt, mr, mb)

private fun box(ctx: Context, bg: Int, radius: Int = 12, stroke: Int = 1,
                strokeColor: Int = C_STROKE): LinearLayout =
    LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBg(bg, radius, stroke, strokeColor)
    }

/* ---------- 应用共享状态 ---------- */
internal object AppState {
    var musicIdx = 0
    var musicPlaying = true
    val musicTracks = listOf("晴天" to "周杰伦", "起风了" to "买辣椒也用券", "夜曲" to "周杰伦")
    val musicCovers = listOf("☀", "🌬", "🌙")

    var lt = 22; var rt = 23
    var ac = true; var heat = false; var auto = true

    var phoneNum = ""

    var radioCur = 2
    val radioList = listOf(
        "87.9" to "中国国际广播电台",
        "90.5" to "中央人民广播电台",
        "93.4" to "北京音乐广播",
        "97.4" to "北京交通广播",
        "101.8" to "都市之声",
        "103.9" to "北京交通台"
    )

    var autoPark = true; var laneKeep = true; var autoLight = false
    var hud = 80; var vol = 60
}

/* ============================================================
   导航
   ============================================================ */
private fun buildNav(ctx: Context): View {
    val root = FrameLayout(ctx).apply {
        background = roundedBg(0xFF0A0F16.toInt(), 12, 1, C_STROKE)
    }
    root.addView(View(ctx).apply {
        background = gradientBg(intArrayOf(0xFF13202C.toInt(), 0xFF0A0F16.toInt()), 12)
        layoutParams = FrameLayout.LayoutParams(MP, MP)
    })
    root.addView(View(ctx).apply {
        background = gradientBg(intArrayOf(C_ACCENT, C_ACCENT2), 4)
        rotation = -18f; alpha = 0.85f
        layoutParams = flp(ctx, MP, 6, mt = 60)
    })
    val card = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = roundedBg(0xF00A0E14.toInt(), 14, 1, C_STROKE_STRONG)
        pad(ctx, 14, 12, 14, 12)
        layoutParams = flp(ctx, MP, WC, Gravity.BOTTOM, ml = 10, mr = 10, mb = 10)
    }
    card.addView(t(ctx, "⬆", 26f).apply { layoutParams = lp(ctx, WC, WC, mr = 12) })
    val info = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = lp(ctx, 0, WC, 1f)
    }
    info.addView(t(ctx, "沿中环路直行 1.2 km", 15f, bold = true, gravity = Gravity.START))
    info.addView(t(ctx, "前往公司 · 剩余 3 个红绿灯", 11f, C_TEXT_DIM, gravity = Gravity.START))
    card.addView(info)
    val eta = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.END
    }
    eta.addView(t(ctx, "18 分", 20f, C_ACCENT, bold = true, gravity = Gravity.END))
    eta.addView(t(ctx, "12.4 km · 畅通", 10.5f, C_TEXT_DIM, gravity = Gravity.END))
    card.addView(eta)
    root.addView(card)
    return root
}

/* ============================================================
   音乐
   ============================================================ */
private fun buildMusic(ctx: Context): View {
    val holder = FrameLayout(ctx)
    lateinit var refresh: () -> Unit

    fun render() {
        holder.removeAllViews()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            pad(ctx, 14, 14, 14, 8)
        }
        val cover = 168.dp(ctx)
        root.addView(FrameLayout(ctx).apply {
            background = gradientBg(intArrayOf(C_ACCENT2, C_ACCENT, 0xFFFF6B9D.toInt()), 18)
            layoutParams = lp(ctx, cover, cover)
            addView(t(ctx, AppState.musicCovers[AppState.musicIdx], 56f))
        })
        val (title, artist) = AppState.musicTracks[AppState.musicIdx]
        root.addView(t(ctx, title, 17f, bold = true).apply {
            layoutParams = lp(ctx, WC, WC, mt = 14, mb = 2)
        })
        root.addView(t(ctx, artist, 12f, C_TEXT_DIM))

        val progWrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = lp(ctx, MP, WC, mt = 16)
        }
        val bar = FrameLayout(ctx).apply {
            layoutParams = lp(ctx, MP, 4)
            background = roundedBg(0x1FFFFFFF, 2)
        }
        bar.addView(View(ctx).apply {
            background = gradientBg(intArrayOf(C_ACCENT, C_ACCENT2), 2)
            layoutParams = FrameLayout.LayoutParams(38.dp(ctx), MP)
        })
        progWrap.addView(bar)
        val times = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = lp(ctx, MP, WC, mt = 5)
        }
        times.addView(t(ctx, "1:24", 10.5f, C_TEXT_DIM, gravity = Gravity.START).apply {
            layoutParams = lp(ctx, 0, WC, 1f)
        })
        times.addView(t(ctx, "3:42", 10.5f, C_TEXT_DIM, gravity = Gravity.END).apply {
            layoutParams = lp(ctx, 0, WC, 1f)
        })
        progWrap.addView(times)
        root.addView(progWrap)

        val ctrl = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            layoutParams = lp(ctx, MP, WC, mt = 14)
        }
        fun ctrlBtn(sym: String, big: Boolean, action: () -> Unit) {
            val size = (if (big) 54 else 44).dp(ctx)
            ctrl.addView(t(ctx, sym, if (big) 20f else 16f,
                if (big) 0xFF04121A.toInt() else C_TEXT, bold = true).apply {
                background = if (big) gradientBg(intArrayOf(C_ACCENT, C_ACCENT2), 27)
                else roundedBg(0x10FFFFFF, 22)
                layoutParams = lp(ctx, size, size, ml = 10, mr = 10)
                setOnClickListener { action(); refresh() }
            })
        }
        ctrlBtn("⏮", false) {
            AppState.musicIdx = (AppState.musicIdx - 1 + AppState.musicTracks.size) % AppState.musicTracks.size
        }
        ctrlBtn(if (AppState.musicPlaying) "⏸" else "▶", true) {
            AppState.musicPlaying = !AppState.musicPlaying
        }
        ctrlBtn("⏭", false) {
            AppState.musicIdx = (AppState.musicIdx + 1) % AppState.musicTracks.size
        }
        root.addView(ctrl)
        holder.addView(root)
    }
    refresh = { render() }
    render()
    return holder
}

/* ============================================================
   空调
   ============================================================ */
private fun buildClimate(ctx: Context): View {
    val holder = FrameLayout(ctx)
    lateinit var refresh: () -> Unit

    fun render() {
        holder.removeAllViews()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            pad(ctx, 12, 12, 12, 12)
            background = roundedBg(C_PANEL2, 14, 1, C_STROKE)
        }
        val topRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = lp(ctx, MP, 0, 1f)
        }
        fun tempCard(label: String, value: Int, cold: Boolean,
                     onMinus: () -> Unit, onPlus: () -> Unit) {
            val card = box(ctx, 0x08FFFFFF, 14).apply {
                gravity = Gravity.CENTER
                layoutParams = lp(ctx, 0, MP, 1f, mr = 5)
            }
            card.addView(t(ctx, label, 11f, C_TEXT_DIM))
            card.addView(t(ctx, "$value", 30f,
                if (cold) 0xFF6FD4FF.toInt() else 0xFFFF9A6F.toInt(), bold = true).apply {
                layoutParams = lp(ctx, WC, WC, mt = 2, mb = 2)
            })
            val adj = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            }
            adj.addView(t(ctx, "−", 20f, C_TEXT_DIM).apply {
                pad(ctx, 20, 0, 20, 0)
                setOnClickListener { onMinus(); refresh() }
            })
            adj.addView(t(ctx, "+", 20f, C_TEXT_DIM).apply {
                pad(ctx, 20, 0, 20, 0)
                setOnClickListener { onPlus(); refresh() }
            })
            card.addView(adj)
            topRow.addView(card)
        }
        tempCard("主驾", AppState.lt, true,
            { AppState.lt = (AppState.lt - 1).coerceAtLeast(16) },
            { AppState.lt = (AppState.lt + 1).coerceAtMost(32) })
        tempCard("副驾", AppState.rt, false,
            { AppState.rt = (AppState.rt - 1).coerceAtLeast(16) },
            { AppState.rt = (AppState.rt + 1).coerceAtMost(32) })
        root.addView(topRow)

        val botRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = lp(ctx, MP, WC, mt = 10)
        }
        fun ctrlBtn(sym: String, label: String, on: Boolean, action: () -> Unit) {
            val b = box(ctx, if (on) 0x2439D0FF else 0x08FFFFFF, 12, 1,
                if (on) 0x8039D0FF.toInt() else C_STROKE).apply {
                gravity = Gravity.CENTER
                layoutParams = lp(ctx, 0, WC, 1f, mr = 5)
                pad(ctx, 0, 10, 0, 10)
                setOnClickListener { action(); refresh() }
            }
            b.addView(t(ctx, sym, 20f))
            b.addView(t(ctx, label, 11f, C_TEXT_DIM).apply { layoutParams = lp(ctx, WC, WC, mt = 3) })
            botRow.addView(b)
        }
        ctrlBtn("❄", "A/C", AppState.ac) { AppState.ac = !AppState.ac }
        ctrlBtn("🔥", "加热", AppState.heat) { AppState.heat = !AppState.heat }
        ctrlBtn("A", "自动", AppState.auto) { AppState.auto = !AppState.auto }
        ctrlBtn("🌫", "除雾", false) {}
        root.addView(botRow)
        holder.addView(root)
    }
    refresh = { render() }
    render()
    return holder
}

/* ============================================================
   电话
   ============================================================ */
private fun buildPhone(ctx: Context): View {
    val holder = FrameLayout(ctx)
    lateinit var refresh: () -> Unit

    fun render() {
        holder.removeAllViews()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            pad(ctx, 12, 12, 12, 12)
        }
        root.addView(t(ctx, AppState.phoneNum.ifEmpty { " " }, 24f, bold = true).apply {
            background = roundedBg(0x08FFFFFF, 12, 1, C_STROKE)
            gravity = Gravity.CENTER
            letterSpacing = 0.1f
            pad(ctx, 0, 10, 0, 10)
        })
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "✱", "0", "⌫")
        val subs = listOf("", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ", "", "+", "")
        val padWrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = lp(ctx, MP, 0, 1f, mt = 10)
        }
        var i = 0
        while (i < 12) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = lp(ctx, MP, 0, 1f, mb = 6)
            }
            for (c in 0..2) {
                val idx = i + c
                val key = keys[idx]
                val cell = box(ctx, 0x0CFFFFFF, 12).apply {
                    gravity = Gravity.CENTER
                    layoutParams = lp(ctx, 0, MP, 1f, mr = 6)
                    setOnClickListener {
                        when (key) {
                            "⌫" -> AppState.phoneNum = AppState.phoneNum.dropLast(1)
                            "✱" -> AppState.phoneNum += "*"
                            else -> AppState.phoneNum += key
                        }
                        refresh()
                    }
                }
                cell.addView(t(ctx, key, 22f, bold = true))
                if (subs[idx].isNotEmpty()) cell.addView(t(ctx, subs[idx], 9f, C_TEXT_FAINT))
                row.addView(cell)
            }
            padWrap.addView(row)
            i += 3
        }
        root.addView(padWrap)
        root.addView(t(ctx, "📞", 22f, 0xFF04160D.toInt(), bold = true).apply {
            background = roundedBg(C_OK, 28)
            gravity = Gravity.CENTER
            layoutParams = lp(ctx, 56, 56, mt = 6).apply { gravity = Gravity.CENTER_HORIZONTAL }
        })
        holder.addView(root)
    }
    refresh = { render() }
    render()
    return holder
}

/* ============================================================
   电台
   ============================================================ */
private fun buildRadio(ctx: Context): View {
    val holder = FrameLayout(ctx)
    lateinit var refresh: () -> Unit

    fun render() {
        holder.removeAllViews()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            pad(ctx, 12, 12, 12, 12)
        }
        val (freq, name) = AppState.radioList[AppState.radioCur]
        val disp = box(ctx, 0x08FFFFFF, 14).apply {
            gravity = Gravity.CENTER
            pad(ctx, 0, 14, 0, 14)
        }
        disp.addView(t(ctx, "$freq MHz", 32f, C_ACCENT, bold = true))
        disp.addView(t(ctx, "$name · 正在播放", 12f, C_TEXT_DIM).apply {
            layoutParams = lp(ctx, WC, WC, mt = 4)
        })
        root.addView(disp)

        val sv = ScrollView(ctx).apply { layoutParams = lp(ctx, MP, 0, 1f, mt = 10) }
        val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        AppState.radioList.forEachIndexed { idx, pair ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                pad(ctx, 12, 10, 12, 10)
                background = roundedBg(if (idx == AppState.radioCur) 0x2439D0FF else 0x06FFFFFF, 10)
                layoutParams = lp(ctx, MP, WC, mb = 5)
                setOnClickListener { AppState.radioCur = idx; refresh() }
            }
            row.addView(t(ctx, pair.first, 15f, bold = true).apply {
                minWidth = 56.dp(ctx)
                layoutParams = lp(ctx, WC, WC)
            })
            row.addView(t(ctx, pair.second, 12f, C_TEXT_DIM, gravity = Gravity.START).apply {
                layoutParams = lp(ctx, 0, WC, 1f)
            })
            if (idx == AppState.radioCur) row.addView(t(ctx, "▶", 12f, C_ACCENT))
            list.addView(row)
        }
        sv.addView(list)
        root.addView(sv)
        holder.addView(root)
    }
    refresh = { render() }
    render()
    return holder
}

/* ============================================================
   车辆
   ============================================================ */
private fun buildVehicle(ctx: Context): View {
    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        pad(ctx, 12, 12, 12, 12)
    }
    val top = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = lp(ctx, MP, WC)
    }
    fun rangeCard(label: String, value: String, sub: String, colors: IntArray, fillPct: Int) {
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            pad(ctx, 12, 12, 12, 12)
            background = gradientBg(colors, 14, 1, 0x4039D0FF)
            layoutParams = lp(ctx, 0, WC, 1f, mr = 6)
        }
        card.addView(t(ctx, label, 11f, C_TEXT_DIM, gravity = Gravity.START))
        card.addView(t(ctx, value, 26f, bold = true, gravity = Gravity.START).apply {
            layoutParams = lp(ctx, WC, WC, mt = 2)
        })
        val barWrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = lp(ctx, MP, 6, mt = 8)
            background = roundedBg(0x1FFFFFFF, 3)
            addView(View(ctx).apply {
                background = gradientBg(intArrayOf(C_OK, C_ACCENT), 3)
                layoutParams = LinearLayout.LayoutParams(0, MP, fillPct.toFloat())
            })
            addView(View(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(0, MP, (100 - fillPct).toFloat())
            })
        }
        card.addView(barWrap)
        card.addView(t(ctx, sub, 11f, C_OK, gravity = Gravity.START).apply {
            layoutParams = lp(ctx, WC, WC, mt = 6)
        })
        top.addView(card)
    }
    rangeCard("续航里程", "486 km", "电量 72%", intArrayOf(0x1F39D0FF, 0x1F7C5CFF), 72)
    rangeCard("能耗", "13.2 kWh", "▲ 比上周省 4%", intArrayOf(0x1F3DD68C, 0x1F39D0FF), 60)
    root.addView(top)

    val grid = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = lp(ctx, MP, 0, 1f, mt = 10)
    }
    val tires = listOf("左前 FL" to "2.5", "右前 FR" to "2.5", "左后 RL" to "2.4", "右后 RR" to "2.4")
    tires.chunked(2).forEach { pair ->
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = lp(ctx, MP, 0, 1f, mb = 6)
        }
        pair.forEach { (pos, psi) ->
            val cell = box(ctx, 0x06FFFFFF, 12).apply {
                gravity = Gravity.CENTER
                layoutParams = lp(ctx, 0, MP, 1f, mr = 6)
            }
            cell.addView(t(ctx, pos, 10f, C_TEXT_DIM))
            cell.addView(t(ctx, "$psi bar", 20f, C_OK, bold = true).apply {
                layoutParams = lp(ctx, WC, WC, mt = 4)
            })
            row.addView(cell)
        }
        grid.addView(row)
    }
    root.addView(grid)
    return root
}

/* ============================================================
   设置
   ============================================================ */
private fun buildSettings(ctx: Context): View {
    val holder = FrameLayout(ctx)
    lateinit var refresh: () -> Unit

    fun render() {
        holder.removeAllViews()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            pad(ctx, 12, 12, 12, 12)
        }
        fun toggleRow(title: String, desc: String, on: Boolean, action: () -> Unit) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                pad(ctx, 14, 12, 14, 12)
                background = roundedBg(0x06FFFFFF, 12, 1, C_STROKE)
                layoutParams = lp(ctx, MP, WC, mb = 8)
            }
            val info = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = lp(ctx, 0, WC, 1f)
            }
            info.addView(t(ctx, title, 13f, gravity = Gravity.START))
            info.addView(t(ctx, desc, 11f, C_TEXT_FAINT, gravity = Gravity.START).apply {
                layoutParams = lp(ctx, WC, WC, mt = 2)
            })
            row.addView(info)
            val wrap = FrameLayout(ctx).apply { layoutParams = lp(ctx, 42, 24) }
            wrap.addView(View(ctx).apply {
                background = roundedBg(if (on) C_ACCENT else 0x20FFFFFF, 12)
                layoutParams = FrameLayout.LayoutParams(MP, MP)
                setOnClickListener { action(); refresh() }
            })
            wrap.addView(View(ctx).apply {
                background = roundedBg(Color.WHITE, 10)
                layoutParams = FrameLayout.LayoutParams(20.dp(ctx), 20.dp(ctx),
                    Gravity.START or Gravity.CENTER_VERTICAL).apply {
                    setMargins(if (on) 20.dp(ctx) else 2.dp(ctx), 0, 0, 0)
                }
            })
            row.addView(wrap)
            root.addView(row)
        }
        fun sliderRow(title: String, value: Int, isHud: Boolean) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                pad(ctx, 14, 10, 14, 10)
                background = roundedBg(0x06FFFFFF, 12, 1, C_STROKE)
                layoutParams = lp(ctx, MP, WC, mb = 8)
            }
            val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            head.addView(t(ctx, title, 13f, gravity = Gravity.START).apply {
                layoutParams = lp(ctx, 0, WC, 1f)
            })
            val valueTv = t(ctx, "$value", 13f, C_ACCENT, bold = true)
            head.addView(valueTv)
            row.addView(head)
            row.addView(SeekBar(ctx).apply {
                max = 100; progress = value
                layoutParams = lp(ctx, MP, WC)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                        if (fromUser) {
                            if (isHud) AppState.hud = p else AppState.vol = p
                            valueTv.text = "$p"
                        }
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            })
            root.addView(row)
        }
        toggleRow("自动泊车", "低速寻位时辅助", AppState.autoPark) { AppState.autoPark = !AppState.autoPark }
        toggleRow("车道保持", "偏离时方向修正", AppState.laneKeep) { AppState.laneKeep = !AppState.laneKeep }
        toggleRow("自动大灯", "环境变暗自动开启", AppState.autoLight) { AppState.autoLight = !AppState.autoLight }
        sliderRow("HUD 亮度", AppState.hud, true)
        sliderRow("音量", AppState.vol, false)
        holder.addView(root)
    }
    refresh = { render() }
    render()
    return holder
}

/* ============================================================
   视频
   ============================================================ */
private fun buildVideo(ctx: Context): View {
    return FrameLayout(ctx).apply {
        background = roundedBg(0xFF000000.toInt(), 12)
        addView(t(ctx, "▶", 44f, 0xB3FFFFFF.toInt()).apply {
            layoutParams = FrameLayout.LayoutParams(WC, WC, Gravity.CENTER)
        })
        addView(t(ctx, "影音", 10f, C_TEXT_DIM).apply {
            background = roundedBg(0x80000000.toInt(), 6)
            pad(ctx, 8, 3, 8, 3)
            layoutParams = flp(ctx, WC, WC, Gravity.TOP or Gravity.START, ml = 8, mt = 8)
        })
    }
}

/* ---------- 注册表 ---------- */
object Widgets {
    val all: List<WidgetDef> = listOf(
        WidgetDef("nav", "导航", "🗺", intArrayOf(0xFF1B9BD1.toInt(), 0xFF0E5F86.toInt())) { buildNav(it) },
        WidgetDef("music", "音乐", "🎵", intArrayOf(C_ACCENT2, C_ACCENT)) { buildMusic(it) },
        WidgetDef("climate", "空调", "❄", intArrayOf(0xFF4FC3F7.toInt(), 0xFF0288D1.toInt())) { buildClimate(it) },
        WidgetDef("phone", "电话", "📞", intArrayOf(C_OK, 0xFF1A9D5C.toInt())) { buildPhone(it) },
        WidgetDef("radio", "电台", "📻", intArrayOf(0xFFFF9A6F.toInt(), 0xFFE65100.toInt())) { buildRadio(it) },
        WidgetDef("vehicle", "车辆", "🚗", intArrayOf(0xFF5F6B7D.toInt(), 0xFF2B3340.toInt())) { buildVehicle(it) },
        WidgetDef("video", "影音", "🎬", intArrayOf(0xFFFF6B9D.toInt(), 0xFFB71C5C.toInt())) { buildVideo(it) },
        WidgetDef("settings", "设置", "⚙", intArrayOf(0xFF90A4AE.toInt(), 0xFF455A64.toInt())) { buildSettings(it) }
    )
    private val byId = all.associateBy { it.id }
    fun get(id: String): WidgetDef? = byId[id]
}
