package com.splitscreen.os

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.splitscreen.os.apps.AppLauncher
import com.splitscreen.os.apps.InstalledApp
import com.splitscreen.os.apps.InstalledApps
import com.splitscreen.os.apps.Widgets
import com.splitscreen.os.util.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var split: SplitLayout
    private lateinit var ghost: LinearLayout
    private lateinit var dockRow: LinearLayout
    private lateinit var dockCountTv: TextView
    private lateinit var clockTv: TextView
    private lateinit var dateTv: TextView
    private lateinit var ghostHint: TextView

    private var pickerOverlay: View? = null
    private var installedApps: List<InstalledApp> = emptyList()
    private var loadingApps = false

    private val handler = Handler(Looper.getMainLooper())
    private var focusedPane = 0

    private val dockItems = ArrayList<Pair<View, String>>()
    private val presetButtons = ArrayList<TextView>()

    // 拖拽状态
    private var dragSpec: String? = null
    private var dragSourcePane: Int? = null
    private var dragTargetPane: Int? = null
    private var dragActive = false
    private var dockCandidate: String? = null
    private var downX = 0f
    private var downY = 0f
    private val tmpLoc = IntArray(2)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        immersive()

        root = FrameLayout(this).apply { setBackgroundColor(C_BG0) }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(MP, MP)
        }
        column.addView(buildStatusBar())

        split = SplitLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(MP, 0, 1f)
            pad(this@MainActivity, 10, 8, 10, 8)
        }
        split.onRequestPicker = { idx -> showPicker(idx) }
        split.onPaneFocused = { idx -> focusPane(idx) }
        installPaneDrag()
        column.addView(split)

        column.addView(buildDock())

        root.addView(column)

        ghost = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            pad(this@MainActivity, 8, 6, 12, 6)
            background = roundedBg(0xF0141A24.toInt(), 12, 1, C_ACCENT)
            elevation = 20f
            layoutParams = FrameLayout.LayoutParams(WC, WC)
            visibility = View.GONE
        }
        root.addView(ghost)

        setContentView(root)

        root.setOnApplyWindowInsetsListener { v, insets ->
            v.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }

        // 默认：两个小组件 + 一个空窗口，留给用户放真实 App
        split.setPaneContent(0, "widget:nav")
        split.setPaneContent(1, "widget:climate")
        split.setPaneContent(2, null)
        focusPane(2)

        startClock()
        reloadInstalledApps()
    }

    /* ================= 顶部状态栏 ================= */
    private fun buildStatusBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(18.dp(this@MainActivity), 0, 18.dp(this@MainActivity), 0)
            layoutParams = LinearLayout.LayoutParams(MP, 52.dp(this@MainActivity))
            background = roundedBg(0xF20A0D12.toInt(), 0)
        }

        val left = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, MP, 1f)
        }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        brand.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(10.dp(this@MainActivity), 10.dp(this@MainActivity)).apply {
                rightMargin = 9.dp(this@MainActivity)
            }
            background = roundedBg(C_ACCENT, 5)
        })
        brand.addView(TextView(this).apply {
            text = "分屏系统"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(C_TEXT)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        left.addView(brand)

        val presetGroup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(6.dp(this@MainActivity), 4.dp(this@MainActivity), 6.dp(this@MainActivity), 4.dp(this@MainActivity))
            background = roundedBg(0x08FFFFFF, 12, 1, C_STROKE)
            layoutParams = LinearLayout.LayoutParams(WC, WC).apply {
                leftMargin = 18.dp(this@MainActivity)
            }
        }
        for (m in SplitLayout.Mode.values()) {
            val b = chip(m.label)
            b.setOnClickListener {
                split.setMode(m)
                presetButtons.forEach { it.isSelected = false }
                b.isSelected = true
                updatePresetStyle()
            }
            b.isSelected = (m == SplitLayout.Mode.LEFT3)
            presetGroup.addView(b)
            presetButtons.add(b)
        }
        presetGroup.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(1.dp(this@MainActivity), 20.dp(this@MainActivity)).apply {
                leftMargin = 4.dp(this@MainActivity); rightMargin = 4.dp(this@MainActivity)
            }
            setBackgroundColor(C_STROKE)
        })
        presetGroup.addView(chip("均分").apply { setOnClickListener { split.equalize() } })
        left.addView(presetGroup)
        bar.addView(left)

        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(WC, WC)
        }
        clockTv = TextView(this).apply {
            text = "00:00"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            setTextColor(C_TEXT)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        dateTv = TextView(this).apply {
            text = "——"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(C_TEXT_DIM)
            gravity = Gravity.CENTER
        }
        center.addView(clockTv)
        center.addView(dateTv)
        bar.addView(center)

        val right = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, MP, 1f)
        }
        val refresh = TextView(this).apply {
            text = "↻ 刷新应用"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(C_ACCENT)
            pad(this@MainActivity, 10, 6, 10, 6)
            background = roundedBg(0x1F39D0FF, 10)
            setOnClickListener { reloadInstalledApps() }
        }
        right.addView(refresh)
        for (s in listOf("📶 5G", "📡", "🔋 82%")) {
            right.addView(TextView(this).apply {
                text = s
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(C_TEXT_DIM)
                setPadding(7.dp(this@MainActivity), 0, 7.dp(this@MainActivity), 0)
            })
        }
        bar.addView(right)
        return bar
    }

    private fun chip(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        gravity = Gravity.CENTER
        setTextColor(C_TEXT_DIM)
        setPadding(9.dp(this@MainActivity), 6.dp(this@MainActivity), 9.dp(this@MainActivity), 6.dp(this@MainActivity))
        layoutParams = LinearLayout.LayoutParams(WC, WC).apply {
            leftMargin = 2.dp(this@MainActivity); rightMargin = 2.dp(this@MainActivity)
        }
        background = roundedBg(0x00000000, 8)
        isSelected = false
    }

    private fun updatePresetStyle() {
        presetButtons.forEach { b ->
            b.setTextColor(if (b.isSelected) C_ACCENT else C_TEXT_DIM)
            (b.background as? android.graphics.drawable.GradientDrawable)
                ?.setColor(if (b.isSelected) 0x2939D0FF else 0x00000000)
        }
    }

    /* ================= 底部应用坞：真实应用 ================= */
    private fun buildDock(): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14.dp(this@MainActivity), 2.dp(this@MainActivity), 14.dp(this@MainActivity), 6.dp(this@MainActivity))
            layoutParams = LinearLayout.LayoutParams(MP, 96.dp(this@MainActivity))
            background = roundedBg(0xF2080A0E.toInt(), 0)
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(MP, WC)
        }
        dockCountTv = TextView(this).apply {
            text = "已安装应用 · 读取中…"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(C_TEXT_FAINT)
            layoutParams = LinearLayout.LayoutParams(0, WC, 1f)
        }
        head.addView(dockCountTv)
        head.addView(TextView(this).apply {
            text = "组件面板 ▸"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(C_ACCENT)
            pad(this@MainActivity, 8, 2, 4, 2)
            setOnClickListener { showPicker(focusedPane) }
        })
        wrap.addView(head)

        val sv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(MP, 0, 1f)
        }
        dockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        sv.addView(dockRow)
        wrap.addView(sv)
        return wrap
    }

    private fun reloadInstalledApps() {
        if (loadingApps) return
        loadingApps = true
        dockCountTv.text = "已安装应用 · 读取中…"
        Thread {
            val list = InstalledApps.load(this)
            runOnUiThread {
                loadingApps = false
                installedApps = list
                renderDock()
                dockCountTv.text = "已安装应用 ${list.size} 个 · 点击填入焦点窗口"
            }
        }.start()
    }

    private fun renderDock() {
        dockRow.removeAllViews()
        dockItems.clear()
        // 应用坞只展示真实 App，避免与组件混淆
        for (app in installedApps.take(40)) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(9.dp(this@MainActivity), 4.dp(this@MainActivity), 9.dp(this@MainActivity), 4.dp(this@MainActivity))
            }
            item.addView(ImageView(this).apply {
                setImageDrawable(app.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(42.dp(this@MainActivity), 42.dp(this@MainActivity))
            })
            item.addView(TextView(this).apply {
                text = app.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setTextColor(C_TEXT_DIM)
                gravity = Gravity.CENTER
                maxWidth = 62.dp(this@MainActivity)
                setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(WC, WC).apply {
                    topMargin = 4.dp(this@MainActivity)
                }
            })
            item.setOnClickListener { assignAndLaunch(app.spec) }
            dockItems.add(item to app.spec)
            dockRow.addView(item)
        }
        if (installedApps.isEmpty()) {
            dockRow.addView(TextView(this).apply {
                text = "未读取到应用，点右上角「刷新应用」"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(C_TEXT_FAINT)
                pad(this@MainActivity, 12, 10, 12, 10)
            })
        }
    }

    /* ================= 选择器：组件 + 已安装应用 ================= */
    private fun showPicker(paneIndex: Int) {
        dismissPicker()
        val overlay = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(MP, MP)
            setBackgroundColor(Color.argb(150, 0, 0, 0))
            setOnClickListener { dismissPicker() }
        }
        val dm = resources.displayMetrics
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14.dp(this@MainActivity), 13.dp(this@MainActivity), 14.dp(this@MainActivity), 12.dp(this@MainActivity))
            background = roundedBg(0xF70F131A.toInt(), 18, 1, C_STROKE_STRONG)
            layoutParams = FrameLayout.LayoutParams(
                (dm.widthPixels * 0.72).toInt(), WC, Gravity.CENTER)
            setOnClickListener { }
        }

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "为窗口 ${paneIndex + 1} 选择内容"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(C_TEXT)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, WC, 1f)
        })
        head.addView(TextView(this).apply {
            text = "✕"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(C_TEXT_DIM)
            pad(this@MainActivity, 10, 4, 6, 4)
            setOnClickListener { dismissPicker() }
        })
        card.addView(head)

        // 搜索框
        val search = EditText(this).apply {
            hint = "搜索已安装应用"
            setSingleLine()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(C_TEXT)
            setHintTextColor(C_TEXT_FAINT)
            pad(this@MainActivity, 12, 9, 12, 9)
            background = roundedBg(0x0FFFFFFF, 10, 1, C_STROKE)
            layoutParams = LinearLayout.LayoutParams(MP, WC).apply {
                topMargin = 10.dp(this@MainActivity)
            }
        }
        card.addView(search)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(MP, (dm.heightPixels * 0.55).toInt())
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(body)
        card.addView(scroll)

        // 组件区
        body.addView(sectionTitle("车机组件"))
        Widgets.all.chunked(5).forEach { rowWidgets ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(MP, WC)
            }
            for (w in rowWidgets) {
                row.addView(cell(w.emoji, w.name, gradientBg(w.colors, 11)) {
                    split.setPaneContent(paneIndex, "widget:${w.id}")
                    focusPane(paneIndex)
                    dismissPicker()
                })
            }
            for (i in rowWidgets.size until 5) row.addView(spacerCell())
            body.addView(row)
        }

        // 空窗口
        body.addView(TextView(this).apply {
            text = "清空该窗口"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(C_DANGER)
            pad(this@MainActivity, 4, 8, 4, 8)
            setOnClickListener {
                split.setPaneContent(paneIndex, null)
                dismissPicker()
            }
        })

        // 应用区（支持搜索过滤）
        body.addView(sectionTitle(
            if (installedApps.isEmpty()) "已安装应用 · 读取中" else "已安装应用（${installedApps.size}）"))
        val appRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(appRows)

        val cols = 5
        fun fillApps(query: String) {
            appRows.removeAllViews()
            if (installedApps.isEmpty()) {
                appRows.addView(TextView(this).apply {
                    text = "点此刷新应用列表"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setTextColor(C_ACCENT)
                    pad(this@MainActivity, 4, 8, 4, 8)
                    setOnClickListener { reloadInstalledApps() }
                })
                return
            }
            val filtered = installedApps.filter {
                query.isBlank() ||
                    it.label.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true)
            }
            if (filtered.isEmpty()) {
                appRows.addView(TextView(this).apply {
                    text = "没有匹配的应用"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setTextColor(C_TEXT_FAINT)
                    pad(this@MainActivity, 4, 8, 4, 8)
                })
                return
            }
            filtered.chunked(cols).forEach { rowApps ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(MP, WC)
                }
                for (app in rowApps) {
                    row.addView(appCell(app) {
                        split.setPaneContent(paneIndex, app.spec)
                        focusPane(paneIndex)
                        dismissPicker()
                        launchInPane(paneIndex)
                    })
                }
                for (i in rowApps.size until cols) row.addView(spacerCell())
                appRows.addView(row)
            }
        }
        fillApps("")
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                fillApps(s?.toString() ?: "")
            }
        })

        overlay.addView(card)
        root.addView(overlay)
        pickerOverlay = overlay
    }

    private fun spacerCell(): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
    }

    private fun sectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        setTextColor(C_TEXT_DIM)
        pad(this@MainActivity, 2, 10, 2, 6)
    }

    private fun cell(emoji: String, name: String, bg: Drawable, onClick: () -> Unit): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(6.dp(this@MainActivity), 8.dp(this@MainActivity), 6.dp(this@MainActivity), 8.dp(this@MainActivity))
            layoutParams = LinearLayout.LayoutParams(0, WC, 1f)
            setOnClickListener { onClick() }
            addView(TextView(this@MainActivity).apply {
                text = emoji
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                gravity = Gravity.CENTER
                background = bg
                layoutParams = LinearLayout.LayoutParams(42.dp(this@MainActivity), 42.dp(this@MainActivity))
            })
            addView(TextView(this@MainActivity).apply {
                text = name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setTextColor(C_TEXT_DIM)
                gravity = Gravity.CENTER
                setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(WC, WC).apply {
                    topMargin = 4.dp(this@MainActivity)
                }
            })
        }
    }

    private fun appCell(app: InstalledApp, onClick: () -> Unit): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(6.dp(this@MainActivity), 8.dp(this@MainActivity), 6.dp(this@MainActivity), 8.dp(this@MainActivity))
            layoutParams = LinearLayout.LayoutParams(0, WC, 1f)
            setOnClickListener { onClick() }
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(app.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(40.dp(this@MainActivity), 40.dp(this@MainActivity))
            })
            addView(TextView(this@MainActivity).apply {
                text = app.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setTextColor(C_TEXT_DIM)
                gravity = Gravity.CENTER
                maxWidth = 66.dp(this@MainActivity)
                setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(WC, WC).apply {
                    topMargin = 4.dp(this@MainActivity)
                }
            })
        }
    }

    private fun dismissPicker() {
        pickerOverlay?.let { root.removeView(it) }
        pickerOverlay = null
    }

    /* ================= 赋值 + 启动 ================= */
    private fun assignAndLaunch(spec: String) {
        var target = focusedPane
        if (split.getPaneContent(target) != null) {
            val empty = (0 until split.paneCount()).firstOrNull { split.getPaneContent(it) == null }
            if (empty != null) target = empty
        }
        split.setPaneContent(target, spec)
        focusPane(target)
        launchInPane(target)
    }

    private fun launchInPane(index: Int) {
        val spec = split.getPaneContent(index) ?: return
        if (!spec.startsWith("app:")) return
        handler.postDelayed({
            val pane = split.panes.getOrNull(index) ?: return@postDelayed
            val pkg = spec.removePrefix("app:")
            val bounds = if (pane.width > 0) {
                pane.getLocationOnScreen(tmpLoc)
                android.graphics.Rect(tmpLoc[0], tmpLoc[1], tmpLoc[0] + pane.width, tmpLoc[1] + pane.height)
            } else null
            AppLauncher.launch(this, pkg, bounds)
        }, 180)
    }

    /* ================= 窗口间拖拽 ================= */
    private fun installPaneDrag() {
        split.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> bindPaneDrag() }
        bindPaneDrag()
    }

    private fun bindPaneDrag() {
        for (pane in split.panes) {
            pane.onIconDragStart = { idx, rawX, rawY ->
                val spec = split.getPaneContent(idx)
                if (spec != null) {
                    dragSpec = spec
                    dragSourcePane = idx
                    dragActive = true
                    split.panes.getOrNull(idx)?.alpha = 0.55f
                    showGhost(spec)
                    updateDrag(rawX, rawY)
                }
            }
            pane.onIconDragMove = { rawX, rawY -> updateDrag(rawX, rawY) }
            pane.onIconDragEnd = { rawX, rawY, cancelled ->
                if (!cancelled) updateDrag(rawX, rawY)
                endDrag()
            }
        }
    }

    private fun showGhost(spec: String) {
        ghost.removeAllViews()
        val widget = if (spec.startsWith("widget:")) Widgets.get(spec.removePrefix("widget:")) else null
        val pkg = if (spec.startsWith("app:")) spec.removePrefix("app:") else null
        val icon = pkg?.let { InstalledApps.resolve(this, it)?.icon }
        val label = when {
            widget != null -> widget.name
            pkg != null -> InstalledApps.resolve(this, pkg)?.label ?: pkg
            else -> spec
        }
        ghost.addView(if (icon != null) ImageView(this).apply {
            setImageDrawable(icon)
            layoutParams = LinearLayout.LayoutParams(30.dp(this@MainActivity), 30.dp(this@MainActivity)).apply {
                rightMargin = 8.dp(this@MainActivity)
            }
        } else TextView(this).apply {
            text = widget?.emoji ?: "▦"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            background = gradientBg(widget?.colors ?: intArrayOf(C_ACCENT2, C_ACCENT), 8)
            layoutParams = LinearLayout.LayoutParams(30.dp(this@MainActivity), 30.dp(this@MainActivity)).apply {
                rightMargin = 8.dp(this@MainActivity)
            }
        })
        ghost.addView(TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(C_TEXT)
        })
        ghostHint = TextView(this).apply {
            text = "拖到目标窗口"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(C_TEXT_DIM)
            pad(this@MainActivity, 8, 0, 0, 0)
        }
        ghost.addView(ghostHint)
        ghost.visibility = View.VISIBLE
        ghost.bringToFront()
    }

    private fun updateDrag(rawX: Float, rawY: Float) {
        if (!dragActive) return
        root.getLocationOnScreen(tmpLoc)
        ghost.translationX = rawX - tmpLoc[0] - ghost.width / 2f
        ghost.translationY = rawY - tmpLoc[1] - ghost.height / 2f
        val target = split.paneAt(rawX, rawY)
        val newIdx = target?.paneIndex
        if (newIdx != dragTargetPane) {
            split.panes.getOrNull(dragTargetPane ?: -1)?.setDragOver(false)
            dragTargetPane = newIdx
            target?.setDragOver(true)
            ghostHint.text = if (newIdx != null) "松手放入窗口 ${newIdx + 1}" else "拖到目标窗口"
        }
    }

    private fun endDrag() {
        split.panes.getOrNull(dragTargetPane ?: -1)?.setDragOver(false)
        split.panes.forEach { it.alpha = 1f }
        val target = dragTargetPane
        val source = dragSourcePane
        if (dragActive && target != null && source != null && target != source) {
            val a = split.getPaneContent(source)
            val b = split.getPaneContent(target)
            split.setPaneContent(source, b)
            split.setPaneContent(target, a)
            focusPane(target)
            launchInPane(target)
        }
        dragSpec = null; dragSourcePane = null; dragTargetPane = null
        dragActive = false
        ghost.visibility = View.GONE
    }

    /* ================= 应用坞拖拽（不阻断横向滚动） ================= */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dockCandidate = findDockSpec(ev.rawX, ev.rawY)
                downX = ev.rawX; downY = ev.rawY
                dragActive = false
                dragSourcePane = null
            }
            MotionEvent.ACTION_MOVE -> {
                val candidate = dockCandidate
                if (candidate != null && !dragActive) {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (dx * dx + dy * dy > (28.dp(this) * 28.dp(this))) {
                        dragActive = true
                        dragSpec = candidate
                        root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        showGhost(candidate)
                    }
                }
                if (dragActive) {
                    updateDrag(ev.rawX, ev.rawY)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragActive) {
                    val wasDockDrag = dragSourcePane == null
                    updateDrag(ev.rawX, ev.rawY)
                    if (wasDockDrag) {
                        val home = dragTargetPane
                        split.panes.getOrNull(home ?: -1)?.setDragOver(false)
                        if (home != null) {
                            split.setPaneContent(home, dragSpec)
                            focusPane(home)
                            launchInPane(home)
                        }
                        dragSpec = null; dragTargetPane = null; dragActive = false
                        ghost.visibility = View.GONE
                    } else {
                        endDrag()
                    }
                    dockCandidate = null
                    return true
                }
                dockCandidate = null
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun findDockSpec(rawX: Float, rawY: Float): String? {
        for ((view, spec) in dockItems) {
            view.getLocationOnScreen(tmpLoc)
            if (rawX >= tmpLoc[0] && rawX <= tmpLoc[0] + view.width &&
                rawY >= tmpLoc[1] && rawY <= tmpLoc[1] + view.height) {
                return spec
            }
        }
        return null
    }

    private fun focusPane(index: Int) {
        focusedPane = index
        split.panes.forEachIndexed { i, pane -> pane.setFocused(i == index) }
    }

    /* ================= 时钟 ================= */
    private fun startClock() {
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val dateFmt = SimpleDateFormat("M月d日 EEE", Locale.getDefault())
        val tick = object : Runnable {
            override fun run() {
                val now = Date()
                clockTv.text = timeFmt.format(now)
                dateTv.text = dateFmt.format(now)
                handler.postDelayed(this, 1000)
            }
        }
        tick.run()
    }

    private fun immersive() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        when {
            pickerOverlay != null -> dismissPicker()
            dragActive -> endDrag()
            else -> super.onBackPressed()
        }
    }
}
