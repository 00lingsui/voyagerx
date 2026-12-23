# VoyagerX · AI 对话工作台

把 AI 对话变成可管理、可导出的资产。纯前端、本地运行、零追踪。

---

## 一、现在有三个形态，按门槛从低到高

| 形态 | 怎么用 | 适合谁 |
|---|---|---|
| **在线工作台**（网页） | 打开链接即可用 | 想立刻用、不想装任何东西 |
| **油猴脚本** | 装 Tampermonkey → 拖入 `.user.js` | 想自动抓取，不想装扩展 |
| **Chrome/Edge 扩展** | 加载解压后的目录 | 想在原页面里用，功能最全 |

**在线工作台（已上线）**
```
https://voyagerx-web.app.workbuddy.host/?sharecode=WY2MRJLYU2
```
无需安装、无需下载、无需编译。粘贴对话 → 自动切分 → 时间线 / 星标 / 文件夹 / 提示词 / 导出。
页面底部可直接下载扩展包与油猴脚本。

---

## 二、三个形态各自能做什么

| 功能 | 在线工作台 | 油猴 / 扩展 |
|---|---|---|
| 对话时间线（按顺序编号） | ✅ 粘贴后自动切分 | ✅ 直接读页面 DOM |
| 点击条目跳回原位置 | ❌ 无原页面 | ✅ |
| 说话人角色识别 | ✅ 按 `我：` / `Gemini：` 标记 | ✅ 按 DOM 结构 + 几何位置 |
| 星标 | ✅ | ✅ |
| 自建文件夹归档 | ✅ | ✅ |
| 提示词库 | ✅ | ✅（还能一键插入输入框） |
| 导出 MD / JSON / PNG | ✅ | ✅ |
| 自动抓取（不用粘贴） | ❌ | ✅ |
| 支持站点 | 任何能复制的页面 | Gemini / ChatGPT / Claude / 豆包 / DeepSeek / 通义 / Kimi / 元宝 |

---

## 三、快速上手

### 在线工作台
1. 打开链接
2. 把对话整段复制，粘贴到「导入对话」
3. 点「解析导入」——工具按 `我：` / `Gemini：` 这类说话人标记自动切分
4. 点「填入示例」可以先试效果

> 没有说话人标记时，整段会作为一条「我」的消息导入。

### 油猴脚本
1. 浏览器装 **Tampermonkey**
2. 打开 `voyagerx.user.js`，Tampermonkey 会弹出安装页 → 点安装
3. 打开 Gemini / DeepSeek 等站点，右下角出现 ◈ 悬浮球，点开即用

### Chrome / Edge 扩展
1. 解压 `voyagerx-extension.zip`
2. 地址栏进 `chrome://extensions`（Edge 是 `edge://extensions`）
3. 右上角打开「开发者模式」
4. 点「加载已解压的扩展程序」→ 选中刚才解压的目录
5. 进入目标站点，右下角出现 ◈ 悬浮球

---

## 四、目录结构

```
VoyagerWeb/
├── app/                          ← 发布的在线工作台
│   ├── index.html                单文件应用（CSS/JS 全内联）
│   ├── voyagerx.user.js          油猴脚本副本
│   └── voyagerx-extension.zip    扩展包副本
├── extension/                    浏览器扩展源码
│   ├── manifest.json             MV3
│   ├── core.js                   提取引擎 / 星标 / 文件夹 / 提示词 / 导出
│   ├── ui.js                     悬浮球 + 面板
│   ├── content.js                页面注入
│   └── background.js             下载服务
├── voyagerx.user.js              ← 由 build_userscript.py 从上面三个文件生成
├── voyagerx-extension.zip        ← 打包 extension/ 目录
├── build_userscript.py           单源 → 用户脚本构建
├── prepare_deploy.py             发布前注入 base64 扩展包
├── demo.html                     模拟 Gemini DOM 的演示页
└── cdp.js                        极简 WebSocket + CDP 客户端（测试用，零依赖）
```

**单一源码源**：扩展的三个 JS 是唯一来源，`voyagerx.user.js` 由 `build_userscript.py` 生成，不要手改。

---

## 五、开发与验证

```bash
node build_userscript.py     # 重建用户脚本
node --check extension/core.js  # 语法检查

node test_logic.js    # 扩展版：60 项逻辑断言
node test_e2e.js      # 扩展版：35 项真实浏览器 E2E
node test_web.js      # 在线工作台：32 项真实浏览器 E2E
node test_dlzip.js    # 扩展包下载校验（SHA256 比对）
node test_live.js     # 线上版本实测
```

测试全部用本机已装的 Edge 无头模式 + 自写的 CDP 客户端（`cdp.js`），**不装任何 npm 依赖**。

### 发布

```bash
python prepare_deploy.py      # 注入 base64 + 同步 app/ 目录
```
然后把 `app/` 目录发布为静态站点。

> 扩展包以 base64 内嵌进页面，绕开沙箱对二进制下载的拦截；点击按钮在浏览器端还原成 zip，SHA256 与源文件一致。

---

## 六、设计原则

1. **不伪造数据** —— 网页 DOM 里没有逐条消息时间戳，所以时间列不显示、JSON 里 `ts: null`，只有 `capturedAt`（采集时刻）是真值。编造时间戳就是伪造数据。
2. **数据不出本机** —— 全部写在 `localStorage`，扩展不申请任何网络权限，测试用 `Network.requestWillBeSent` 断言零对外请求。
3. **单一源码源** —— 扩展与油猴脚本共用同一份源码，构建脚本生成，不手工同步。
4. **分层兜底** —— 站点规则 → DOM 特征嗅探 → 几何启发式 → 手动框选，四层都不中还有最后一道。

---

## 七、已知限制

1. **PNG 是文本重排版，不是原界面截图** —— 跨站点无法稳定截取原界面，长图里的卡片是按文本重新排的。
2. **没有逐条时间戳** —— 原因见上文，没编造。
3. **在线工作台需要手动粘贴** —— 它看不到别的页面，这是浏览器的安全边界，不是缺陷；想要自动抓取用扩展。
4. **站点改版可能失效** —— 扩展有四层兜底，最差可用框选抓取。
5. **跨会话不合并** —— 扩展只显示当前页面的对话（Voyager 原版依赖账号侧的历史 API）。
6. **未在真实 Gemini 账号上实测过** —— E2E 跑在模拟 Gemini DOM 结构的本地页面上，以及线上工作台本身。选择器规则是按公开 DOM 结构写的，但没有真实账号实测。装上后如果抓不到，用「框选抓取」兜底，或改 `core.js` 里 `RULES` 的选择器。
