# AGENTS.md — voyagerx

- 项目：VoyagerX —— 原生 Android Xposed 模块（Kotlin + Gradle Kotlin DSL，对标浏览器扩展 Gemini Voyager，非官方，不联网、不读凭据）。
- 源码位于根目录 `app/src/main/kotlin/com/buddy/voyagerx/`，基于 LSPosed 现代 API 102（`io.github.libxposed:api:102.0.0`），不引入 AndroidX 与网络权限。
- 改写前先读根目录 `README.md` 了解架构设计与约束。
- 不提交：`keystore/`、`keystore.properties`、`*.jks`、`*.keystore`、`out/`、`build/`、`.gradle/`、`local.properties`、`*.zip`、`*.log`。
- 远端：`github.com/00lingsui/voyagerx`（public）。
