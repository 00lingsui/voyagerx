package com.buddy.voyagerx.util;

import android.content.Context;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** 视图树相关的通用工具。全部静态、无状态，便于在 Hook 回调里直接调用。 */
public final class ViewUtil {

    private ViewUtil() {
    }

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static String className(View v) {
        return v == null ? "" : v.getClass().getName();
    }

    /** 广度优先找出所有 View（含自身） */
    public static List<View> flatten(View root, int limit) {
        List<View> out = new ArrayList<>();
        if (root == null) {
            return out;
        }
        out.add(root);
        int i = 0;
        while (i < out.size() && out.size() < limit) {
            View v = out.get(i++);
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int k = 0; k < g.getChildCount() && out.size() < limit; k++) {
                    out.add(g.getChildAt(k));
                }
            }
        }
        return out;
    }

    /** 找第一个可见的 EditText（Gemini 的输入框；Compose 界面可能找不到） */
    public static EditText findEditText(View root) {
        for (View v : flatten(root, 4000)) {
            if (v instanceof EditText && v.getVisibility() == View.VISIBLE && v.isEnabled()) {
                return (EditText) v;
            }
        }
        return null;
    }

    /**
     * 递归收集一个子树内的文本。
     * 会跳过明显的控件文案（Button / 可点击且过短的文本），减少"复制、分享、赞"这类噪声。
     */
    public static String collectText(View root, int minLen) {
        StringBuilder sb = new StringBuilder();
        List<String> seen = new ArrayList<>();
        collect(root, sb, seen, minLen);
        return sb.toString().trim();
    }

    private static void collect(View v, StringBuilder sb, List<String> seen, int minLen) {
        if (v == null || v.getVisibility() != View.VISIBLE) {
            return;
        }
        if (v instanceof TextView && !(v instanceof EditText)) {
            CharSequence cs = ((TextView) v).getText();
            String t = cs == null ? "" : cs.toString().trim();
            boolean controlLike = v.isClickable() || v instanceof android.widget.Button
                    || v instanceof android.widget.Checkable;
            if (!t.isEmpty() && !(controlLike && t.length() < minLen) && !seen.contains(t)) {
                seen.add(t);
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(t);
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                collect(g.getChildAt(i), sb, seen, minLen);
            }
        }
    }

    /** 子树中"够长的正文 TextView"数量，用于挑选对话容器 */
    public static int countBodyTexts(View root, int minLen) {
        int n = 0;
        for (View v : flatten(root, 2000)) {
            if (v instanceof TextView && !(v instanceof EditText) && v.getVisibility() == View.VISIBLE) {
                CharSequence cs = ((TextView) v).getText();
                if (cs != null && cs.toString().trim().length() >= minLen) {
                    n++;
                }
            }
        }
        return n;
    }

    /** 视图在屏幕上的矩形（用于判定气泡左右对齐） */
    public static Rect screenRect(View v) {
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        return new Rect(loc[0], loc[1], loc[0] + v.getWidth(), loc[1] + v.getHeight());
    }
}
