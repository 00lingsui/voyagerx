package com.buddy.voyagerx.core;

import android.app.Activity;
import android.content.Context;
import android.util.Log;
import android.widget.Toast;

import com.buddy.voyagerx.VoyagerModule;
import com.buddy.voyagerx.data.Models;
import com.buddy.voyagerx.ui.OverlayController;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.List;

/**
 * 运行时单例：持有当前 Activity、数据仓库、配置与悬浮层。
 * 所有对外的副作用（Toast / 改 View）都在主线程执行。
 */
public final class VoyagerRuntime {

    private static final String TAG = VoyagerModule.TAG;
    private static final long MERGE_WINDOW_MS = 30 * 60 * 1000L;

    private static volatile VoyagerRuntime sInstance;

    private final Object mLock = new Object();
    private WeakReference<Activity> mActivity;
    private Store mStore;
    private Config mConfig;
    private File mDir;
    private File mStoreFile;
    private File mConfigFile;
    private volatile boolean mInited;

    private VoyagerRuntime() {
    }

    public static VoyagerRuntime get() {
        if (sInstance == null) {
            synchronized (VoyagerRuntime.class) {
                if (sInstance == null) {
                    sInstance = new VoyagerRuntime();
                }
            }
        }
        return sInstance;
    }

    /** 热重载 / 模块卸载时清空，避免跨代持有旧引用的 View */
    public static void reset() {
        sInstance = null;
    }

    // ------------------------------------------------------------ lifecycle

    public void onActivityResume(Activity a) {
        try {
            init(a.getApplicationContext());
            mActivity = new WeakReference<>(a);
            if (mConfig.bubbleVisible) {
                OverlayController.attach(a, this);
            } else {
                OverlayController.detach(a);
            }
        } catch (Throwable t) {
            Log.e(TAG, "onActivityResume failed", t);
        }
    }

    public void onActivityPause(Activity a) {
        try {
            if (!mInited) {
                return;
            }
            if (mConfig != null && mConfig.autoSnapshot) {
                capture(false);
            }
        } catch (Throwable t) {
            Log.e(TAG, "onActivityPause failed", t);
        } finally {
            OverlayController.detach(a);
        }
    }

    public void onActivityDestroy(Activity a) {
        OverlayController.detach(a);
        Activity cur = activity();
        if (cur == a) {
            mActivity = null;
        }
    }

    // ------------------------------------------------------------ init

    private void init(Context ctx) {
        synchronized (mLock) {
            if (mInited) {
                return;
            }
            mDir = resolveDir(ctx);
            mStoreFile = new File(mDir, "voyager_store.json");
            mConfigFile = new File(mDir, "voyager_config.json");
            mStore = Store.load(mStoreFile);
            mConfig = Config.load(mConfigFile);
            mStore.autoSnapshot = mConfig.autoSnapshot;
            mStore.bubbleVisible = mConfig.bubbleVisible;
            mInited = true;
            Log.i(TAG, "init done, data dir=" + mDir.getAbsolutePath()
                    + " convs=" + mStore.conversations.size()
                    + " prompts=" + mStore.prompts.size());
            if (mConfig.probe) {
                File out = Probe.dump(ctx, mDir);
                Log.i(TAG, "probe output: " + (out == null ? "failed" : out.getAbsolutePath()));
            }
        }
    }

    public static File resolveDir(Context ctx) {
        File ext = ctx.getExternalFilesDir("VoyagerX");
        if (ext == null) {
            ext = new File(ctx.getFilesDir(), "VoyagerX");
        }
        if (!ext.exists() && !ext.mkdirs()) {
            Log.w(TAG, "cannot create data dir: " + ext.getAbsolutePath());
        }
        return ext;
    }

    // ------------------------------------------------------------ accessors

    public boolean inited() {
        return mInited;
    }

    public Store store() {
        return mStore;
    }

    public Config config() {
        return mConfig;
    }

    public File dir() {
        return mDir;
    }

    public Activity activity() {
        return mActivity == null ? null : mActivity.get();
    }

    public synchronized void persistStore() {
        if (mStore != null && mStoreFile != null) {
            mStore.autoSnapshot = mConfig.autoSnapshot;
            mStore.bubbleVisible = mConfig.bubbleVisible;
            mStore.save(mStoreFile);
        }
    }

    public synchronized void persistConfig() {
        if (mConfig != null && mConfigFile != null) {
            mConfig.save(mConfigFile);
        }
    }

    // ------------------------------------------------------------ capture

    /**
     * 抓取当前屏幕上的对话。
     *
     * @param notify 是否弹 Toast 提示结果
     * @return 落库的 Conv；失败返回 null
     */
    public Models.Conv capture(boolean notify) {
        Activity a = activity();
        if (a == null || !mInited) {
            Log.w(TAG, "capture skipped: no activity or not inited");
            return null;
        }
        List<Models.Msg> msgs = ConversationExtractor.extract(a, mConfig);
        if (notify) {
            Toast.makeText(a, "抓取到 " + msgs.size() + " 条消息", Toast.LENGTH_SHORT).show();
        }
        if (msgs.size() < 2) {
            Log.w(TAG, "capture produced too few messages: " + msgs.size());
            if (notify) {
                Toast.makeText(a, "消息太少，未保存（可开启探针模式校准类名）", Toast.LENGTH_SHORT).show();
            }
            return null;
        }
        Models.Conv c = new Models.Conv();
        c.title = titleOf(msgs);
        c.createdAt = System.currentTimeMillis();
        c.updatedAt = c.createdAt;
        c.messages = msgs;
        Models.Conv saved;
        synchronized (mLock) {
            saved = mStore.put(c);
            persistStore();
        }
        Log.i(TAG, "captured conv " + saved.id + " (" + saved.size() + " msgs): " + saved.title);
        return saved;
    }

    private static String titleOf(List<Models.Msg> msgs) {
        for (Models.Msg m : msgs) {
            if (m.isUser() && m.text != null && m.text.trim().length() > 0) {
                String t = m.text.trim().replace('\n', ' ');
                return t.length() > 40 ? t.substring(0, 40) + "…" : t;
            }
        }
        String t = msgs.get(0).text.trim().replace('\n', ' ');
        return t.length() > 40 ? t.substring(0, 40) + "…" : t;
    }

    /** 判断两条快照是否属于同一次对话（供 UI 合并显示用） */
    public static boolean sameConversation(Models.Conv a, Models.Conv b) {
        if (a == null || b == null || a.messages.isEmpty() || b.messages.isEmpty()) {
            return false;
        }
        return a.messages.get(0).text.equals(b.messages.get(0).text);
    }
}
