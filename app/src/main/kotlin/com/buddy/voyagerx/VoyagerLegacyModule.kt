package com.buddy.voyagerx

import android.app.Activity
import android.util.Log
import com.buddy.voyagerx.core.VoyagerRuntime
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 传统 Xposed / LSPosed 1.8~1.10 API 82/93 兼容入口（在 assets/xposed_init 中注册）。
 * 与现代 API 102 的 [VoyagerModule] 完全隔离，在不同框架版本下各走各的入口。
 */
class VoyagerLegacyModule : IXposedHookLoadPackage {

    private val hooksInstalled = AtomicBoolean(false)

    override fun handleLoadPackage(lpparam: LoadPackageParam) {
        val pkg = lpparam.packageName
        if (pkg !in VoyagerModule.TARGET_PACKAGES) return
        if (!hooksInstalled.compareAndSet(false, true)) return

        runCatching {
            val onResume = Activity::class.java.getDeclaredMethod("onResume").apply { isAccessible = true }
            XposedBridge.hookMethod(onResume, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? Activity)?.let { VoyagerRuntime.get().onActivityResume(it) }
                }
            })

            val onPause = Activity::class.java.getDeclaredMethod("onPause").apply { isAccessible = true }
            XposedBridge.hookMethod(onPause, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? Activity)?.let { VoyagerRuntime.get().onActivityPause(it) }
                }
            })

            val onDestroy = Activity::class.java.getDeclaredMethod("onDestroy").apply { isAccessible = true }
            XposedBridge.hookMethod(onDestroy, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? Activity)?.let { VoyagerRuntime.get().onActivityDestroy(it) }
                }
            })

            val onFocus = Activity::class.java.getDeclaredMethod("onWindowFocusChanged", Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }
            XposedBridge.hookMethod(onFocus, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val act = param.thisObject as? Activity ?: return
                    val hasFocus = param.args?.firstOrNull() as? Boolean ?: false
                    if (hasFocus) {
                        VoyagerRuntime.get().onActivityWindowFocusChanged(act, true)
                    }
                }
            })

            Log.i(VoyagerModule.TAG, "activity hooks installed (Legacy API82) for $pkg proc=${lpparam.processName}")
        }.onFailure { t ->
            hooksInstalled.set(false)
            Log.e(VoyagerModule.TAG, "failed to install legacy activity hooks", t)
        }
    }
}
