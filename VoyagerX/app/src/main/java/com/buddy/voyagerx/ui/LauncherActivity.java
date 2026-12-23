package com.buddy.voyagerx.ui;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.buddy.voyagerx.util.ViewUtil;

/**
 * 唯一带图标的 Activity：安装后点开它，可以确认模块状态与使用方式。
 * 真正的功能面板在 Gemini App 内部（悬浮球唤起）。
 */
public final class LauncherActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("VoyagerX");

        ScrollView scroll = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ViewUtil.dp(this, 20), ViewUtil.dp(this, 24),
                ViewUtil.dp(this, 20), ViewUtil.dp(this, 24));

        box.addView(title("VoyagerX"));
        box.addView(body("Gemini Android 端本地增强模块。界面上的悬浮球由模块注入到 Gemini 内部，"
                + "点它打开侧栏：时间线 / 收藏夹 / 提示词 / 导出。"));

        box.addView(title("怎么用"));
        box.addView(body("1. 在 LSPosed（或 Zygisk+LSPosed）里启用本模块，作用域勾选「Gemini」。\n"
                + "2. 强制停止并重开 Gemini，右下角会出现一个蓝色 V 悬浮球。\n"
                + "3. 点悬浮球 → 侧栏里点「抓取当前对话」即可保存快照。\n"
                + "4. 导出走系统下载目录：Download/VoyagerX（长图在 Pictures/VoyagerX）。"));

        box.addView(title("数据在哪"));
        box.addView(body("全部数据只存在本机，不联网、不申请网络权限。\n"
                + "数据目录：Android/data/com.google.android.apps.bard/files/VoyagerX\n"
                + "里面 voyager_store.json 是对话/提示词/文件夹，voyager_config.json 是配置，"
                + "probe_classes.txt 是探针输出。"));

        box.addView(title("提不出对话？"));
        box.addView(body("Gemini 的界面改版后，通用提取可能失效。打开侧栏「导出 → 探针模式」，"
                + "再到 jadx 里搜索 probe_classes.txt 里的候选类名，"
                + "把命中项填进 voyager_config.json 的 containerClass / itemClass / "
                + "userClass / modelClass，即可切到精确提取。"));

        box.addView(title("免责声明"));
        box.addView(body("非官方项目，与 Google 无任何关联。仅处理你自己设备上可见的界面文本，"
                + "不读取账号凭据、不注入网络请求。"));

        scroll.addView(box, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private TextView title(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        t.setTextColor(0xFF111827);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(0, ViewUtil.dp(this, 18), 0, ViewUtil.dp(this, 8));
        return t;
    }

    private TextView body(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTextColor(0xFF374151);
        t.setLineSpacing(4f, 1.05f);
        t.setTextIsSelectable(true);
        return t;
    }
}
