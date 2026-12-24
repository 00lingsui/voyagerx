package com.buddy.voyagerx

import android.app.Activity
import android.util.Log
import com.buddy.voyagerx.core.VoyagerRuntime
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam

/**
 * 模块入口（在 META-INF/xposed/java_init.list 中注册）。
 *
 * 本模块不依赖 Gemini 内部逆向结果：它钩的是 Android 框架层的 Activity 生命周期，
 * 通过"视图树 + 无障碍语义树"两种通用手段提取屏幕上可见的对话文本。
 * 若你用 jadx 找到了 Gemini 的类名，可写入 voyager_config.json 启用精确提取（见 README）。
 */
class VoyagerModule : XposedModule() {

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        log(
            Log.INFO,
            TAG,
            "VoyagerX attached | framework=$frameworkName v$frameworkVersion" +
                " api=$apiVersion process=${param.processName} systemServer=${param.isSystemServer}"
        )
        VoyagerRuntime.reset()
    }

    override fun onPackageLoaded(param: PackageLoadedParam) {
        if (param.packageName != TARGET_PACKAGE) return
        // 同一进程内可能加载多个 package，只处理主包一次
        if (!param.isFirstPackage) return
        installActivityHooks()
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        // 不要跨代持有 Activity / View 引用
        VoyagerRuntime.reset()
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        log(Log.INFO, TAG, "hot reloaded in ${param.processName}")
    }

    private fun installActivityHooks() {
        runCatching {
            val onResume = Activity::class.java.getDeclaredMethod("onResume")
            hook(onResume)
                .setPriority(PRIORITY_DEFAULT)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? Activity)?.let { VoyagerRuntime.get().onActivityResume(it) }
                    result
                }

            val onPause = Activity::class.java.getDeclaredMethod("onPause")
            hook(onPause)
                .setPriority(PRIORITY_LOWEST)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    (chain.thisObject as? Activity)?.let { VoyagerRuntime.get().onActivityPause(it) }
                    chain.proceed()
                }

            val onDestroy = Activity::class.java.getDeclaredMethod("onDestroy")
            hook(onDestroy)
                .setPriority(PRIORITY_LOWEST)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    (chain.thisObject as? Activity)?.let { VoyagerRuntime.get().onActivityDestroy(it) }
                    chain.proceed()
                }

            log(Log.INFO, TAG, "activity hooks installed for $TARGET_PACKAGE")
        }.onFailure { t ->
            log(Log.ERROR, TAG, "failed to install activity hooks", t)
        }
    }

    companion object {
        const val TAG = "VoyagerX"

        /** Gemini 官方 App 包名（Bard 历史包名沿用至今） */
        const val TARGET_PACKAGE = "com.google.android.apps.bard"
    }
}
