package com.buddy.voyagerx.core

import android.app.Activity
import android.content.Context
import android.util.Log
import android.widget.Toast
import com.buddy.voyagerx.VoyagerModule
import com.buddy.voyagerx.data.Conv
import com.buddy.voyagerx.data.Msg
import com.buddy.voyagerx.ui.OverlayController
import java.io.File
import java.lang.ref.WeakReference

/**
 * 运行时单例：持有当前 Activity、数据仓库、配置与悬浮层。
 * 所有对外的副作用（Toast / 改 View）都在主线程执行。
 */
class VoyagerRuntime private constructor() {

    private val lock = Any()
    private var activityRef: WeakReference<Activity>? = null
    private var storeFile: File? = null
    private var configFile: File? = null

    @Volatile
    var inited: Boolean = false
        private set

    var store: Store? = null
        private set

    var config: Config? = null
        private set

    var dir: File? = null
        private set

    val activity: Activity?
        get() = activityRef?.get()

    // ------------------------------------------------------------ lifecycle

    fun onActivityResume(activity: Activity) {
        runCatching {
            init(activity.applicationContext)
            activityRef = WeakReference(activity)
            if (config?.bubbleVisible == true) {
                OverlayController.attach(activity, this)
            } else {
                OverlayController.detach(activity)
            }
        }.onFailure { Log.e(TAG, "onActivityResume failed", it) }
    }

    fun onActivityPause(activity: Activity) {
        try {
            if (!inited) return
            if (config?.autoSnapshot == true) {
                capture(notify = false)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "onActivityPause failed", t)
        } finally {
            OverlayController.detach(activity)
        }
    }

    fun onActivityDestroy(activity: Activity) {
        OverlayController.detach(activity)
        if (this.activity === activity) {
            activityRef = null
        }
    }

    // ------------------------------------------------------------ init

    private fun init(ctx: Context) {
        synchronized(lock) {
            if (inited) return
            val dataDir = resolveDir(ctx)
            dir = dataDir
            storeFile = File(dataDir, "voyager_store.json")
            configFile = File(dataDir, "voyager_config.json")
            val loadedStore = Store.load(storeFile)
            val loadedConfig = Config.load(configFile)
            loadedStore.autoSnapshot = loadedConfig.autoSnapshot
            loadedStore.bubbleVisible = loadedConfig.bubbleVisible
            store = loadedStore
            config = loadedConfig
            inited = true
            Log.i(
                TAG,
                "init done, data dir=${dataDir.absolutePath} convs=${loadedStore.conversations.size} prompts=${loadedStore.prompts.size}"
            )
            if (loadedConfig.probe) {
                val out = Probe.dump(ctx, dataDir)
                Log.i(TAG, "probe output: ${out?.absolutePath ?: "failed"}")
            }
        }
    }

    @Synchronized
    fun persistStore() {
        val s = store ?: return
        val f = storeFile ?: return
        config?.let {
            s.autoSnapshot = it.autoSnapshot
            s.bubbleVisible = it.bubbleVisible
        }
        s.save(f)
    }

    @Synchronized
    fun persistConfig() {
        val c = config ?: return
        val f = configFile ?: return
        c.save(f)
    }

    // ------------------------------------------------------------ capture

    /**
     * 抓取当前屏幕上的对话。
     *
     * @param notify 是否弹 Toast 提示结果
     * @return 落库的 Conv；失败返回 null
     */
    fun capture(notify: Boolean): Conv? {
        val act = activity
        val currentStore = store
        if (act == null || !inited || currentStore == null) {
            Log.w(TAG, "capture skipped: no activity or not inited")
            return null
        }
        val msgs = ConversationExtractor.extract(act, config)
        if (notify) {
            Toast.makeText(act, "抓取到 ${msgs.size} 条消息", Toast.LENGTH_SHORT).show()
        }
        if (msgs.size < 2) {
            Log.w(TAG, "capture produced too few messages: ${msgs.size}")
            if (notify) {
                Toast.makeText(act, "消息太少，未保存（可开启探针模式校准类名）", Toast.LENGTH_SHORT).show()
            }
            return null
        }
        val now = System.currentTimeMillis()
        val conv = Conv(
            title = titleOf(msgs),
            createdAt = now,
            updatedAt = now,
            messages = msgs
        )
        val saved = synchronized(lock) {
            val result = currentStore.put(conv)
            persistStore()
            result
        }
        Log.i(TAG, "captured conv ${saved.id} (${saved.size} msgs): ${saved.title}")
        return saved
    }

    companion object {
        private const val TAG = VoyagerModule.TAG

        @Volatile
        private var instance: VoyagerRuntime? = null

        fun get(): VoyagerRuntime =
            instance ?: synchronized(this) {
                instance ?: VoyagerRuntime().also { instance = it }
            }

        /** 热重载 / 模块卸载时清空，避免跨代持有旧引用的 View */
        fun reset() {
            instance = null
        }

        fun resolveDir(ctx: Context): File {
            val dir = ctx.getExternalFilesDir("VoyagerX") ?: File(ctx.filesDir, "VoyagerX")
            if (!dir.exists() && !dir.mkdirs()) {
                Log.w(TAG, "cannot create data dir: ${dir.absolutePath}")
            }
            return dir
        }

        private fun titleOf(msgs: List<Msg>): String {
            val candidate = msgs.firstOrNull { it.isUser && it.text.isNotBlank() } ?: msgs.first()
            val clean = candidate.text.trim().replace('\n', ' ')
            return if (clean.length > 40) "${clean.take(40)}…" else clean
        }

        /** 判断两条快照是否属于同一次对话（供 UI 合并显示用） */
        fun sameConversation(a: Conv?, b: Conv?): Boolean {
            val firstA = a?.messages?.firstOrNull()?.text ?: return false
            val firstB = b?.messages?.firstOrNull()?.text ?: return false
            return firstA == firstB
        }
    }
}
