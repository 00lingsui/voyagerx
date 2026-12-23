package com.buddy.voyagerx.core;

import android.app.Activity;
import android.graphics.Rect;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;

import com.buddy.voyagerx.VoyagerModule;
import com.buddy.voyagerx.data.Models;
import com.buddy.voyagerx.util.ViewUtil;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * 对话提取器。
 *
 * <p>Gemini App 的内部实现（尤其是 Compose 化之后）随时会变，因此这里不绑定任何具体类名，
 * 而是并行跑两条通用策略，取消息更多的一条：</p>
 * <ol>
 *   <li>视图树：挑出"包含最多长文本子节点"的 ViewGroup 当作对话列表，逐个子项取文本；</li>
 *   <li>无障碍语义树：通过 AccessibilityNodeProvider 读叶子节点文本（Compose 也能读）。</li>
 * </ol>
 * 若你在 voyager_config.json 里填入了 jadx 查到的类名，则优先按类名精确匹配。
 */
public final class ConversationExtractor {

    private static final String TAG = VoyagerModule.TAG;
    private static final int MAX_NODES = 4000;
    private static final int MAX_MESSAGES = 400;

    private ConversationExtractor() {
    }

    public static List<Models.Msg> extract(Activity a, Config cfg) {
        View root = a == null ? null : (a.getWindow() == null ? null : a.getWindow().getDecorView());
        if (root == null) {
            return new ArrayList<>();
        }
        Config c = cfg == null ? new Config() : cfg;

        List<Models.Msg> byView = new ArrayList<>();
        List<Models.Msg> byA11y = new ArrayList<>();
        try {
            byView = collectByViewTree(root, c);
        } catch (Throwable t) {
            Log.w(TAG, "view-tree extraction failed", t);
        }
        try {
            byA11y = collectByAccessibility(root, c);
        } catch (Throwable t) {
            Log.w(TAG, "accessibility extraction failed", t);
        }

        Log.i(TAG, "extract candidates: view=" + byView.size() + " a11y=" + byA11y.size());
        List<Models.Msg> best;
        if (c.preferAccessibility) {
            best = byA11y.size() >= byView.size() ? byA11y : byView;
        } else {
            best = byView.size() >= byA11y.size() ? byView : byA11y;
        }
        return dedupe(best);
    }

    // ------------------------------------------------------------ 策略一：视图树

    private static List<Models.Msg> collectByViewTree(View root, Config cfg) {
        ViewGroup container = pickContainer(root, cfg);
        if (container == null) {
            return new ArrayList<>();
        }
        // 容器只有 1 个孩子时（例如外层包了一层 SwipeRefreshLayout），往下钻
        int guard = 0;
        while (container.getChildCount() == 1 && container.getChildAt(0) instanceof ViewGroup && guard++ < 6) {
            container = (ViewGroup) container.getChildAt(0);
        }

        Rect cr = ViewUtil.screenRect(container);
        int screenW = root.getResources().getDisplayMetrics().widthPixels;
        List<Models.Msg> out = new ArrayList<>();
        for (int i = 0; i < container.getChildCount() && out.size() < MAX_MESSAGES; i++) {
            View child = container.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            if (isOwnUi(child)) {
                continue;
            }
            if (!cfg.itemClass.isEmpty() && !ViewUtil.className(child).contains(cfg.itemClass)) {
                continue;
            }
            String text = ViewUtil.collectText(child, cfg.minTextLength);
            if (text.length() < 2) {
                continue;
            }
            out.add(new Models.Msg(roleOf(child, container, cr, screenW, cfg), text));
        }
        return out;
    }

    /** 选出最像"对话列表"的 ViewGroup：正文 TextView 多 + 层级深 */
    private static ViewGroup pickContainer(View root, Config cfg) {
        ViewGroup best = null;
        int bestScore = 0;
        for (View v : ViewUtil.flatten(root, MAX_NODES)) {
            if (!(v instanceof ViewGroup)) {
                continue;
            }
            ViewGroup g = (ViewGroup) v;
            if (isOwnUi(g) || g.getChildCount() < 2) {
                continue;
            }
            if (!cfg.containerClass.isEmpty() && !ViewUtil.className(g).contains(cfg.containerClass)) {
                continue;
            }
            int bodies = ViewUtil.countBodyTexts(g, cfg.minTextLength);
            if (bodies < 2) {
                continue;
            }
            int depth = depthOf(g);
            int score = bodies * 10 + depth;
            if (score > bestScore) {
                bestScore = score;
                best = g;
            }
        }
        if (best != null) {
            Log.i(TAG, "container picked: " + ViewUtil.className(best) + " score=" + bestScore);
        }
        return best;
    }

    private static int depthOf(View v) {
        int d = 0;
        while (v.getParent() instanceof View) {
            v = (View) v.getParent();
            d++;
            if (d > 40) {
                break;
            }
        }
        return d;
    }

    /**
     * 角色判定：优先用配置的类名；否则按几何启发式——
     * 用户气泡通常较窄且靠右，模型回答通常接近满宽。
     */
    private static String roleOf(View child, ViewGroup container, Rect cr, int screenW, Config cfg) {
        String cls = ViewUtil.className(child);
        if (!cfg.userClass.isEmpty() && cls.contains(cfg.userClass)) {
            return "user";
        }
        if (!cfg.modelClass.isEmpty() && cls.contains(cfg.modelClass)) {
            return "model";
        }
        Rect vr = ViewUtil.screenRect(child);
        int cw = cr.width();
        if (cw <= 0) {
            cw = screenW;
        }
        boolean narrow = vr.width() < cw * 0.82f;
        float centerInContainer = vr.centerX() - cr.left;
        return (narrow && centerInContainer > cw * 0.5f) ? "user" : "model";
    }

    // ------------------------------------------------------------ 策略二：无障碍语义树

    private static List<Models.Msg> collectByAccessibility(View root, Config cfg) {
        List<Models.Msg> out = new ArrayList<>();
        try {
            Method getProvider = View.class.getMethod("getAccessibilityNodeProvider");
            Object provider = getProvider.invoke(root);
            if (provider == null) {
                return out;
            }
            Method create = provider.getClass().getMethod("createAccessibilityNodeInfo", int.class);
            AccessibilityNodeInfo node = (AccessibilityNodeInfo) create.invoke(provider, -1);
            if (node == null) {
                return out;
            }
            int screenW = root.getResources().getDisplayMetrics().widthPixels;
            walkA11y(node, out, 0, screenW, cfg);
        } catch (Throwable t) {
            Log.w(TAG, "a11y provider unavailable", t);
        }
        return out;
    }

    private static void walkA11y(AccessibilityNodeInfo node, List<Models.Msg> out,
                                 int depth, int screenW, Config cfg) {
        if (node == null || depth > 24 || out.size() >= MAX_MESSAGES) {
            return;
        }
        CharSequence cs = node.getText();
        String t = cs == null ? "" : cs.toString().trim();
        if (!t.isEmpty() && node.getChildCount() == 0 && t.length() >= cfg.minTextLength) {
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            boolean narrow = r.width() < screenW * 0.82f;
            boolean right = screenW <= 0 || r.centerX() > screenW * 0.5f;
            out.add(new Models.Msg((narrow && right) ? "user" : "model", t));
        }
        int n = node.getChildCount();
        for (int i = 0; i < n && out.size() < MAX_MESSAGES; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                walkA11y(child, out, depth + 1, screenW, cfg);
            }
        }
    }

    // ------------------------------------------------------------ 清洗

    private static List<Models.Msg> dedupe(List<Models.Msg> in) {
        List<Models.Msg> out = new ArrayList<>();
        String prev = null;
        for (Models.Msg m : in) {
            if (m == null || m.text == null) {
                continue;
            }
            String t = m.text.trim();
            if (t.isEmpty()) {
                continue;
            }
            // 父节点文本包含子节点文本时会被重复收集，这里去掉被包含的短项
            if (prev != null && (prev.contains(t) || t.equals(prev))) {
                continue;
            }
            prev = t;
            out.add(m);
        }
        return out;
    }

    /** 排除本模块自己注入的悬浮层，避免把面板文案当成对话（需沿父链向上找） */
    static boolean isOwnUi(View v) {
        View cur = v;
        int guard = 0;
        while (cur != null && guard++ < 60) {
            if ("voyagerx".equals(cur.getTag())) {
                return true;
            }
            cur = cur.getParent() instanceof View ? (View) cur.getParent() : null;
        }
        return false;
    }
}
