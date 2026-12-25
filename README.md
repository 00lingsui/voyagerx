# GemDock — Gemini Android 原生侧栏增强模块（Xposed）

对标浏览器扩展 **Gemini Voyager** 的 Android 端实现（包名保留 `com.buddy.voyagerx`）：用 LSPosed 把贴边细线与增强侧栏**注入 Gemini 内部**，
提供 **对话时间线搜索 / 收藏夹与文件夹管理 / 提示词变量模板 / 导出（MD·JSON·长图）与一键分享 / 深浅色模式自适应**。

> 非官方项目，与 Google 无任何关联。只处理你自己屏幕上可见的界面文本，不读账号凭据、不改网络请求、**不联网**（APK 未声明 INTERNET 权限）。

---

## 1. 关键设计决定（先看这段，能省你很多时间）

浏览器扩展可以直接读写 DOM，所以 Voyager 的功能很好做；**原生 App 没有 DOM**，
如果按常规 Xposed 模块的思路去逆向 Gemini 的内部类名，会立刻陷入两个坑：

1. Gemini App 迭代极快，混淆类名随时变，Hook 立刻失效；
2. 你必须先有 jadx 出来的类名才能写代码，否则模块根本没法开工。

所以 GemDock 走的是**另一条路**：

| 维度 | 做法 |
|---|---|
| 钩子对象 | 只钩 `android.app.Activity` 的 `onResume/onPause/onDestroy/onWindowFocusChanged`（框架层，永不变） |
| 宿主进程 | 同时挂载 Google App（`com.google.android.googlequicksearchbox`）与 Gemini 启动壳（`com.google.android.apps.bard`），双 API 兼容（现代 libxposed API 102 + 传统 API 82/93） |
| 提取对话 | 两条通用策略并行，取结果更多的一条：<br>① **视图树**：找出"含最多长文本子节点"的 ViewGroup 当对话列表；<br>② **无障碍语义树**：`AccessibilityNodeProvider` 读叶子节点文本（Jetpack Compose 界面也读得到） |
| 角色判定 | 几何启发式：气泡窄且靠右 → 用户；接近满宽 → 模型。可在配置里用类名强制指定 |
| UI 注入 | 直接 `addView` 到宿主 DecorView，贴边显示为纤细圆角竖线，**不申请悬浮窗权限**，自动适配系统深浅色模式 |
| 精度不够时 | 打开**探针模式**导出候选类名/资源 id，你在 jadx 里搜到后填进 `voyager_config.json`，即从"启发式"切到"精确" |

代价是：**长图导出是文本重排版，不是原界面截图**（Compose 界面无法可靠整屏截取）。
好处是：**今天就能编译能跑**，不用等逆向。

---

## 2. 功能清单

| 功能 | 说明 |
|---|---|
| 对话时间线 + 搜索 | 按天分组的历史对话，支持关键词实时搜索、重命名、点击单条消息复制，离开页面自动保存 |
| 收藏 / 文件夹 | 加星标、自建与长按删除自定义文件夹、横向滚动筛选 |
| 导出与一键分享 | Markdown / JSON / **长图 PNG**（900px 宽，自动换行），支持系统一键分享文本或长图 |
| 提示词变量模板 | 支持 `{主题}` / `{语言}` 等变量占位符弹窗填空，一键插入 Gemini 输入框或从输入框保存 |

导出落盘位置：文本 → `Download/GemDock/`，长图 → `Pictures/GemDock/`（Android 10+ 走 MediaStore，无需存储权限）。

---

## 3. 目录结构

```
voyagerx/
├── settings.gradle.kts / build.gradle.kts / gradle.properties
├── app/
│   ├── build.gradle.kts                 # Kotlin + compileOnly io.github.libxposed:api:102.0.0
│   ├── proguard-rules.pro
│   └── src/main/
│       ├── AndroidManifest.xml          # 无 INTERNET 权限
│       ├── res/values/strings.xml
│       ├── resources/META-INF/xposed/   # ← LSPosed 认这三个文件
│       │   ├── module.prop
│       │   ├── java_init.list
│       │   └── scope.list
│       └── kotlin/com/buddy/voyagerx/
│           ├── VoyagerModule.kt         # 入口：钩 Activity 生命周期
│           ├── core/
│           │   ├── VoyagerRuntime.kt    # 运行时单例：当前 Activity / 数据 / 悬浮层
│           │   ├── Store.kt             # 单文件 JSON 仓库（对话/提示词/文件夹）
│           │   ├── Config.kt            # voyager_config.json
│           │   ├── ConversationExtractor.kt  # 两条提取策略
│           │   ├── Exporter.kt          # MD / JSON / 长图渲染与落盘
│           │   └── Probe.kt             # 探针：导出候选类名与 R.id
│           ├── data/Models.kt
│           ├── util/ViewUtil.kt
│           └── ui/
│               ├── OverlayController.kt # 悬浮球 + 遮罩
│               ├── PanelView.kt         # 四页签侧栏
│               └── LauncherActivity.kt  # 说明页（唯一带图标的界面）
├── sample-config/
└── scripts/cloud-build.sh
```

**技术栈：Kotlin + Gradle Kotlin DSL + LSPosed 现代 API 102**（`io.github.libxposed:api:102.0.0`）。
注意 API 102 起**禁止再调用老版 `de.robv.android.xposed`**，本模块全部用新式 `hook(…).intercept { chain -> … }` 写法。

---

## 4. 构建

### 4.1 用 Android Studio（最省事）

1. Android Studio → Open → 选仓库根目录；
2. 等 Gradle Sync 完成（需要 JDK 17+，AGP 8.5.2 / Kotlin 2.0.21）；
3. Build → Build Bundle(s) / APK(s) → Build APK(s)；
4. 产物在 `app/build/outputs/apk/debug/app-debug.apk`。

### 4.2 命令行

```bash
# 需要：JDK 17+、Android SDK Platform 35、Build-Tools 35
export ANDROID_HOME=/path/to/Android/Sdk
gradle assembleDebug
# 或使用构建脚本
bash build.sh
```

### 4.3 云端编译（GitHub Actions）

仓库根目录包含 `.github/workflows/build-apk.yml`，推送到 `main` 或手动触发 workflow 即可在云端自动构建 debug + release APK 并上传 artifact（`voyagerx-apks` 与 `voyagerx-keystore`）。

> `keystore/` 与 `keystore.properties` 已写入 `.gitignore`，签名材料不会进仓库。

---

## 5. 安装与启用

1. 安装对应架构的 APK（主流手机选 `app-arm64-v8a-release.apk`）；
2. LSPosed → 模块 → 启用 **VoyagerX**，作用域**同时勾选**：
   - **Google**（`com.google.android.googlequicksearchbox`）—— **必选**，Android 端 Gemini 的实际对话界面运行在 Google App 进程内；
   - **Gemini**（`com.google.android.apps.bard`）—— 启动壳；
3. **强制停止 Google 和 Gemini** 后再重新打开 Gemini（否则不生效）；
4. Gemini 内右下角出现蓝色 **V** 悬浮球，点开即出侧栏。

> 本模块同时内置 **LSPosed 现代 API 102**（`META-INF/xposed/`）与 **传统 Xposed API 82/93**（`assets/xposed_init`）双入口，兼容各版本 LSPosed / LSPatch。

---

## 6. 校准指南（提取不到对话时按这个走）

1. 侧栏 → **导出** 页 → 打开「**探针模式**」→ 提示里会给出输出路径：
   `Android/data/com.google.android.apps.bard/files/VoyagerX/probe_classes.txt`
2. 用 jadx 打开 Gemini APK，搜 `probe_classes.txt` 里的候选（重点找 `MessageItem`、`ChatAdapter`、`UserBubble`、`ComposerInput` 一类）；
3. 把命中结果填进同目录的 `voyager_config.json`：

```json
{
  "autoSnapshot": true,
  "bubbleVisible": true,
  "probe": false,
  "preferAccessibility": false,
  "containerClass": "androidx.recyclerview.widget.RecyclerView",
  "itemClass": "MessageItem",
  "userClass": "UserMessageView",
  "modelClass": "ModelMessageView",
  "inputClass": "",
  "minTextLength": 12
}
```

| 字段 | 作用 |
|---|---|
| `containerClass` | 对话列表容器类名关键字（留空=自动挑选） |
| `itemClass` | 单条消息 View 类名关键字（留空=不过滤） |
| `userClass` / `modelClass` | 命中即判定为"我"或"Gemini"，比几何启发式准 |
| `preferAccessibility` | Compose 界面建议开：优先读无障碍语义树 |
| `minTextLength` | 低于此长度的文本视为 UI 文案丢弃（过滤"复制/分享/赞"） |

4. 强制停止并重开 Gemini。

---

## 7. 数据与隐私

| 项 | 说明 |
|---|---|
| 存储位置 | `Android/data/com.google.android.apps.bard/files/VoyagerX/` |
| 文件 | `voyager_store.json`（对话/提示词/文件夹）、`voyager_config.json`（配置）、`probe_classes.txt`（探针输出） |
| 联网 | **无**。APK 未申请 INTERNET 权限 |
| 数据流向 | 只在你自己的设备和 Gemini 进程内流转，不外发 |
| 备份 | 直接拷 `voyager_store.json` 即可（单文件 JSON，方便迁移） |

---

## 8. 已知限制（请务必知悉）

1. **未在真机验证**——见 4.3 说明。首次运行请看 `adb logcat -s VoyagerX`，日志里会打印每次抓取的消息条数与选中的容器类名。
2. **长图是重排版**，不是原界面截图；超长对话在 9000px 处截断。
3. **消息数 < 2 时不保存**（避免把空页面写进库）。
4. **角色判定默认靠几何启发式**，Gemini 改版后可能把"我"标成"Gemini"，用 `userClass/modelClass` 校准。
5. **只处理当前屏幕上可见的对话**——历史对话需要你在 Gemini 里翻到那一页再抓取。
6. Gemini 改版（尤其 Compose 化程度变化）可能让提取失效，重新走第 6 节校准。
7. 本模块**不修改** Gemini 的任何网络行为、账号状态或付费逻辑。

---

## 9. 后续可做（未实现，留给你或下一次迭代）

- 精确 Hook Gemini 内部 Model 层，直接拿结构化消息（比抓文本可靠，但需要跟着版本改）
- 导出 PDF / 一键分享到微信、QQ
- 提示词变量占位符（`{主题}` 填空）
- 时间线缩略图（长图裁剪首屏）
- 把数据目录迁到 `Documents/VoyagerX`（便于跨设备同步）

---

## 10. 许可与免责

代码可自由用于个人学习与折腾。对 Google 官方 App 的任何改动均由使用者自行承担。
