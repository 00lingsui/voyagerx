# VoyagerX — Gemini Voyager 风格 Xposed 模块（Android）

对标浏览器扩展 **Gemini Voyager** 的 Android 端实现：用 LSPosed 把增强面板**注入 Gemini 官方 App 内部**，
提供 **对话时间线 / 收藏夹 / 提示词库 / 导出（MD·JSON·长图）** 四件套。

> 非官方项目，与 Google 无任何关联。只处理你自己屏幕上可见的界面文本，不读账号凭据、不改网络请求、**不联网**（APK 未声明 INTERNET 权限）。

---

## 1. 关键设计决定（先看这段，能省你很多时间）

浏览器扩展可以直接读写 DOM，所以 Voyager 的功能很好做；**原生 App 没有 DOM**，
如果按常规 Xposed 模块的思路去逆向 Gemini 的内部类名，会立刻陷入两个坑：

1. Gemini App 迭代极快，混淆类名随时变，Hook 立刻失效；
2. 你必须先有 jadx 出来的类名才能写代码，否则模块根本没法开工。

所以 VoyagerX 走的是**另一条路**：

| 维度 | 做法 |
|---|---|
| 钩子对象 | 只钩 `android.app.Activity` 的 `onResume/onPause/onDestroy`（框架层，永不变） |
| 提取对话 | 两条通用策略并行，取结果更多的一条：<br>① **视图树**：找出"含最多长文本子节点"的 ViewGroup 当对话列表；<br>② **无障碍语义树**：`AccessibilityNodeProvider` 读叶子节点文本（Jetpack Compose 界面也读得到） |
| 角色判定 | 几何启发式：气泡窄且靠右 → 用户；接近满宽 → 模型。可在配置里用类名强制指定 |
| UI 注入 | 直接 `addView` 到 Gemini 的 DecorView，**不申请悬浮窗权限**，只出现在 Gemini 内 |
| 精度不够时 | 打开**探针模式**导出候选类名/资源 id，你在 jadx 里搜到后填进 `voyager_config.json`，即从"启发式"切到"精确" |

代价是：**长图导出是文本重排版，不是原界面截图**（Compose 界面无法可靠整屏截取）。
好处是：**今天就能编译能跑**，不用等逆向。

---

## 2. 功能清单

| 功能 | 说明 | 对应 Voyager |
|---|---|---|
| 对话时间线 | 按天分组的历史对话，点开看全文，**离开页面自动保存**或手动抓取 | Conversations timeline |
| 收藏 / 文件夹 | 加星标、自建文件夹归类，筛选查看 | Folders / Starred |
| 导出 | Markdown / JSON / **长图 PNG**（900px 宽，自动换行，超 9000px 截断） | Export MD / PNG / JSON |
| 提示词库 | 一键插入 Gemini 输入框；也可把当前输入框内容存成提示词 | Prompt library |

导出落盘位置：文本 → `Download/VoyagerX/`，长图 → `Pictures/VoyagerX/`（Android 10+ 走 MediaStore，无需存储权限）。

---

## 3. 目录结构

```
VoyagerX/
├── settings.gradle / build.gradle / gradle.properties
├── app/
│   ├── build.gradle                     # compileOnly io.github.libxposed:api:102.0.0
│   ├── proguard-rules.pro
│   └── src/main/
│       ├── AndroidManifest.xml          # 无 INTERNET 权限
│       ├── res/values/strings.xml
│       ├── resources/META-INF/xposed/   # ← LSPosed 认这三个文件
│       │   ├── module.prop
│       │   ├── java_init.list
│       │   └── scope.list
│       └── java/com/buddy/voyagerx/
│           ├── VoyagerModule.java       # 入口：钩 Activity 生命周期
│           ├── core/
│           │   ├── VoyagerRuntime.java  # 运行时单例：当前 Activity / 数据 / 悬浮层
│           │   ├── Store.java           # 单文件 JSON 仓库（对话/提示词/文件夹）
│           │   ├── Config.java          # voyager_config.json
│           │   ├── ConversationExtractor.java  # 两条提取策略
│           │   ├── Exporter.java        # MD / JSON / 长图渲染与落盘
│           │   └── Probe.java           # 探针：导出候选类名与 R.id
│           ├── data/Models.java
│           ├── util/ViewUtil.java
│           └── ui/
│               ├── OverlayController.java  # 悬浮球 + 遮罩
│               ├── PanelView.java          # 四页签侧栏
│               └── LauncherActivity.java   # 说明页（唯一带图标的界面）
└── check_voyagerx.py                    # 无 JDK 环境下的静态自检脚本
```

**框架版本：LSPosed 现代 API 102**（`io.github.libxposed:api:102.0.0`）。
注意 API 102 起**禁止再调用老版 `de.robv.android.xposed`**，本模块全部用新式 `hook(…).intercept(chain -> …)` 写法。

---

## 4. 构建

### 4.1 用 Android Studio（最省事）

1. Android Studio → Open → 选 `VoyagerX` 目录；
2. 等 Gradle Sync 完成（需要 JDK 17，AGP 8.7.3 / Gradle 8.9+）；
3. Build → Build Bundle(s) / APK(s) → Build APK(s)；
4. 产物在 `app/build/outputs/apk/debug/app-debug.apk`。

### 4.2 命令行

```bash
# 需要：JDK 17、Android SDK Platform 35、Build-Tools 35
export ANDROID_HOME=/path/to/Android/Sdk
cd VoyagerX
gradle wrapper --gradle-version 8.9     # 首次生成 wrapper
./gradlew assembleDebug
```

### 4.3 只做静态自检（无 Android 环境）

```bash
python check_voyagerx.py
# 输出：扫描 12 个 java 文件 / 静态自检通过
```

### 4.4 云端编译（推荐，本机零安装）

编译全部发生在 GitHub Actions，本机不需要 JDK / Gradle / Android SDK。

**路径 A：一键脚本（需要一次 GitHub 授权）**

```bash
export GITHUB_TOKEN=ghp_xxx      # fine-grained PAT：Contents:RW + Actions:R
export GITHUB_REPO=你的用户名/voyagerx
bash scripts/cloud-build.sh
# 产物：out/*.apk（debug + release）、keystore/voyagerx.jks
```

**路径 B：零授权（纯网页操作）**

1. 先本地解包 `voyagerx-source.zip`；
2. GitHub 新建**空仓库**（不要勾 README/.gitignore），在 "Add file → Upload files" 里把**整个 VoyagerX 文件夹**拖进去（必须包含 `.github` 目录，否则流水线不会生效）；
3. 提交后 Actions 会自动开跑（也可在 Actions 页点 Run workflow）；
4. 绿勾完成后，在该次运行页面底部 Artifacts 下载 `voyagerx-apks`，解压即得两个 APK；`voyagerx-keystore` 里是签名密钥，**务必保存**（后续升级要靠它）。

> `keystore/` 与 `keystore.properties` 已写入 `.gitignore`，签名材料不会进仓库。

> **本仓库状态：代码通过了上述静态自检（括号配平、跨类引用完整、静态方法调用存在性），
> 但没有在真机编译与运行验证过**（当前环境无 JDK/Android SDK，且 `dl.google.com` 不可达，无法拉取 SDK）。
> 首次编译请预期少量报错（多见于 AGP 版本与 SDK 版本匹配），照着报错改 `app/build.gradle` 即可。

---

## 5. 安装与启用

1. 安装 `app-debug.apk`；
2. LSPosed → 模块 → 启用 **VoyagerX**，作用域勾选 **Gemini**（`com.google.android.apps.bard`）；
3. **强制停止** Gemini 再打开（否则不生效）；
4. Gemini 内右下角出现蓝色 **V** 悬浮球，点开即出侧栏。

LSPosed 里如果看不到模块，检查 `app/src/main/resources/META-INF/xposed/java_init.list` 是否被正确打进 APK：
```bash
unzip -l app-debug.apk | grep META-INF/xposed
```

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
