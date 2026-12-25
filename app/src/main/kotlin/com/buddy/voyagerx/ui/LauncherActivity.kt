package com.buddy.voyagerx.ui

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.buddy.voyagerx.util.dp

/**
 * 唯一带图标的 Activity：安装后点开它，可以确认模块状态与使用方式。
 * 真正的功能面板在 Gemini App 内部（悬浮球唤起）。
 */
class LauncherActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "VoyagerX"

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))

            addView(sectionTitle("VoyagerX"))
            addView(
                sectionBody(
                    "Gemini Android 端本地增强模块。界面上的悬浮球由模块注入到 Gemini 内部，" +
                        "点它打开侧栏：时间线 / 收藏夹 / 提示词 / 导出。"
                )
            )

            addView(sectionTitle("怎么用"))
            addView(
                sectionBody(
                    "1. 在 LSPosed 里启用本模块，作用域同时勾选「Google」(com.google.android.googlequicksearchbox) 和「Gemini」(com.google.android.apps.bard)。\n" +
                        "   （说明：Android 端 Gemini 图标只是启动壳，实际对话界面运行在 Google App 进程内，必须勾选 Google 才会生效！）\n" +
                        "2. 强制停止 Google 和 Gemini，再重新打开 Gemini，右下角会出现蓝色 V 悬浮球。\n" +
                        "3. 点悬浮球 → 侧栏里点「抓取当前对话」即可保存快照。\n" +
                        "4. 导出走系统下载目录：Download/VoyagerX（长图在 Pictures/VoyagerX）。"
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
            addView(
                box,
                android.widget.FrameLayout.LayoutParams(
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
        setTextColor(0xFF111827.toInt())
        setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(18), 0, dp(8))
    }

    private fun sectionBody(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(0xFF374151.toInt())
        setLineSpacing(4f, 1.05f)
        setTextIsSelectable(true)
    }
}
