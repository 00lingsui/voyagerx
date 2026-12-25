package com.buddy.voyagerx.ui

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.buddy.voyagerx.util.dp

/**
 * 唯一带图标的 Activity：安装后点开它，可以确认模块状态与使用方式。
 * 真正的功能面板在 Gemini App 内部（边缘贴边细条唤起）。
 */
class LauncherActivity : Activity() {

    private lateinit var theme: PanelTheme

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        theme = PanelTheme.of(this)
        title = "GemDock"

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))

            addView(sectionTitle("GemDock"))
            addView(
                sectionBody(
                    "Gemini Android 端本地额度与侧栏增强模块。屏幕边缘的贴边细条由模块注入到 Gemini 内部，" +
                        "轻点展开侧栏：模型额度统计与限流倒计时 / 时间线搜索 / 收藏夹 / 提示词变量模板 / 导出与分享。\n" +
                        "贴边细条颜色随当前模型剩余额度自动变化：蓝色=充足，橙色=低余量，红色=已用尽/限流中。"
                )
            )

            addView(sectionTitle("怎么用"))
            addView(
                sectionBody(
                    "1. 在 LSPosed 里启用 GemDock，作用域同时勾选「Google」(com.google.android.googlequicksearchbox) 和「Gemini」(com.google.android.apps.bard)。\n" +
                        "   （说明：Android 端 Gemini 图标只是启动壳，实际对话界面运行在 Google App 进程内，必须勾选 Google 才会生效！）\n" +
                        "2. 强制停止 Google 和 Gemini，再重新打开 Gemini，屏幕边缘会出现蓝色贴边细条。\n" +
                        "3. 轻点边缘细条 → 侧栏里点「抓取当前对话」即可保存快照。\n" +
                        "4. 导出走系统下载目录：Download/GemDock（长图在 Pictures/GemDock），也可直接一键分享文本或长图。"
                )
            )

            addView(sectionTitle("数据在哪"))
            addView(
                sectionBody(
                    "全部数据只存在本机，不联网、不申请网络权限。\n" +
                        "数据目录：Android/data/com.google.android.googlequicksearchbox/files/VoyagerX\n" +
                        "里面 voyager_store.json 是对话/提示词/文件夹，voyager_config.json 是配置，" +
                        "probe_classes.txt 是探针输出。"
                )
            )

            addView(sectionTitle("提不出对话？"))
            addView(
                sectionBody(
                    "Gemini 的界面改版后，通用提取可能失效。打开侧栏「导出 → 探针模式」，" +
                        "再到 jadx 里搜索 probe_classes.txt 里的候选类名，" +
                        "把命中项填进 voyager_config.json 的 containerClass / itemClass / " +
                        "userClass / modelClass，即可切到精确提取。"
                )
            )

            addView(sectionTitle("免责声明"))
            addView(
                sectionBody(
                    "非官方项目，与 Google 无任何关联。仅处理你自己设备上可见的界面文本，" +
                        "不读取账号凭据、不注入网络请求。"
                )
            )
        }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(theme.bg)
            addView(
                box,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        setContentView(
            scroll,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun sectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setTextColor(theme.textPrimary)
        setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(18), 0, dp(8))
    }

    private fun sectionBody(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(theme.textSecondary)
        setLineSpacing(4f, 1.05f)
        setTextIsSelectable(true)
    }
}
