# AGENTS.md — voyagerx

- 项目：VoyagerX —— 两部分合一：
  1) `VoyagerWeb/`：AI 对话工作台（在线网页 + 油猴脚本 `voyagerx.user.js` + Chrome/Edge 扩展，纯前端本地运行，含 `test_*.js`）；
  2) `VoyagerX/`：Android Xposed 模块（对标浏览器扩展 Gemini Voyager，非官方，不联网、不读凭据），`voyagerx-source/` 为对应 Gradle 源码工程，`check_voyagerx.py` 为校验脚本。
- 改写前先读各子目录 `README.md`（`VoyagerWeb/README.md` 与 `VoyagerX/README.md` 各自说明设计与约束）。
- 不提交：`.workbuddy/`、`*.genie`、`*.zip`（如 voyagerx-extension.zip / voyagerx-source.zip）、`node_modules/`、`__pycache__/`、`*.log`。
- 远端：`github.com/00lingsui/voyagerx`（public）。
