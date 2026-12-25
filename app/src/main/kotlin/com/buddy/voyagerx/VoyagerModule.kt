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
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 现代 libxposed API 102 入口（在 META-INF/xposed/java_init.list 中注册）。
 *
 * 注意：Android 端 Gemini 图标（com.google.android.apps.bard）只是启动壳，
 * 真正的对话界面运行在 Google App（com.google.android.googlequicksearchbox）进程内，
 * 因此两个包名都会被挂钩。
 */
class VoyagerModule : XposedModule() {

    private val hooksInstalled = AtomicBoolean(false)

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        log(
            Log.INFO,
            TAG,
            "VoyagerX(API102) attached | framework=$frameworkName v$frameworkVersion" +
                " api=$apiVersion process=${param.processName} systemServer=${param.isSystemServer}"
        )
        hooksInstalled.set(false)
        VoyagerRuntime.reset()
    }

    override fun onPackageLoaded(param: PackageLoadedParam) {
        val pkg = param.packageName
        if (pkg !in TARGET_PACKAGES) return
        if (!hooksInstalled.compareAndSet(false, true)) return
        installActivityHooks(pkg)
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        hooksInstalled.set(false)
        VoyagerRuntime.reset()
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        log(Log.INFO, TAG, "hot reloaded in ${param.processName}")
    }

    private fun installActivityHooks(pkg: String) {
        runCatching {
            val onResume = Activity::class.java.getDeclaredMethod("onResume").apply { isAccessible = true }
            hook(onResume)
                .setPriority(PRIORITY_DEFAULT)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? Activity)?.let { VoyagerRuntime.get().onActivityResume(it) }
                    result
                }

            val onPause = Activity::class.java.getDeclaredMethod("onPause").apply { isAccessible = true }
            hook(onPause)
                .setPriority(PRIORITY_LOWEST)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    (chain.thisObject as? Activity)?.let { VoyagerRuntime.get().onActivityPause(it) }
                    chain.proceed()
                }

            val onDestroy = Activity::class.java.getDeclaredMethod("onDestroy").apply { isAccessible = true }
            hook(onDestroy)
                .setPriority(PRIORITY_LOWEST)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    (chain.thisObject as? Activity)?.let { VoyagerRuntime.get().onActivityDestroy(it) }
                    chain.proceed()
                }

            val onFocus = Activity::class.java.getDeclaredMethod("onWindowFocusChanged", Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }
            hook(onFocus)
                .setPriority(PRIORITY_DEFAULT)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    val act = chain.thisObject as? Activity
                    val hasFocus = chain.args.firstOrNull() as? Boolean ?: false
                    if (act != null && hasFocus) {
                        VoyagerRuntime.get().onActivityWindowFocusChanged(act, true)
                    }
                    result
                }

            log(Log.INFO, TAG, "activity hooks installed (API102) for $pkg")
        }.onFailure { t ->
            hooksInstalled.set(false)
            log(Log.ERROR, TAG, "failed to install activity hooks", t)
        }
    }

    companion object {
        const val TAG = "VoyagerX"

        /** Gemini 启动壳 + 实际承载 Gemini 界面的 Google App */
        val TARGET_PACKAGES = setOf(
            "com.google.android.apps.bard",
            "com.google.android.googlequicksearchbox"
        )
    }
}
