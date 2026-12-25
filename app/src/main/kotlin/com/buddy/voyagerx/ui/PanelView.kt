package com.buddy.voyagerx.ui

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.buddy.voyagerx.core.Exporter
import com.buddy.voyagerx.core.ModelQuota
import com.buddy.voyagerx.core.Probe
import com.buddy.voyagerx.core.PromptTemplate
import com.buddy.voyagerx.core.QuotaStore
import com.buddy.voyagerx.core.VoyagerRuntime
import com.buddy.voyagerx.data.Conv
import com.buddy.voyagerx.data.Msg
import com.buddy.voyagerx.data.Prompt
import com.buddy.voyagerx.util.ViewUtil
import com.buddy.voyagerx.util.dp
import java.util.UUID

/**
 * 侧滑面板：时间线 / 收藏夹 / 提示词 / 导出 四个页签。
 * 全部用代码构建，不依赖 XML 与 AndroidX，模块体积小、加载快，自动适配深浅色模式。
 */
class PanelView(
    context: Context,
    private val rt: VoyagerRuntime,
    topInset: Int = 0,
    bottomInset: Int = 0
) : LinearLayout(context) {

    private val theme = PanelTheme.of(context)
    private val body: LinearLayout
    private val tabs: LinearLayout
    private var tabIndex = 0
    private var openConvId: String? = null
    private var folderFilter = "全部"
    private var searchQuery = ""

    init {
        orientation = VERTICAL
        setBackgroundColor(theme.bg)
        tag = "voyagerx"
        layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )

        // 标题栏（顶部避让状态栏/挖孔）
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(16), topInset + context.dp(12), context.dp(8), context.dp(8))

            addView(
                TextView(context).apply {
                    text = "GemDock"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                    setTextColor(theme.textPrimary)
                    setTypeface(null, Typeface.BOLD)
                },
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )

            addView(
                TextView(context).apply {
                    text = "✕"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setTextColor(theme.textSecondary)
                    setPadding(context.dp(12), context.dp(4), context.dp(12), context.dp(4))
                    setOnClickListener { OverlayController.closePanel() }
                }
            )
        }
        addView(
            header,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        // 页签
        tabs = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(context.dp(8), 0, context.dp(8), 0)
        }
        addView(
            tabs,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        // 内容（底部避让导航栏）
        body = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(context.dp(12), context.dp(8), context.dp(12), bottomInset + context.dp(24))
        }
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            addView(
                body,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        buildTabs()
        render()
    }

    // ------------------------------------------------------------------ 页签

    private fun buildTabs() {
        val names = arrayOf("额度", "时间线", "收藏夹", "提示词", "导出")
        tabs.removeAllViews()
        names.forEachIndexed { idx, name ->
            val active = idx == tabIndex
            val tab = TextView(context).apply {
                text = name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                gravity = Gravity.CENTER
                setPadding(context.dp(4), context.dp(8), context.dp(4), context.dp(8))
                setTextColor(if (active) 0xFFFFFFFF.toInt() else theme.textSecondary)
                background = GradientDrawable().apply {
                    cornerRadius = context.dp(14).toFloat()
                    setColor(if (active) theme.accent else 0x00000000)
                }
                setOnClickListener {
                    tabIndex = idx
                    openConvId = null
                    buildTabs()
                    render()
                }
            }
            tabs.addView(tab, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    // ------------------------------------------------------------------ 渲染

    private fun render() {
        body.removeAllViews()
        openConvId?.let { id ->
            renderDetail(id)
            return
        }
        when (tabIndex) {
            0 -> renderQuota()
            1 -> renderTimeline()
            2 -> renderFolders()
            3 -> renderPrompts()
            else -> renderExport()
        }
    }

    /** 额度页：自动按模型计次 + 剩余进度条 + 重置倒计时 + 限流校准 */
    private fun renderQuota() {
        val qs = rt.quota ?: return
        val now = System.currentTimeMillis()
        val active = qs.activeModel()

        // 顶部概览卡片
        val summary = LinearLayout(context).apply {
            orientation = VERTICAL
            background = round(theme.userCardBg, 14, theme.border)
            setPadding(context.dp(14), context.dp(12), context.dp(14), context.dp(12))

            addView(
                TextView(context).apply {
                    text = "当前识别模型：${active.label}"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(theme.textPrimary)
                }
            )
            addView(
                TextView(context).apply {
                    val rem = active.remaining(now)
                    val status = if (active.isRateLimited(now)) {
                        "官方限流中 · 约 ${QuotaStore.formatDuration(active.resetRemainingMs(now))} 后重置"
                    } else {
                        "剩余 $rem / ${active.limit} · 今日总计 ${qs.totalUsedToday(now)} 次"
                    }
                    text = status
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(if (active.isRateLimited(now)) 0xFFEF4444.toInt() else theme.textSecondary)
                    setPadding(0, context.dp(4), 0, context.dp(10))
                }
            )
            val quickRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                addView(btn("＋ 记一次 (${active.label})") {
                    qs.adjust(active.key, +1)
                    rt.persistQuota()
                    OverlayController.refreshHandleStyle(rt.activity, rt)
                    render()
                }, weight())
                addView(btn("刷新识别") {
                    rt.activity?.let { act ->
                        rt.quotaObserver.refreshNow(act)
                        toast("当前模型：${qs.activeModel().label}")
                        render()
                    }
                }, weight())
            }
            addView(quickRow)
        }
        body.addView(
            summary,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(6)
            }
        )

        // 各模型额度卡片（当前活跃模型排最前）
        val sorted = qs.models.sortedByDescending { it.key == qs.activeModelKey }
        for (m in sorted) {
            addQuotaCard(m, m.key == qs.activeModelKey, now)
        }

        body.addView(
            TextView(context).apply {
                text = "说明：在 Gemini 发消息时自动按顶部栏模型计次；若界面出现限流提示会自动校准重置倒计时。不同账号/订阅等级额度不同，可点各卡片「设置」自定义上限与周期。"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(theme.textMuted)
                setPadding(0, context.dp(12), 0, 0)
            }
        )
    }

    private fun addQuotaCard(m: ModelQuota, isActive: Boolean, now: Long) {
        val qs = rt.quota ?: return
        val used = m.used(now)
        val rem = m.remaining(now)
        val limited = m.isRateLimited(now)
        val ratio = if (limited) 1f else (used.toFloat() / m.limit.coerceAtLeast(1)).coerceIn(0f, 1f)
        val barColor = when {
            limited || rem == 0 -> 0xFFEF4444.toInt()
            ratio >= 0.8f -> 0xFFF59E0B.toInt()
            else -> theme.accent
        }

        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            background = round(theme.cardBg, 14, if (isActive) theme.accent else theme.border)
            setPadding(context.dp(14), context.dp(12), context.dp(14), context.dp(12))

            // 标题行：模型名 + 剩余/上限
            val topLine = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    TextView(context).apply {
                        text = buildString {
                            append(m.label)
                            if (isActive) append(" · 当前")
                            if (limited) append(" · 限流中")
                        }
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(if (limited) 0xFFEF4444.toInt() else theme.textPrimary)
                    },
                    LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
                addView(
                    TextView(context).apply {
                        text = "剩余 $rem / ${m.limit}"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(barColor)
                    }
                )
            }
            addView(topLine)

            // 进度条
            val barH = context.dp(7)
            val track = LinearLayout(context).apply {
                orientation = HORIZONTAL
                background = GradientDrawable().apply {
                    cornerRadius = barH.toFloat()
                    setColor(theme.chipBg)
                }
                val usedWeight = ratio.coerceIn(0f, 1f)
                if (usedWeight > 0f) {
                    addView(
                        View(context).apply {
                            background = GradientDrawable().apply {
                                cornerRadius = barH.toFloat()
                                setColor(barColor)
                            }
                        },
                        LayoutParams(0, barH, usedWeight)
                    )
                }
                if (usedWeight < 1f) {
                    addView(View(context), LayoutParams(0, barH, 1f - usedWeight))
                }
            }
            addView(
                track,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, barH).apply {
                    topMargin = context.dp(8)
                }
            )

            // 倒计时与周期信息
            val resetMs = m.resetRemainingMs(now)
            val winLabel = if (m.windowMinutes % 60 == 0) "${m.windowMinutes / 60}h" else "${m.windowMinutes}m"
            addView(
                TextView(context).apply {
                    text = if (limited) {
                        "已触发官方限流 · 约 ${QuotaStore.formatDuration(resetMs)} 后恢复（周期 $winLabel）"
                    } else if (resetMs > 0L) {
                        "已用 $used 次 · 下次恢复：${QuotaStore.formatDuration(resetMs)}（周期 $winLabel）"
                    } else {
                        "已用 0 次 · 周期 $winLabel"
                    }
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setTextColor(theme.textMuted)
                    setPadding(0, context.dp(6), 0, 0)
                }
            )
            if (limited && m.limitBanner.isNotEmpty()) {
                addView(
                    TextView(context).apply {
                        text = "提示：${m.limitBanner}"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                        setTextColor(0xFFEF4444.toInt())
                        maxLines = 2
                        setPadding(0, context.dp(2), 0, 0)
                    }
                )
            }

            // 快捷操作行
            val ops = LinearLayout(context).apply {
                orientation = HORIZONTAL
                setPadding(0, context.dp(8), 0, 0)
                addView(smallBtn("-1") {
                    qs.adjust(m.key, -1)
                    rt.persistQuota()
                    OverlayController.refreshHandleStyle(rt.activity, rt)
                    render()
                }, weight())
                addView(smallBtn("+1") {
                    qs.adjust(m.key, +1)
                    rt.persistQuota()
                    OverlayController.refreshHandleStyle(rt.activity, rt)
                    render()
                }, weight())
                addView(smallBtn("重置") {
                    qs.resetModel(m.key)
                    rt.persistQuota()
                    OverlayController.refreshHandleStyle(rt.activity, rt)
                    render()
                }, weight())
                addView(smallBtn("设置") {
                    showQuotaRuleDialog(m)
                }, weight())
            }
            addView(ops)
        }

        body.addView(
            card,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(8)
            }
        )
    }

    private fun smallBtn(label: String, onClick: (View) -> Unit): TextView = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(theme.textPrimary)
        gravity = Gravity.CENTER
        background = round(theme.chipBg, 10, theme.border)
        setPadding(context.dp(4), context.dp(6), context.dp(4), context.dp(6))
        setOnClickListener(onClick)
    }

    private fun showQuotaRuleDialog(m: ModelQuota) {
        val qs = rt.quota ?: return
        val limitInput = EditText(context).apply {
            hint = "额度上限（次）"
            setText(m.limit.toString())
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val hoursInput = EditText(context).apply {
            hint = "重置周期（小时，如 3 或 24）"
            setText((m.windowMinutes / 60).coerceAtLeast(1).toString())
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val pad = context.dp(20)
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(pad, context.dp(10), pad, 0)
            addView(TextView(context).apply { text = "额度上限（次）" })
            addView(limitInput)
            addView(TextView(context).apply {
                text = "重置周期（小时）"
                setPadding(0, context.dp(8), 0, 0)
            })
            addView(hoursInput)
        }
        AlertDialog.Builder(context)
            .setTitle("设置 ${m.label} 额度")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                val lim = limitInput.text.toString().toIntOrNull() ?: m.limit
                val hrs = hoursInput.text.toString().toIntOrNull() ?: (m.windowMinutes / 60).coerceAtLeast(1)
                qs.updateRule(m.key, lim, hrs * 60)
                rt.persistQuota()
                OverlayController.refreshHandleStyle(rt.activity, rt)
                render()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 时间线：支持搜索过滤 + 按天分组 */
    private fun renderTimeline() {
        val store = rt.store ?: return
        if (store.conversations.isEmpty()) {
            hint("还没有快照。打开 Gemini 聊两句，回到这里点「抓取当前对话」；也可以在设置里开启「离开页面自动保存」。")
            return
        }

        val listBox = LinearLayout(context).apply { orientation = VERTICAL }

        val searchInput = EditText(context).apply {
            hint = "搜索标题或消息内容…"
            setText(searchQuery)
            setSelection(searchQuery.length)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(theme.textPrimary)
            setHintTextColor(theme.textMuted)
            isSingleLine = true
            background = round(theme.cardBg, 12, theme.border)
            setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    searchQuery = s?.toString().orEmpty()
                    renderTimelineList(listBox, store.conversations, searchQuery)
                }
            })
        }
        body.addView(
            searchInput,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(4)
            }
        )
        body.addView(
            listBox,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        renderTimelineList(listBox, store.conversations, searchQuery)
    }

    private fun renderTimelineList(target: LinearLayout, allConvs: List<Conv>, query: String) {
        target.removeAllViews()
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) {
            allConvs
        } else {
            allConvs.filter { c ->
                q in c.title.lowercase() || c.messages.any { q in it.text.lowercase() }
            }
        }
        if (filtered.isEmpty()) {
            target.addView(
                TextView(context).apply {
                    text = "没有匹配的对话。"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(theme.textSecondary)
                    setPadding(0, context.dp(20), 0, 0)
                }
            )
            return
        }
        val groups = filtered.groupBy { Exporter.dayLabel(it.updatedAt) }
        for ((dayLabel, convs) in groups) {
            target.addView(
                TextView(context).apply {
                    text = dayLabel
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(theme.textMuted)
                    setPadding(0, context.dp(14), 0, context.dp(6))
                }
            )
            convs.forEach { addConvCard(it, target) }
        }
    }

    private fun addConvCard(c: Conv, parent: LinearLayout = body) {
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            background = round(theme.cardBg, 14, theme.border)
            setPadding(context.dp(14), context.dp(12), context.dp(14), context.dp(12))
            setOnClickListener {
                openConvId = c.id
                render()
            }
            setOnLongClickListener {
                showConvMenu(c)
                true
            }

            val line = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL

                addView(
                    TextView(context).apply {
                        text = c.title.ifEmpty { "未命名对话" }
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                        setTextColor(theme.textPrimary)
                        maxLines = 2
                    },
                    LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )

                if (c.starred) {
                    addView(
                        TextView(context).apply {
                            text = "★"
                            setTextColor(theme.star)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                        },
                        LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    )
                }
                if (c.folder.isNotEmpty()) {
                    addView(
                        TextView(context).apply {
                            text = "[${c.folder}]"
                            setTextColor(theme.accent)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                            setPadding(context.dp(6), 0, 0, 0)
                        }
                    )
                }
            }
            addView(line)

            addView(
                TextView(context).apply {
                    text = "${Exporter.fmt(c.updatedAt)} · ${c.size} 条"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(theme.textMuted)
                    setPadding(0, context.dp(4), 0, 0)
                }
            )
        }

        val lp = LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = context.dp(8)
        }
        parent.addView(card, lp)
    }

    /** 详情：消息全文 + 操作 + 导出 + 一键分享 */
    private fun renderDetail(id: String) {
        val c = rt.store?.findById(id)
        if (c == null) {
            openConvId = null
            render()
            return
        }

        body.addView(
            TextView(context).apply {
                text = "‹ 返回列表"
                setTextColor(theme.accent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, 0, 0, context.dp(8))
                setOnClickListener {
                    openConvId = null
                    render()
                }
            }
        )

        addConvCard(c)

        val actions = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(0, context.dp(10), 0, 0)
            addView(btn(if (c.starred) "取消星标" else "加星标") {
                c.starred = !c.starred
                rt.persistStore()
                render()
            }, weight())
            addView(btn("重命名") {
                promptText("重命名对话", c.title) { newTitle ->
                    c.title = newTitle
                    rt.persistStore()
                    render()
                }
            }, weight())
            addView(btn("文件夹") { showFolderPicker(c) }, weight())
            addView(btn("删除") {
                rt.store?.remove(c.id)
                rt.persistStore()
                openConvId = null
                render()
            }, weight())
        }
        body.addView(actions)

        val exp = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(0, context.dp(8), 0, 0)
            addView(btn("导出 MD") { exportMd(c) }, weight())
            addView(btn("导出 JSON") { exportJson(c) }, weight())
            addView(btn("导出长图") { exportPng(c) }, weight())
        }
        body.addView(exp)

        val shareRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(0, context.dp(8), 0, 0)
            addView(btn("分享文本") { shareMarkdown(c) }, weight())
            addView(btn("分享长图") { sharePng(c) }, weight())
        }
        body.addView(shareRow)

        c.messages.forEach { addMsgView(it) }
    }

    private fun addMsgView(m: Msg) {
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            background = round(
                if (m.isUser) theme.userCardBg else theme.cardBg,
                12,
                theme.border
            )
            setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
            setOnClickListener {
                copyToClipboard(m.text)
                toast("已复制该条消息")
            }

            addView(
                TextView(context).apply {
                    text = if (m.isUser) "我 · 点击复制" else "Gemini · 点击复制"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setTextColor(if (m.isUser) theme.accent else theme.textMuted)
                }
            )
            addView(
                TextView(context).apply {
                    text = m.text
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTextColor(theme.textPrimary)
                    setPadding(0, context.dp(4), 0, 0)
                }
            )
        }

        val lp = LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = context.dp(8)
        }
        body.addView(box, lp)
    }

    /** 收藏夹：支持横向滚动的文件夹筛选 + 长按删除自定义文件夹 */
    private fun renderFolders() {
        val store = rt.store ?: return
        val chips = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(0, 0, 0, context.dp(6))
        }

        val names = buildList {
            add("全部")
            add("★ 星标")
            addAll(store.folders)
        }
        for (name in names) {
            val active = name == folderFilter
            val removable = name != "全部" && name != "★ 星标" && name != "默认"
            val chip = TextView(context).apply {
                text = name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(if (active) 0xFFFFFFFF.toInt() else theme.textSecondary)
                background = round(
                    if (active) theme.accent else theme.chipBg,
                    14,
                    theme.border
                )
                setPadding(context.dp(12), context.dp(6), context.dp(12), context.dp(6))
                setOnClickListener {
                    folderFilter = name
                    render()
                }
                if (removable) {
                    setOnLongClickListener {
                        AlertDialog.Builder(context)
                            .setTitle("删除文件夹「$name」？")
                            .setMessage("文件夹内的对话不会删除，只会被移出该分组。")
                            .setPositiveButton("删除") { _, _ ->
                                store.removeFolder(name)
                                rt.persistStore()
                                if (folderFilter == name) folderFilter = "全部"
                                render()
                            }
                            .setNegativeButton("取消", null)
                            .show()
                        true
                    }
                }
            }
            val lp = LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                rightMargin = context.dp(6)
            }
            chips.addView(chip, lp)
        }
        val chipScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(
                chips,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        body.addView(
            chipScroll,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        body.addView(
            TextView(context).apply {
                text = "＋ 新建文件夹（长按自定义分组可删除）"
                setTextColor(theme.accent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(context.dp(4), context.dp(10), 0, context.dp(4))
                setOnClickListener {
                    promptText("新建文件夹", "") { name ->
                        store.addFolder(name)
                        rt.persistStore()
                        folderFilter = name
                        render()
                    }
                }
            }
        )

        val matched = store.conversations.filter { c ->
            when (folderFilter) {
                "全部" -> true
                "★ 星标" -> c.starred
                else -> folderFilter == c.folder
            }
        }
        if (matched.isEmpty()) {
            hint("这个分组下还没有对话。")
        } else {
            matched.forEach { addConvCard(it) }
        }
    }

    /** 提示词库：支持 {变量} 占位符弹窗填空 */
    private fun renderPrompts() {
        val store = rt.store ?: return
        if (store.prompts.isEmpty()) {
            hint("还没有保存的提示词。支持 {主题} 这类变量占位符，点击时会自动弹窗填空。")
        }
        for (p in store.prompts) {
            val vars = PromptTemplate.extractVariables(p.content)
            val row = LinearLayout(context).apply {
                orientation = VERTICAL
                background = round(theme.cardBg, 12, theme.border)
                setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
                setOnClickListener { handlePromptClick(p) }
                setOnLongClickListener {
                    showPromptMenu(p)
                    true
                }

                addView(
                    TextView(context).apply {
                        text = p.title.ifEmpty { p.content }
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                        setTextColor(theme.textPrimary)
                        maxLines = 1
                    }
                )
                addView(
                    TextView(context).apply {
                        text = p.content
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                        setTextColor(theme.textSecondary)
                        maxLines = 2
                        setPadding(0, context.dp(4), 0, 0)
                    }
                )
                addView(
                    TextView(context).apply {
                        text = if (vars.isEmpty()) {
                            "点击插入输入框 · 长按编辑"
                        } else {
                            "含变量：${vars.joinToString(" / ") { "{$it}" }} · 点击填空插入"
                        }
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                        setTextColor(if (vars.isEmpty()) theme.textMuted else theme.accent)
                        setPadding(0, context.dp(6), 0, 0)
                    }
                )
            }
            val lp = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = context.dp(8)
            }
            body.addView(row, lp)
        }

        val ops = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(0, context.dp(14), 0, 0)
            addView(btn("＋ 新增提示词") {
                promptTitleAndContent("新增提示词", "", "") { title, content ->
                    val p = Prompt(
                        id = UUID.randomUUID().toString(),
                        title = title.ifEmpty { if (content.length > 16) "${content.take(16)}…" else content },
                        content = content
                    )
                    store.prompts.add(p)
                    rt.persistStore()
                    render()
                }
            }, weight())
            addView(btn("从输入框保存") { saveFromInput() }, weight())
        }
        body.addView(ops)
    }

    /** 导出页 */
    private fun renderExport() {
        val store = rt.store ?: return
        val cfg = rt.config ?: return

        body.addView(
            TextView(context).apply {
                text = "导出"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTypeface(null, Typeface.BOLD)
                setTextColor(theme.textPrimary)
                setPadding(0, context.dp(4), 0, context.dp(8))
            }
        )

        val row1 = LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(btn("抓取当前对话") {
                if (rt.capture(notify = true) != null) render()
            }, weight())
            addView(btn("导出全部 JSON") {
                exportJsonList(store.conversations.toList())
            }, weight())
        }
        body.addView(row1)

        val row2 = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(0, context.dp(8), 0, 0)
            addView(btn("导出全部 MD") {
                val snapshot = store.conversations.toList()
                val appCtx = context.applicationContext
                toast("正在导出…")
                rt.runIo {
                    val md = snapshot.joinToString("\n\n---\n\n") { Exporter.toMarkdown(it) }
                    val uri = Exporter.saveText(
                        appCtx,
                        "gemdock-all-${System.currentTimeMillis()}.md",
                        "text/markdown",
                        md
                    )
                    rt.runMain {
                        toast(if (uri == null) "导出失败" else "已导出：${uri.lastPathSegment}")
                    }
                }
            }, weight())
            addView(btn("导出提示词") {
                val snapshot = store.prompts.toList()
                val appCtx = context.applicationContext
                toast("正在导出…")
                rt.runIo {
                    val md = snapshot.joinToString("\n\n") { "## ${it.title}\n\n${it.content}" }
                    val uri = Exporter.saveText(appCtx, "gemdock-prompts.md", "text/markdown", md)
                    rt.runMain {
                        toast(if (uri == null) "导出失败" else "已导出：${uri.lastPathSegment}")
                    }
                }
            }, weight())
        }
        body.addView(row2)

        // 设置
        body.addView(
            TextView(context).apply {
                text = "设置"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTypeface(null, Typeface.BOLD)
                setTextColor(theme.textPrimary)
                setPadding(0, context.dp(18), 0, context.dp(8))
            }
        )

        addSwitchRow("离开页面自动保存快照", cfg.autoSnapshot) { v ->
            cfg.autoSnapshot = v
            rt.persistConfig()
            rt.persistStore()
        }
        addSwitchRow("显示边缘贴边条", cfg.bubbleVisible) { v ->
            cfg.bubbleVisible = v
            rt.persistConfig()
            rt.persistStore()
            toast("下次进入 Gemini 生效")
        }
        addSwitchRow("探针模式（导出候选类名）", cfg.probe) { v ->
            cfg.probe = v
            rt.persistConfig()
            if (v) {
                val appCtx = rt.activity?.applicationContext
                val dataDir = rt.dir
                if (appCtx != null && dataDir != null) {
                    toast("正在扫描类名…")
                    rt.runIo {
                        val out = Probe.dump(appCtx, dataDir)
                        rt.runMain {
                            toast(if (out == null) "探针输出失败" else "已输出：${out.absolutePath}")
                        }
                    }
                }
            }
        }
        addSwitchRow("优先使用无障碍语义树", cfg.preferAccessibility) { v ->
            cfg.preferAccessibility = v
            rt.persistConfig()
            toast("下次抓取生效")
        }

        body.addView(
            TextView(context).apply {
                text = "数据目录：\n${rt.dir?.absolutePath ?: "-"}"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(theme.textMuted)
                setPadding(0, context.dp(16), 0, 0)
            }
        )
    }

    // ------------------------------------------------------------------ 动作

    private fun handlePromptClick(p: Prompt) {
        val vars = PromptTemplate.extractVariables(p.content)
        if (vars.isEmpty()) {
            insertText(p.content)
            return
        }
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            val pad = context.dp(20)
            setPadding(pad, context.dp(10), pad, 0)
        }
        val inputs = LinkedHashMap<String, EditText>()
        for (v in vars) {
            box.addView(
                TextView(context).apply {
                    text = v
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(0, context.dp(8), 0, context.dp(2))
                }
            )
            val et = EditText(context).apply {
                hint = "输入 $v"
                isSingleLine = true
            }
            inputs[v] = et
            box.addView(
                et,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }
        val scroll = ScrollView(context).apply { addView(box) }
        AlertDialog.Builder(context)
            .setTitle(p.title.ifEmpty { "填写提示词变量" })
            .setView(scroll)
            .setPositiveButton("插入") { _, _ ->
                val values = inputs.mapValues { it.value.text.toString().trim() }
                insertText(PromptTemplate.render(p.content, values))
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun insertText(text: String) {
        val a = rt.activity
        if (a == null) {
            toast("没有可用界面")
            return
        }
        val et = ViewUtil.findEditText(a.window?.decorView, rt.config?.inputClass.orEmpty())
        if (et != null) {
            et.setText(text)
            et.setSelection(text.length)
            et.requestFocus()
            val imm = a.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(et, 0)
            OverlayController.closePanel()
            toast("已插入输入框")
        } else {
            copyToClipboard(text)
            toast("没找到输入框，已复制到剪贴板")
        }
    }

    private fun saveFromInput() {
        val a = rt.activity
        if (a == null) {
            toast("没有可用界面")
            return
        }
        val et = ViewUtil.findEditText(a.window?.decorView, rt.config?.inputClass.orEmpty())
        val content = et?.text?.toString()?.trim().orEmpty()
        if (content.isEmpty()) {
            toast("输入框是空的")
            return
        }
        val p = Prompt(
            id = UUID.randomUUID().toString(),
            title = if (content.length > 16) "${content.take(16)}…" else content,
            content = content
        )
        rt.store?.prompts?.add(p)
        rt.persistStore()
        toast("已保存到提示词库")
        render()
    }

    private fun showConvMenu(c: Conv) {
        val items = arrayOf(
            "打开",
            if (c.starred) "取消星标" else "加星标",
            "重命名",
            "移动到文件夹",
            "分享文本",
            "分享长图",
            "导出 MD",
            "导出 JSON",
            "导出长图",
            "删除"
        )
        AlertDialog.Builder(context)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        openConvId = c.id
                        render()
                    }

                    1 -> {
                        c.starred = !c.starred
                        rt.persistStore()
                        render()
                    }

                    2 -> promptText("重命名对话", c.title) { newTitle ->
                        c.title = newTitle
                        rt.persistStore()
                        render()
                    }

                    3 -> showFolderPicker(c)
                    4 -> shareMarkdown(c)
                    5 -> sharePng(c)
                    6 -> exportMd(c)
                    7 -> exportJson(c)
                    8 -> exportPng(c)
                    else -> {
                        rt.store?.remove(c.id)
                        rt.persistStore()
                        render()
                    }
                }
            }
            .show()
    }

    private fun showPromptMenu(p: Prompt) {
        val items = arrayOf("插入输入框", "编辑", "复制原文", "删除")
        AlertDialog.Builder(context)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> handlePromptClick(p)
                    1 -> promptTitleAndContent("编辑提示词", p.title, p.content) { title, content ->
                        p.content = content
                        p.title = title.ifEmpty { if (content.length > 16) "${content.take(16)}…" else content }
                        rt.persistStore()
                        render()
                    }

                    2 -> {
                        copyToClipboard(p.content)
                        toast("已复制")
                    }

                    else -> {
                        rt.store?.prompts?.remove(p)
                        rt.persistStore()
                        render()
                    }
                }
            }
            .show()
    }

    private fun showFolderPicker(c: Conv) {
        val store = rt.store ?: return
        val names = store.folders + "＋ 新建…"
        AlertDialog.Builder(context)
            .setTitle("移动到文件夹")
            .setItems(names.toTypedArray()) { _, which ->
                if (which == names.lastIndex) {
                    promptText("新建文件夹", "") { name ->
                        store.addFolder(name)
                        c.folder = name
                        rt.persistStore()
                        render()
                    }
                } else {
                    c.folder = names[which]
                    rt.persistStore()
                    render()
                }
            }
            .show()
    }

    private fun promptText(title: String, initial: String, onOk: (String) -> Unit) {
        val input = EditText(context).apply {
            setText(initial)
            setSelection(initial.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2
        }
        val pad = context.dp(20)
        val wrap = FrameLayout(context).apply {
            setPadding(pad, context.dp(10), pad, 0)
            addView(
                input,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        AlertDialog.Builder(context)
            .setTitle(title)
            .setView(wrap)
            .setPositiveButton("确定") { _, _ ->
                val s = input.text.toString().trim()
                if (s.isNotEmpty()) onOk(s)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun promptTitleAndContent(
        dialogTitle: String,
        initialTitle: String,
        initialContent: String,
        onOk: (String, String) -> Unit
    ) {
        val titleInput = EditText(context).apply {
            hint = "标题（可留空，自动截取）"
            setText(initialTitle)
            isSingleLine = true
        }
        val contentInput = EditText(context).apply {
            hint = "提示词正文（支持 {变量} 占位符）"
            setText(initialContent)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
        }
        val pad = context.dp(20)
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(pad, context.dp(10), pad, 0)
            addView(titleInput)
            addView(
                contentInput,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = context.dp(8)
                }
            )
        }
        AlertDialog.Builder(context)
            .setTitle(dialogTitle)
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                val c = contentInput.text.toString().trim()
                if (c.isNotEmpty()) onOk(titleInput.text.toString().trim(), c)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun shareMarkdown(c: Conv) {
        val act = rt.activity ?: return
        val md = Exporter.toMarkdown(c)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, c.title.ifEmpty { "GemDock 对话" })
            putExtra(Intent.EXTRA_TEXT, md)
        }
        runCatching {
            act.startActivity(Intent.createChooser(intent, "分享对话文本"))
        }.onFailure {
            copyToClipboard(md)
            toast("无法调起分享，已复制到剪贴板")
        }
    }

    private fun sharePng(c: Conv) {
        val act = rt.activity ?: return
        val appCtx = context.applicationContext
        toast("正在生成长图…")
        rt.runIo {
            val uri = Exporter.savePng(appCtx, c)
            rt.runMain {
                if (uri == null) {
                    toast("生成长图失败")
                    return@runMain
                }
                if (uri.scheme == "content") {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/png"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching {
                        act.startActivity(Intent.createChooser(intent, "分享对话长图"))
                    }.onFailure {
                        toast("已保存长图：${uri.lastPathSegment}")
                    }
                } else {
                    toast("已保存长图：${uri.lastPathSegment}")
                }
            }
        }
    }

    private fun exportMd(c: Conv) {
        val appCtx = context.applicationContext
        toast("正在导出…")
        rt.runIo {
            val uri = Exporter.saveMarkdown(appCtx, c)
            rt.runMain {
                toast(if (uri == null) "导出失败" else "已导出：${uri.lastPathSegment}")
            }
        }
    }

    private fun exportJson(c: Conv) = exportJsonList(listOf(c))

    private fun exportJsonList(convs: List<Conv>) {
        val appCtx = context.applicationContext
        val store = rt.store
        toast("正在导出…")
        rt.runIo {
            val uri = Exporter.saveJson(appCtx, store, convs)
            rt.runMain {
                toast(if (uri == null) "导出失败" else "已导出：${uri.lastPathSegment}")
            }
        }
    }

    private fun exportPng(c: Conv) {
        val appCtx = context.applicationContext
        toast("正在生成长图…")
        rt.runIo {
            val uri = Exporter.savePng(appCtx, c)
            rt.runMain {
                toast(if (uri == null) "导出失败" else "已导出长图：${uri.lastPathSegment}")
            }
        }
    }

    // ------------------------------------------------------------------ 小工具

    private fun copyToClipboard(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("GemDock", text))
    }

    private fun hint(s: String) {
        body.addView(
            TextView(context).apply {
                text = s
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(theme.textSecondary)
                setPadding(0, context.dp(24), 0, 0)
            }
        )
    }

    private fun toast(s: String) {
        runCatching { Toast.makeText(context, s, Toast.LENGTH_SHORT).show() }
    }

    private fun btn(label: String, onClick: (View) -> Unit): TextView = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(theme.textPrimary)
        gravity = Gravity.CENTER
        background = round(theme.cardBg, 12, theme.border)
        setPadding(context.dp(8), context.dp(12), context.dp(8), context.dp(12))
        setOnClickListener(onClick)
    }

    private fun addSwitchRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, context.dp(10), 0, context.dp(2))

            addView(
                TextView(context).apply {
                    text = label
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTextColor(theme.textPrimary)
                },
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )

            var current = value
            addView(
                TextView(context).apply {
                    text = if (current) "已开启" else "已关闭"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(if (current) theme.switchOn else theme.textMuted)
                    setPadding(context.dp(12), context.dp(6), context.dp(12), context.dp(6))
                    background = round(theme.chipBg, 12, theme.border)
                    setOnClickListener {
                        current = !current
                        text = if (current) "已开启" else "已关闭"
                        setTextColor(if (current) theme.switchOn else theme.textMuted)
                        onChange(current)
                    }
                }
            )
        }
        body.addView(row)
    }

    private fun weight(): LayoutParams =
        LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = context.dp(6)
        }

    private fun round(color: Int, radiusDp: Int, strokeColor: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = context.dp(radiusDp).toFloat()
            if (strokeColor != 0) {
                setStroke(context.dp(1).coerceAtLeast(1), strokeColor)
            }
        }
}
