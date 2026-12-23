package com.buddy.voyagerx.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.buddy.voyagerx.core.Config;
import com.buddy.voyagerx.core.Exporter;
import com.buddy.voyagerx.core.Probe;
import com.buddy.voyagerx.core.Store;
import com.buddy.voyagerx.core.VoyagerRuntime;
import com.buddy.voyagerx.data.Models;
import com.buddy.voyagerx.util.ViewUtil;

import java.io.File;
import java.net.Uri;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 侧滑面板：时间线 / 收藏夹 / 提示词 / 导出 四个页签。
 * 全部用代码构建，不依赖 XML 与 AndroidX，模块体积小、加载快。
 */
public final class PanelView extends LinearLayout {

    private final VoyagerRuntime rt;
    private final LinearLayout mBody;
    private final LinearLayout mTabs;
    private int mTab = 0;
    private String mOpenConvId = null;
    private String mFolderFilter = "全部";

    public PanelView(Context c, VoyagerRuntime rt) {
        super(c);
        this.rt = rt;
        setOrientation(VERTICAL);
        setBackgroundColor(0xFFFAFAFA);
        setTag("voyagerx");
        setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 标题栏
        LinearLayout header = new LinearLayout(c);
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(ViewUtil.dp(c, 16), ViewUtil.dp(c, 14), ViewUtil.dp(c, 8), ViewUtil.dp(c, 8));

        TextView title = new TextView(c);
        title.setText("VoyagerX");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTextColor(0xFF1F2328);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView close = new TextView(c);
        close.setText("✕");
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        close.setTextColor(0xFF6B7280);
        close.setPadding(ViewUtil.dp(c, 12), ViewUtil.dp(c, 4), ViewUtil.dp(c, 12), ViewUtil.dp(c, 4));
        close.setOnClickListener(v -> OverlayController.closePanel());
        header.addView(close);
        addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 页签
        mTabs = new LinearLayout(c);
        mTabs.setOrientation(HORIZONTAL);
        mTabs.setPadding(ViewUtil.dp(c, 8), 0, ViewUtil.dp(c, 8), 0);
        addView(mTabs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 内容
        ScrollView scroll = new ScrollView(c);
        scroll.setFillViewport(true);
        mBody = new LinearLayout(c);
        mBody.setOrientation(VERTICAL);
        mBody.setPadding(ViewUtil.dp(c, 12), ViewUtil.dp(c, 8), ViewUtil.dp(c, 12), ViewUtil.dp(c, 24));
        scroll.addView(mBody, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        buildTabs();
        render();
    }

    // ------------------------------------------------------------------ 页签

    private void buildTabs() {
        String[] names = {"时间线", "收藏夹", "提示词", "导出"};
        mTabs.removeAllViews();
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView tab = new TextView(getContext());
            tab.setText(names[i]);
            tab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(ViewUtil.dp(getContext(), 6), ViewUtil.dp(getContext(), 8),
                    ViewUtil.dp(getContext(), 6), ViewUtil.dp(getContext(), 8));
            tab.setTextColor(i == mTab ? 0xFFFFFFFF : 0xFF4B5563);
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(ViewUtil.dp(getContext(), 14));
            gd.setColor(i == mTab ? 0xFF337BD6 : 0x00000000);
            tab.setBackground(gd);
            tab.setOnClickListener(v -> {
                mTab = idx;
                mOpenConvId = null;
                buildTabs();
                render();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            mTabs.addView(tab, lp);
        }
    }

    // ------------------------------------------------------------------ 渲染

    private void render() {
        mBody.removeAllViews();
        if (mOpenConvId != null) {
            renderDetail(mOpenConvId);
            return;
        }
        switch (mTab) {
            case 0:
                renderTimeline();
                break;
            case 1:
                renderFolders();
                break;
            case 2:
                renderPrompts();
                break;
            default:
                renderExport();
                break;
        }
    }

    /** 时间线：按天分组 */
    private void renderTimeline() {
        Store store = rt.store();
        if (store == null) {
            return;
        }
        if (store.conversations.isEmpty()) {
            hint("还没有快照。打开 Gemini 聊两句，回到这里点「抓取当前对话」；"
                    + "也可以在设置里开启「离开页面自动保存」。");
            return;
        }
        Map<String, List<Models.Conv>> groups = new LinkedHashMap<>();
        for (Models.Conv c : store.conversations) {
            String day = Exporter.dayLabel(c.updatedAt);
            List<Models.Conv> l = groups.get(day);
            if (l == null) {
                l = new ArrayList<>();
                groups.put(day, l);
            }
            l.add(c);
        }
        for (Map.Entry<String, List<Models.Conv>> e : groups.entrySet()) {
            TextView day = new TextView(getContext());
            day.setText(e.getKey());
            day.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            day.setTextColor(0xFF9CA3AF);
            day.setPadding(0, ViewUtil.dp(getContext(), 14), 0, ViewUtil.dp(getContext(), 6));
            mBody.addView(day);

            for (Models.Conv c : e.getValue()) {
                mBody.addView(convCard(c));
            }
        }
    }

    private View convCard(Models.Conv c) {
        Context ctx = getContext();
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(VERTICAL);
        card.setBackground(round(0xFFFFFFFF, 14, 0xFFE5E7EB));
        card.setPadding(ViewUtil.dp(ctx, 14), ViewUtil.dp(ctx, 12),
                ViewUtil.dp(ctx, 14), ViewUtil.dp(ctx, 12));
        card.setOnClickListener(v -> {
            mOpenConvId = c.id;
            render();
        });
        card.setOnLongClickListener(v -> {
            showConvMenu(c);
            return true;
        });

        LinearLayout line = new LinearLayout(ctx);
        line.setOrientation(HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(ctx);
        title.setText(c.title == null || c.title.isEmpty() ? "未命名对话" : c.title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTextColor(0xFF111827);
        title.setMaxLines(2);
        line.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (c.starred) {
            TextView star = new TextView(ctx);
            star.setText("★");
            star.setTextColor(0xFFF59E0B);
            star.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            line.addView(star, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (c.folder != null && !c.folder.isEmpty()) {
            TextView f = new TextView(ctx);
            f.setText("[" + c.folder + "]");
            f.setTextColor(0xFF337BD6);
            f.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            f.setPadding(ViewUtil.dp(ctx, 6), 0, 0, 0);
            line.addView(f);
        }
        card.addView(line);

        TextView meta = new TextView(ctx);
        meta.setText(Exporter.fmt(c.updatedAt) + " · " + c.size() + " 条");
        meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        meta.setTextColor(0xFF9CA3AF);
        meta.setPadding(0, ViewUtil.dp(ctx, 4), 0, 0);
        card.addView(meta);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ViewUtil.dp(ctx, 8);
        mBody.addView(card, lp);
        return card;
    }

    /** 详情：消息全文 + 操作 */
    private void renderDetail(String id) {
        Context ctx = getContext();
        Models.Conv c = rt.store() == null ? null : rt.store().findById(id);
        if (c == null) {
            mOpenConvId = null;
            render();
            return;
        }

        TextView back = new TextView(ctx);
        back.setText("‹ 返回列表");
        back.setTextColor(0xFF337BD6);
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        back.setPadding(0, 0, 0, ViewUtil.dp(ctx, 8));
        back.setOnClickListener(v -> {
            mOpenConvId = null;
            render();
        });
        mBody.addView(back);

        mBody.addView(convCard(c));

        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(HORIZONTAL);
        actions.setPadding(0, ViewUtil.dp(ctx, 10), 0, 0);
        actions.addView(btn(c.starred ? "取消星标" : "加星标", v -> {
            c.starred = !c.starred;
            rt.persistStore();
            render();
        }), weight());
        actions.addView(btn("移动到文件夹", v -> showFolderPicker(c)), weight());
        actions.addView(btn("删除", v -> {
            rt.store().remove(c.id);
            rt.persistStore();
            mOpenConvId = null;
            render();
        }), weight());
        mBody.addView(actions);

        LinearLayout exp = new LinearLayout(ctx);
        exp.setOrientation(HORIZONTAL);
        exp.setPadding(0, ViewUtil.dp(ctx, 8), 0, 0);
        exp.addView(btn("导出 MD", v -> exportMd(c)), weight());
        exp.addView(btn("导出 JSON", v -> exportJson(c)), weight());
        exp.addView(btn("导出长图", v -> exportPng(c)), weight());
        mBody.addView(exp);

        for (Models.Msg m : c.messages) {
            mBody.addView(msgView(m));
        }
    }

    private View msgView(Models.Msg m) {
        Context ctx = getContext();
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(VERTICAL);
        box.setBackground(round(m.isUser() ? 0xFFE8F0FE : 0xFFFFFFFF, 12, 0xFFE5E7EB));
        box.setPadding(ViewUtil.dp(ctx, 12), ViewUtil.dp(ctx, 10),
                ViewUtil.dp(ctx, 12), ViewUtil.dp(ctx, 10));

        TextView role = new TextView(ctx);
        role.setText(m.isUser() ? "我" : "Gemini");
        role.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        role.setTextColor(m.isUser() ? 0xFF337BD6 : 0xFF9CA3AF);
        box.addView(role);

        TextView body = new TextView(ctx);
        body.setText(m.text);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        body.setTextColor(0xFF1F2328);
        body.setPadding(0, ViewUtil.dp(ctx, 4), 0, 0);
        box.addView(body);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ViewUtil.dp(ctx, 8);
        mBody.addView(box, lp);
        return box;
    }

    /** 收藏夹：文件夹筛选 */
    private void renderFolders() {
        Context ctx = getContext();
        Store store = rt.store();
        if (store == null) {
            return;
        }
        LinearLayout chips = new LinearLayout(ctx);
        chips.setOrientation(HORIZONTAL);
        chips.setPadding(0, 0, 0, ViewUtil.dp(ctx, 6));

        List<String> names = new ArrayList<>();
        names.add("全部");
        names.add("★ 星标");
        names.addAll(store.folders);
        for (String n : names) {
            TextView chip = new TextView(ctx);
            chip.setText(n);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            boolean active = n.equals(mFolderFilter);
            chip.setTextColor(active ? 0xFFFFFFFF : 0xFF4B5563);
            chip.setBackground(round(active ? 0xFF337BD6 : 0xFFF3F4F6, 14, 0xFFE5E7EB));
            chip.setPadding(ViewUtil.dp(ctx, 12), ViewUtil.dp(ctx, 6), ViewUtil.dp(ctx, 12), ViewUtil.dp(ctx, 6));
            chip.setOnClickListener(v -> {
                mFolderFilter = n;
                render();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = ViewUtil.dp(ctx, 6);
            chips.addView(chip, lp);
        }
        mBody.addView(chips);

        TextView add = new TextView(ctx);
        add.setText("＋ 新建文件夹");
        add.setTextColor(0xFF337BD6);
        add.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        add.setPadding(ViewUtil.dp(ctx, 4), ViewUtil.dp(ctx, 10), 0, ViewUtil.dp(ctx, 4));
        add.setOnClickListener(v -> promptText("新建文件夹", "", name -> {
            rt.store().addFolder(name);
            rt.persistStore();
            mFolderFilter = name;
            render();
        }));
        mBody.addView(add);

        int shown = 0;
        for (Models.Conv c : store.conversations) {
            boolean ok;
            if ("全部".equals(mFolderFilter)) {
                ok = true;
            } else if ("★ 星标".equals(mFolderFilter)) {
                ok = c.starred;
            } else {
                ok = mFolderFilter.equals(c.folder);
            }
            if (ok) {
                mBody.addView(convCard(c));
                shown++;
            }
        }
        if (shown == 0) {
            hint("这个分组下还没有对话。");
        }
    }

    /** 提示词库 */
    private void renderPrompts() {
        Context ctx = getContext();
        Store store = rt.store();
        if (store == null) {
            return;
        }
        for (Models.Prompt p : store.prompts) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(VERTICAL);
            row.setBackground(round(0xFFFFFFFF, 12, 0xFFE5E7EB));
            row.setPadding(ViewUtil.dp(ctx, 12), ViewUtil.dp(ctx, 10),
                    ViewUtil.dp(ctx, 12), ViewUtil.dp(ctx, 10));
            row.setOnClickListener(v -> insertPrompt(p));
            row.setOnLongClickListener(v -> {
                showPromptMenu(p);
                return true;
            });

            TextView t = new TextView(ctx);
            t.setText(p.title == null || p.title.isEmpty() ? p.content : p.title);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            t.setTextColor(0xFF111827);
            t.setMaxLines(1);
            row.addView(t);

            TextView c2 = new TextView(ctx);
            c2.setText(p.content);
            c2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            c2.setTextColor(0xFF6B7280);
            c2.setMaxLines(2);
            c2.setPadding(0, ViewUtil.dp(ctx, 4), 0, 0);
            row.addView(c2);

            TextView tip = new TextView(ctx);
            tip.setText("点击插入输入框 · 长按编辑");
            tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            tip.setTextColor(0xFF9CA3AF);
            tip.setPadding(0, ViewUtil.dp(ctx, 6), 0, 0);
            row.addView(tip);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = ViewUtil.dp(ctx, 8);
            mBody.addView(row, lp);
        }

        LinearLayout ops = new LinearLayout(ctx);
        ops.setOrientation(HORIZONTAL);
        ops.setPadding(0, ViewUtil.dp(ctx, 14), 0, 0);
        ops.addView(btn("＋ 新增提示词", v -> promptText("提示词内容", "", content -> {
            Models.Prompt p = new Models.Prompt();
            p.id = UUID.randomUUID().toString();
            p.content = content;
            p.title = content.length() > 16 ? content.substring(0, 16) + "…" : content;
            rt.store().prompts.add(p);
            rt.persistStore();
            render();
        })), weight());
        ops.addView(btn("从输入框保存", v -> saveFromInput()), weight());
        mBody.addView(ops);
    }

    /** 导出页 */
    private void renderExport() {
        Context ctx = getContext();
        TextView t = new TextView(ctx);
        t.setText("导出");
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setTextColor(0xFF111827);
        t.setPadding(0, ViewUtil.dp(ctx, 4), 0, ViewUtil.dp(ctx, 8));
        mBody.addView(t);

        LinearLayout row1 = new LinearLayout(ctx);
        row1.setOrientation(HORIZONTAL);
        row1.addView(btn("抓取当前对话", v -> {
            Models.Conv c = rt.capture(true);
            if (c != null) {
                render();
            }
        }), weight());
        row1.addView(btn("导出全部 JSON", v -> {
            List<Models.Conv> all = new ArrayList<>(rt.store().conversations);
            exportJsonList(all);
        }), weight());
        mBody.addView(row1);

        LinearLayout row2 = new LinearLayout(ctx);
        row2.setOrientation(HORIZONTAL);
        row2.setPadding(0, ViewUtil.dp(ctx, 8), 0, 0);
        row2.addView(btn("导出全部 MD", v -> {
            StringBuilder sb = new StringBuilder();
            for (Models.Conv c : rt.store().conversations) {
                sb.append(Exporter.toMarkdown(c)).append("\n\n---\n\n");
            }
            Uri uri = Exporter.saveText(ctx, "voyagerx-all-" + System.currentTimeMillis() + ".md",
                    "text/markdown", sb.toString());
            toast(uri == null ? "导出失败" : "已导出：" + uri.getLastPathSegment());
        }), weight());
        row2.addView(btn("导出提示词", v -> {
            StringBuilder sb = new StringBuilder();
            for (Models.Prompt p : rt.store().prompts) {
                sb.append("## ").append(p.title).append("\n\n").append(p.content).append("\n\n");
            }
            Uri uri = Exporter.saveText(ctx, "voyagerx-prompts.md", "text/markdown", sb.toString());
            toast(uri == null ? "导出失败" : "已导出：" + uri.getLastPathSegment());
        }), weight());
        mBody.addView(row2);

        // 设置
        TextView s = new TextView(ctx);
        s.setText("设置");
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        s.setTypeface(null, android.graphics.Typeface.BOLD);
        s.setTextColor(0xFF111827);
        s.setPadding(0, ViewUtil.dp(ctx, 18), 0, ViewUtil.dp(ctx, 8));
        mBody.addView(s);

        Config cfg = rt.config();
        mBody.addView(switchRow("离开页面自动保存快照", cfg.autoSnapshot, v -> {
            cfg.autoSnapshot = v;
            rt.persistConfig();
            rt.persistStore();
        }));
        mBody.addView(switchRow("显示悬浮球", cfg.bubbleVisible, v -> {
            cfg.bubbleVisible = v;
            rt.persistConfig();
            rt.persistStore();
            toast("下次进入 Gemini 生效");
        }));
        mBody.addView(switchRow("探针模式（导出候选类名）", cfg.probe, v -> {
            cfg.probe = v;
            rt.persistConfig();
            if (v) {
                Activity a = rt.activity();
                if (a != null) {
                    File out = Probe.dump(a.getApplicationContext(), rt.dir());
                    toast(out == null ? "探针输出失败" : "已输出：" + out.getAbsolutePath());
                }
            }
        }));
        mBody.addView(switchRow("优先使用无障碍语义树", cfg.preferAccessibility, v -> {
            cfg.preferAccessibility = v;
            rt.persistConfig();
            toast("下次抓取生效");
        }));

        TextView path = new TextView(ctx);
        path.setText("数据目录：\n" + (rt.dir() == null ? "-" : rt.dir().getAbsolutePath()));
        path.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        path.setTextColor(0xFF9CA3AF);
        path.setPadding(0, ViewUtil.dp(ctx, 16), 0, 0);
        mBody.addView(path);
    }

    // ------------------------------------------------------------------ 动作

    private void insertPrompt(Models.Prompt p) {
        Activity a = rt.activity();
        if (a == null) {
            toast("没有可用界面");
            return;
        }
        View root = a.getWindow().getDecorView();
        EditText et = ViewUtil.findEditText(root);
        if (et != null) {
            et.setText(p.content);
            et.setSelection(p.content.length());
            et.requestFocus();
            InputMethodManager imm = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(et, 0);
            }
            toast("已插入输入框");
        } else {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("VoyagerX", p.content));
            }
            toast("没找到输入框，已复制到剪贴板");
        }
    }

    private void saveFromInput() {
        Activity a = rt.activity();
        if (a == null) {
            toast("没有可用界面");
            return;
        }
        EditText et = ViewUtil.findEditText(a.getWindow().getDecorView());
        if (et == null || et.getText() == null || et.getText().toString().trim().isEmpty()) {
            toast("输入框是空的");
            return;
        }
        String content = et.getText().toString().trim();
        Models.Prompt p = new Models.Prompt();
        p.id = UUID.randomUUID().toString();
        p.content = content;
        p.title = content.length() > 16 ? content.substring(0, 16) + "…" : content;
        rt.store().prompts.add(p);
        rt.persistStore();
        toast("已保存到提示词库");
        render();
    }

    private void showConvMenu(Models.Conv c) {
        String[] items = {"打开", c.starred ? "取消星标" : "加星标", "移动到文件夹",
                "导出 MD", "导出 JSON", "导出长图", "删除"};
        new AlertDialog.Builder(getContext())
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0:
                            mOpenConvId = c.id;
                            render();
                            break;
                        case 1:
                            c.starred = !c.starred;
                            rt.persistStore();
                            render();
                            break;
                        case 2:
                            showFolderPicker(c);
                            break;
                        case 3:
                            exportMd(c);
                            break;
                        case 4:
                            exportJson(c);
                            break;
                        case 5:
                            exportPng(c);
                            break;
                        default:
                            rt.store().remove(c.id);
                            rt.persistStore();
                            render();
                            break;
                    }
                })
                .show();
    }

    private void showPromptMenu(Models.Prompt p) {
        String[] items = {"插入输入框", "编辑", "复制", "删除"};
        new AlertDialog.Builder(getContext())
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0:
                            insertPrompt(p);
                            break;
                        case 1:
                            promptText("编辑提示词", p.content, content -> {
                                p.content = content;
                                p.title = content.length() > 16 ? content.substring(0, 16) + "…" : content;
                                rt.persistStore();
                                render();
                            });
                            break;
                        case 2:
                            ClipboardManager cm = (ClipboardManager)
                                    getContext().getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cm != null) {
                                cm.setPrimaryClip(ClipData.newPlainText("VoyagerX", p.content));
                            }
                            toast("已复制");
                            break;
                        default:
                            rt.store().prompts.remove(p);
                            rt.persistStore();
                            render();
                            break;
                    }
                })
                .show();
    }

    private void showFolderPicker(Models.Conv c) {
        Store store = rt.store();
        List<String> names = new ArrayList<>();
        names.addAll(store.folders);
        names.add("＋ 新建…");
        new AlertDialog.Builder(getContext())
                .setTitle("移动到文件夹")
                .setItems(names.toArray(new String[0]), (d, which) -> {
                    if (which == names.size() - 1) {
                        promptText("新建文件夹", "", name -> {
                            store.addFolder(name);
                            c.folder = name;
                            rt.persistStore();
                            render();
                        });
                    } else {
                        c.folder = names.get(which);
                        rt.persistStore();
                        render();
                    }
                })
                .show();
    }

    private void promptText(String title, String initial, java.util.function.Consumer<String> onOk) {
        Context ctx = getContext();
        EditText input = new EditText(ctx);
        input.setText(initial);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(3);
        FrameLayout wrap = new FrameLayout(ctx);
        int pad = ViewUtil.dp(ctx, 20);
        wrap.setPadding(pad, ViewUtil.dp(ctx, 10), pad, 0);
        wrap.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(ctx)
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton("确定", (d, w) -> {
                    String s = input.getText().toString().trim();
                    if (!s.isEmpty()) {
                        onOk.accept(s);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void exportMd(Models.Conv c) {
        Uri uri = Exporter.saveMarkdown(getContext(), c);
        toast(uri == null ? "导出失败" : "已导出：" + uri.getLastPathSegment());
    }

    private void exportJson(Models.Conv c) {
        List<Models.Conv> one = new ArrayList<>();
        one.add(c);
        exportJsonList(one);
    }

    private void exportJsonList(List<Models.Conv> convs) {
        Uri uri = Exporter.saveJson(getContext(), rt.store(), convs);
        toast(uri == null ? "导出失败" : "已导出：" + uri.getLastPathSegment());
    }

    private void exportPng(Models.Conv c) {
        Uri uri = Exporter.savePng(getContext(), c);
        toast(uri == null ? "导出失败" : "已导出长图：" + uri.getLastPathSegment());
    }

    // ------------------------------------------------------------------ 小工具

    private void hint(String s) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTextColor(0xFF6B7280);
        t.setPadding(0, ViewUtil.dp(getContext(), 24), 0, 0);
        mBody.addView(t);
    }

    private void toast(String s) {
        try {
            Toast.makeText(getContext(), s, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }

    private TextView btn(String label, View.OnClickListener l) {
        TextView t = new TextView(getContext());
        t.setText(label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTextColor(0xFF1F2328);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(0xFFFFFFFF, 12, 0xFFE5E7EB));
        t.setPadding(ViewUtil.dp(getContext(), 8), ViewUtil.dp(getContext(), 12),
                ViewUtil.dp(getContext(), 8), ViewUtil.dp(getContext(), 12));
        t.setOnClickListener(l);
        return t;
    }

    private LinearLayout switchRow(String label, boolean value, java.util.function.Consumer<Boolean> onChange) {
        Context ctx = getContext();
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, ViewUtil.dp(ctx, 10), 0, ViewUtil.dp(ctx, 2));

        TextView t = new TextView(ctx);
        t.setText(label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTextColor(0xFF1F2328);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView sw = new TextView(ctx);
        sw.setText(value ? "已开启" : "已关闭");
        sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        sw.setTextColor(value ? 0xFF16A34A : 0xFF9CA3AF);
        sw.setPadding(ViewUtil.dp(ctx, 12), ViewUtil.dp(ctx, 6), ViewUtil.dp(ctx, 12), ViewUtil.dp(ctx, 6));
        sw.setBackground(round(0xFFF3F4F6, 12, 0xFFE5E7EB));
        sw.setOnClickListener(v -> {
            boolean nv = !"已开启".equals(sw.getText().toString());
            sw.setText(nv ? "已开启" : "已关闭");
            sw.setTextColor(nv ? 0xFF16A34A : 0xFF9CA3AF);
            onChange.accept(nv);
        });
        row.addView(sw);
        mBody.addView(row);
        return row;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = ViewUtil.dp(getContext(), 6);
        return lp;
    }

    private GradientDrawable round(int color, int radiusDp, int strokeColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(ViewUtil.dp(getContext(), radiusDp));
        if (strokeColor != 0) {
            gd.setStroke(Math.max(1, ViewUtil.dp(getContext(), 1)), strokeColor);
        }
        return gd;
    }
}
