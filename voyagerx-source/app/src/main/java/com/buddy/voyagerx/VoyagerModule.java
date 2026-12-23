package com.buddy.voyagerx;

import android.app.Activity;
import android.util.Log;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam;
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam;

import com.buddy.voyagerx.core.VoyagerRuntime;

/**
 * 模块入口（在 META-INF/xposed/java_init.list 中注册）。
 *
 * <p>本模块不依赖 Gemini 内部逆向结果：它钩的是 Android 框架层的 Activity 生命周期，
 * 通过"视图树 + 无障碍语义树"两种通用手段提取屏幕上可见的对话文本。
 * 若你用 jadx 找到了 Gemini 的类名，可写入 voyager_config.json 启用精确提取（见 README）。</p>
 */
public final class VoyagerModule extends XposedModule {

    public static final String TAG = "VoyagerX";

    /** Gemini 官方 App 包名（Bard 历史包名沿用至今） */
    public static final String TARGET_PACKAGE = "com.google.android.apps.bard";

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        log(Log.INFO, TAG, "VoyagerX attached | framework=" + getFrameworkName()
                + " v" + getFrameworkVersion()
                + " api=" + getApiVersion()
                + " process=" + param.getProcessName()
                + " systemServer=" + param.isSystemServer());
        VoyagerRuntime.reset();
    }

    @Override
    public void onPackageLoaded(PackageLoadedParam param) {
        String pkg = param.getPackageName();
        if (!TARGET_PACKAGE.equals(pkg)) {
            return;
        }
        // 同一进程内可能加载多个 package，只处理主包一次
        if (!param.isFirstPackage()) {
            return;
        }
        installActivityHooks();
    }

    @Override
    public boolean onHotReloading(HotReloadingParam param) {
        // 不要跨代持有 Activity / View 引用
        VoyagerRuntime.reset();
        return true;
    }

    @Override
    public void onHotReloaded(HotReloadedParam param) {
        log(Log.INFO, TAG, "hot reloaded in " + param.getProcessName());
    }

    private void installActivityHooks() {
        try {
            Method onResume = Activity.class.getDeclaredMethod("onResume");
            hook(onResume)
                    .setPriority(PRIORITY_DEFAULT)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        VoyagerRuntime.get().onActivityResume((Activity) chain.getThisObject());
                        return result;
                    });

            Method onPause = Activity.class.getDeclaredMethod("onPause");
            hook(onPause)
                    .setPriority(PRIORITY_LOWEST)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        VoyagerRuntime.get().onActivityPause((Activity) chain.getThisObject());
                        return chain.proceed();
                    });

            Method onDestroy = Activity.class.getDeclaredMethod("onDestroy");
            hook(onDestroy)
                    .setPriority(PRIORITY_LOWEST)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        VoyagerRuntime.get().onActivityDestroy((Activity) chain.getThisObject());
                        return chain.proceed();
                    });

            log(Log.INFO, TAG, "activity hooks installed for " + TARGET_PACKAGE);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "failed to install activity hooks", t);
        }
    }
}
