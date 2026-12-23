#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
构建 VoyagerX 用户脚本（voyagerx.user.js）

设计：extension/core.js、extension/ui.js、extension/content.js 是唯一源码。
本脚本剥掉它们的外层 IIFE 包装，拼进一个带 userscript 元数据头的单文件里，
保证「扩展版」与「油猴版」逻辑永远一致 —— 不会出现改了一处漏了另一处。

用法：python build_userscript.py
"""
import pathlib
import re
import sys

BASE = pathlib.Path(__file__).resolve().parent
EXT = BASE / "extension"
OUT = BASE / "voyagerx.user.js"

HEADER = """// ==UserScript==
// @name         VoyagerX for AI 对话
// @namespace    https://github.com/local/voyagerx
// @version      1.0.0
// @description  Gemini / ChatGPT / Claude / DeepSeek / 豆包 等对话站点的 Voyager 风格增强：对话时间线、星标归档、导出 MD·JSON·PNG、提示词库。数据全部留在本机，不联网。
// @author       Buddy
// @match        https://gemini.google.com/*
// @match        https://chatgpt.com/*
// @match        https://chat.openai.com/*
// @match        https://claude.ai/*
// @match        https://www.doubao.com/*
// @match        https://chat.deepseek.com/*
// @match        https://tongyi.aliyun.com/*
// @match        https://kimi.moonshot.cn/*
// @match        https://yuanbao.tencent.com/*
// @run-at       document-idle
// @grant        none
// @noframes
// ==/UserScript==

"""


def strip_wrapper(src: str) -> str:
    """把 `(function () { ... })();` 形式的 IIFE 剥成裸函数体。"""
    # 找到第一个 "(function (" 之后的第一个 "{"，以及最后一个 "})();"
    m = re.search(r"\(function\s*\(\)\s*\{", src)
    if not m:
        raise SystemExit("未找到 IIFE 起始标记")
    body_start = m.end()
    end = src.rfind("})();")
    if end < 0:
        raise SystemExit("未找到 IIFE 结束标记")
    body = src[body_start:end]
    # 去掉 body 末尾多餘空行
    return body.rstrip() + "\n"


def main() -> int:
    parts = []
    for name, label in (
        ("core.js", "core.js —— 提取 / 存储 / 导出"),
        ("ui.js", "ui.js —— 悬浮球与面板"),
        ("content.js", "content.js —— 入口与增量刷新"),
    ):
        p = EXT / name
        if not p.exists():
            print("缺少源文件:", p)
            return 1
        body = strip_wrapper(p.read_text(encoding="utf-8"))
        parts.append(
            "  /* ====================== 内嵌 %s ====================== */\n"
            "  (function () {\n  'use strict';\n%s  })();\n" % (label, body)
        )

    content = (
        HEADER
        + "(function () {\n"
        + "  'use strict';\n"
        + "  if (window.__VOYAGERX_USER__) { return; }\n"
        + "  window.__VOYAGERX_USER__ = true;\n\n"
        + "\n".join(parts)
        + "})();\n"
    )

    OUT.write_text(content, encoding="utf-8")
    print("已生成:", OUT.name, "| 字节数:", len(content.encode("utf-8")))
    return 0


if __name__ == "__main__":
    sys.exit(main())
