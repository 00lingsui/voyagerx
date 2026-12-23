package com.buddy.voyagerx.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.buddy.voyagerx.core.VoyagerRuntime;
import com.buddy.voyagerx.util.ViewUtil;

import java.lang.ref.WeakReference;

/**
 * 悬浮层：把一个可拖动的小球与一个侧滑面板挂到宿主 Activity 的 DecorView 上。
 *
 * <p>不申请 SYSTEM_ALERT_WINDOW，直接挂在 Activity 内容树里，因此不需要任何特殊权限，
 * 也不会在 Gemini 之外的地方出现。</p>
 */
public final class OverlayController {

    private static final String TAG = "VoyagerX/UI";
    private static final String TAG_UI = "voyagerx";

    private static WeakReference<Activity> sHost;
    private static WeakReference<ViewGroup> sRoot;
    private static WeakReference<View> sBubble;
    private static WeakReference<View> sPanel;
    private static WeakReference<View> sScrim;

    private OverlayController() {
    }

    public static void attach(final Activity a, final VoyagerRuntime rt) {
        if (a == null) {
            return;
        }
        runOnUi(a, () -> {
            try {
                if (sHost != null && sHost.get() == a && sBubble != null && sBubble.get() != null) {
                    return; // 已挂载
                }
                detachNow();

                ViewGroup root = (ViewGroup) a.getWindow().getDecorView();
                sHost = new WeakReference<>(a);
                sRoot = new WeakReference<>(root);

                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewUtil.dp(a, 44), ViewUtil.dp(a, 44), Gravity.TOP | Gravity.START);
                int screenW = a.getResources().getDisplayMetrics().widthPixels;
                int screenH = a.getResources().getDisplayMetrics().heightPixels;
                lp.leftMargin = screenW - ViewUtil.dp(a, 44) - ViewUtil.dp(a, 14);
                lp.topMargin = screenH - ViewUtil.dp(a, 44) - ViewUtil.dp(a, 130);

                TextView bubble = new TextView(a);
                bubble.setText("V");
                bubble.setTextColor(Color.WHITE);
                bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                bubble.setGravity(Gravity.CENTER);
                bubble.setTag(TAG_UI);
                GradientDrawable gd = new GradientDrawable();
                gd.setShape(GradientDrawable.OVAL);
                gd.setColor(0xE6337BD6);
                bubble.setBackground(gd);
                bubble.setElevation(ViewUtil.dp(a, 6));
                bubble.setOnClickListener(v -> togglePanel(a));
                bubble.setOnTouchListener(new Dragger(lp, a));

                root.addView(bubble, lp);
                sBubble = new WeakReference<>(bubble);
            } catch (Throwable t) {
                Log.e(TAG, "attach failed", t);
            }
        });
    }

    public static void detach(final Activity a) {
        if (a == null) {
            return;
        }
        runOnUi(a, () -> detachNow());
    }

    /** 同步移除（必须在主线程调用） */
    private static void detachNow() {
        try {
            remove(sPanel);
            remove(sScrim);
            remove(sBubble);
            sPanel = null;
            sScrim = null;
            sBubble = null;
            sRoot = null;
            sHost = null;
        } catch (Throwable t) {
            Log.e(TAG, "detach failed", t);
        }
    }

    /** 关闭侧栏（面板 + 遮罩一起移除，否则遮罩会残留并挡住触摸） */
    public static void closePanel() {
        remove(sPanel);
        remove(sScrim);
        sPanel = null;
        sScrim = null;
    }

    private static void remove(WeakReference<View> ref) {
        if (ref == null) {
            return;
        }
        View v = ref.get();
        if (v == null) {
            return;
        }
        ViewGroup parent = (ViewGroup) v.getParent();
        if (parent != null) {
            parent.removeView(v);
        }
    }

    private static void togglePanel(Activity a) {
        if (sPanel != null && sPanel.get() != null) {
            closePanel();
            return;
        }
        showPanel(a);
    }

    private static void showPanel(Activity a) {
        ViewGroup root = sRoot == null ? null : sRoot.get();
        if (root == null) {
            return;
        }
        try {
            // 遮罩
            View scrim = new View(a);
            scrim.setTag(TAG_UI);
            scrim.setBackgroundColor(0x66000000);
            scrim.setOnClickListener(v -> closePanel());
            FrameLayout.LayoutParams scrimLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            root.addView(scrim, scrimLp);
            sScrim = new WeakReference<>(scrim);

            // 面板
            PanelView panel = new PanelView(a, VoyagerRuntime.get());
            int screenW = a.getResources().getDisplayMetrics().widthPixels;
            int width = Math.min(ViewUtil.dp(a, 360), (int) (screenW * 0.82f));
            FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
                    width, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
            root.addView(panel, panelLp);
            sPanel = new WeakReference<>(panel);
        } catch (Throwable t) {
            Log.e(TAG, "show panel failed", t);
        }
    }

    private static void runOnUi(Activity a, Runnable r) {
        if (a.getWindow() == null) {
            return;
        }
        a.runOnUiThread(r);
    }

    /** 拖动小球 */
    private static final class Dragger implements View.OnTouchListener {
        private final FrameLayout.LayoutParams lp;
        private final Activity a;
        private float dx;
        private float dy;
        private boolean moved;

        Dragger(FrameLayout.LayoutParams lp, Activity a) {
            this.lp = lp;
            this.a = a;
        }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dx = e.getRawX() - lp.leftMargin;
                    dy = e.getRawY() - lp.topMargin;
                    moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    moved = true;
                    int screenW = a.getResources().getDisplayMetrics().widthPixels;
                    int screenH = a.getResources().getDisplayMetrics().heightPixels;
                    lp.leftMargin = clamp((int) (e.getRawX() - dx), 0, screenW - v.getWidth());
                    lp.topMargin = clamp((int) (e.getRawY() - dy), 0, screenH - v.getHeight());
                    v.setLayoutParams(lp);
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!moved) {
                        v.performClick();
                    }
                    return true;
                default:
                    return false;
            }
        }

        private int clamp(int v, int min, int max) {
            return Math.max(min, Math.min(v, max));
        }
    }
}
