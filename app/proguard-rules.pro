# libxposed / xposed 注解与编译期依赖
-dontwarn io.github.libxposed.annotation.**
-dontwarn de.robv.android.xposed.**

# 入口类名若被混淆，同步改写注册文件
-adaptresourcefilecontents META-INF/xposed/java_init.list

# 保留现代 API 102 入口类
-keep,allowoptimization,allowobfuscation public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}

# 保留传统 Xposed API 82 入口类
-keep public class com.buddy.voyagerx.VoyagerLegacyModule {
    public <init>();
    public void handleLoadPackage(...);
}
