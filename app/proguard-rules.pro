# libxposed 注解只在编译期存在
-dontwarn io.github.libxposed.annotation.**

# 入口类名若被混淆，同步改写注册文件
-adaptresourcefilecontents META-INF/xposed/java_init.list

# 保留模块入口类及其无参构造
-keep,allowoptimization,allowobfuscation public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}
