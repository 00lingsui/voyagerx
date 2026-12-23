// ==UserScript==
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

(function () {
  'use strict';
  if (window.__VOYAGERX_USER__) { return; }
  window.__VOYAGERX_USER__ = true;

  /* ====================== 内嵌 core.js —— 提取 / 存储 / 导出 ====================== */
  (function () {
  'use strict';

  'use strict';
  if (window.VX && window.VX.__ready) { return; }

  var LS_KEY = 'voyagerx.state.v1';

  /* ======================= 工具 ======================= */
  function hash(str) {
    var h = 5381;
    for (var i = 0; i < str.length; i++) { h = ((h << 5) + h + str.charCodeAt(i)) | 0; }
    return 't' + (h >>> 0).toString(36);
  }
  function norm(s) { return (s || '').replace(/\s+/g, ' ').trim(); }
  function turnKey(role, text) { return role + '::' + norm(text).slice(0, 120); }
  function esc(s) {
    return String(s == null ? '' : s)
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
  }
  function tsLabel(d) {
    var p = function (n) { return n < 10 ? '0' + n : '' + n; };
    return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate()) +
      ' ' + p(d.getHours()) + ':' + p(d.getMinutes());
  }
  function host() { return (location.hostname || 'unknown').replace(/^www\./, ''); }

  /* ======================= 状态 ======================= */
  var state = {
    stars: {},        // turnKey -> true
    folders: {},      // folderName -> { turns: [turnKey], createdAt }
    prompts: [],      // { id, title, body, createdAt }
    prefs: { scope: 'all' }
  };

  function load() {
    try {
      var raw = localStorage.getItem(LS_KEY);
      if (raw) {
        var o = JSON.parse(raw) || {};
        if (o.stars) { state.stars = o.stars; }
        if (o.folders) { state.folders = o.folders; }
        if (Array.isArray(o.prompts)) { state.prompts = o.prompts; }
        if (o.prefs) { state.prefs = o.prefs; }
      }
    } catch (e) { console.warn('[VoyagerX] 读取本地数据失败', e); }
  }
  function save() {
    try { localStorage.setItem(LS_KEY, JSON.stringify(state)); }
    catch (e) { console.warn('[VoyagerX] 写入本地数据失败', e); }
  }
  load();

  /* ======================= 站点规则 ======================= */
  /* 每条规则给出「用户消息」与「模型消息」的容器选择器，按顺序尝试 */
  var RULES = [
    {
      name: 'Gemini',
      test: /gemini\.google\.com/i,
      user: ['user-query', '.user-query-container', '.user-query', '[data-test-id="user-query"]'],
      model: ['model-response', '.model-response-text', '.model-response', '[data-test-id="model-response"]']
    },
    {
      name: 'ChatGPT',
      test: /chat\.openai\.com|chatgpt\.com/i,
      user: ['[data-message-author-role="user"]'],
      model: ['[data-message-author-role="assistant"]', '[data-message-author-role="system"]']
    },
    {
      name: 'Claude',
      test: /claude\.ai/i,
      user: ['[data-testid="user-message"]', '[data-testid="human-message"]'],
      model: ['[data-testid="assistant-message"]', '[data-testid="bot-message"]']
    },
    {
      name: '豆包',
      test: /doubao\.com/i,
      user: ['[data-testid="user-message"]', '.user-message', '[class*="user-message"]'],
      model: ['[data-testid="bot-message"]', '.bot-message', '[class*="bot-message"]', '[class*="ai-message"]']
    },
    {
      name: 'DeepSeek',
      test: /deepseek\.com/i,
      user: ['[class*="user-message"]', '[data-testid="user-message"]'],
      model: ['[class*="markdown-body"]', '.ds-markdown', '[class*="bot-message"]']
    },
    {
      name: '通义千问',
      test: /tongyi\.aliyun\.com|qianwen/i,
      user: ['[class*="user-message"]', '.qk-message-user'],
      model: ['[class*="bot-message"]', '.qk-message-bot']
    },
    {
      name: 'Kimi',
      test: /kimi\.|moonshot/i,
      user: ['[class*="user-message"]', '.segment-user'],
      model: ['[class*="bot-message"]', '.segment-assistant', '.segment-model']
    },
    {
      name: '腾讯元宝',
      test: /yuanbao\.tencent\.com/i,
      user: ['[class*="user"]'],
      model: ['[class*="agent"]', '[class*="answer"]']
    }
  ];

  function currentRule() {
    var h = host();
    for (var i = 0; i < RULES.length; i++) {
      if (RULES[i].test.test(h)) { return RULES[i]; }
    }
    /* 域名不匹配时，用元素特征嗅探 —— 覆盖区域子域名、演示页、镜像站 */
    try {
      if (document.querySelector('model-response')) { return RULES[0]; }
      if (document.querySelector('[data-message-author-role="assistant"]')) { return RULES[1]; }
      if (document.querySelector('[data-testid="assistant-message"]')) { return RULES[2]; }
    } catch (e) { }
    return null;
  }

  var INNER = '.user-query-content, .markdown, .markdown-body, .message-content, ' +
    '.model-response-text, [data-message-content], .query-text, .ds-markdown';

  function textOf(el) {
    if (!el) { return ''; }
    var inner = null;
    try { inner = el.querySelector(INNER); } catch (e) { }
    var src = inner || el;
    var t = (src.innerText != null && src.innerText.length) ? src.innerText : (src.textContent || '');
    t = t.replace(/\u00a0/g, ' ').replace(/[ \t]+\n/g, '\n');
    /* 去掉常见的操作按钮文案 */
    t = t.replace(/^(复制|分享|重新生成|点赞|点踩|朗读|更多|编辑|删除|重新回答)\s*$/gm, '');
    return t.trim();
  }

  function collectBy(sels, role) {
    var out = [], seen = new Set();
    for (var i = 0; i < sels.length; i++) {
      var nodes;
      try { nodes = document.querySelectorAll(sels[i]); } catch (e) { continue; }
      for (var j = 0; j < nodes.length; j++) {
        var el = nodes[j];
        if (seen.has(el)) { continue; }
        seen.add(el);
        var txt = textOf(el);
        if (!txt || txt.length < 2) { continue; }
        out.push({ role: role, text: txt, el: el });
      }
    }
    return out;
  }

  /* ---------- 通用启发式：无匹配规则时用 ---------- */
  function roleAttr(el) {
    var a = el.getAttribute && el.getAttribute('data-message-author-role');
    if (a) { return /user|human/i.test(a) ? 'user' : 'model'; }
    var tid = (el.getAttribute && el.getAttribute('data-testid')) || '';
    if (/user|human|question/i.test(tid)) { return 'user'; }
    if (/assistant|bot|model|answer|ai/i.test(tid)) { return 'model'; }
    var cls = (el.className && el.className.baseVal !== undefined ? el.className.baseVal : el.className) || '';
    if (typeof cls === 'string') {
      if (/(^|[\s_-])(user|human|question)([\s_-]|$)/i.test(cls)) { return 'user'; }
      if (/(^|[\s_-])(assistant|bot|model|answer|ai)([\s_-]|$)/i.test(cls)) { return 'model'; }
    }
    return null;
  }

  /* 找「叶子长文本块」：自身文字多、且子孙没有几乎同样多的文字 */
  function leafBlocks(minLen) {
    var all = document.querySelectorAll('div, section, article, li, p, span');
    var cands = [];
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (el.tagName === 'SPAN' && !el.children.length) {
        /* span 文字少，多半是内联碎片，跳过 */
        var st = textOf(el);
        if (st.length < (minLen || 60)) { continue; }
      }
      var t = textOf(el);
      if (!t || t.length < (minLen || 60)) { continue; }
      var dup = false;
      for (var j = 0; j < el.children.length; j++) {
        var ct = textOf(el.children[j]);
        if (ct.length >= t.length * 0.85 && ct.length > 0) { dup = true; break; }
      }
      if (!dup) { cands.push({ el: el, text: t }); }
    }
    return cands;
  }

  /* 靠几何位置判角色：靠右 = 用户，靠左 = 模型 */
  function roleByGeometry(el) {
    try {
      var r = el.getBoundingClientRect();
      var p = el.parentElement;
      if (!p) { return null; }
      var pr = p.getBoundingClientRect();
      if (pr.width < 40) { return null; }
      var leftGap = r.left - pr.left;
      var rightGap = pr.right - r.right;
      var w = pr.width;
      /* 宽度超过 88% 视为通栏，无法判断 */
      if (r.width > w * 0.88) { return null; }
      if (rightGap < leftGap - 12) { return 'user'; }
      if (leftGap < rightGap - 12) { return 'model'; }
      return null;
    } catch (e) { return null; }
  }

  function genericCollect() {
    var cands = leafBlocks(60);
    if (cands.length < 2) { return []; }
    var out = [];
    for (var i = 0; i < cands.length; i++) {
      var el = cands[i].el;
      var role = roleAttr(el) || roleByGeometry(el);
      if (!role) { continue; }
      out.push({ role: role, text: cands[i].text, el: el });
    }
    /* 同一 role 连续出现且都是 user 时不可信，直接放弃 */
    var u = 0, m = 0;
    for (var j = 0; j < out.length; j++) { if (out[j].role === 'user') { u++; } else { m++; } }
    if (u === 0 || m === 0) { return []; }
    return out;
  }

  function domOrder(a, b) {
    if (a.el === b.el) { return 0; }
    var p = a.el.compareDocumentPosition(b.el);
    if (p & Node.DOCUMENT_POSITION_FOLLOWING) { return -1; }
    if (p & Node.DOCUMENT_POSITION_PRECEDING) { return 1; }
    return 0;
  }

  /* ---------- 框选抓取（兜底） ---------- */
  function fromSelection() {
    var sel = window.getSelection();
    if (!sel || sel.isCollapsed) { return []; }
    var raw = sel.toString();
    if (!raw || !raw.trim()) { return []; }
    var out = [];
    var re = /(?:^|\n)\s*(你|我|You|Gemini|ChatGPT|Claude|DeepSeek|豆包|元宝|通义|Kimi)\s*[:：]\s*/g;
    var marks = [], m;
    while ((m = re.exec(raw)) !== null) {
      marks.push({ name: m[1], start: m.index + m[0].length, next: m.index + m[0].length });
    }
    if (marks.length >= 2) {
      for (var i = 0; i < marks.length; i++) {
        var end = (i + 1 < marks.length) ? marks[i + 1].next - marks[i + 1].name.length - 2 : raw.length;
        var seg = raw.slice(marks[i].start, Math.max(marks[i].start, end)).trim();
        if (!seg) { continue; }
        var nm = marks[i].name;
        var role = /gemini|chatgpt|claude|deepseek|豆包|元宝|通义|kimi|assistant|模型/i.test(nm) ? 'model' : 'user';
        out.push({ role: role, text: seg, el: null });
      }
      return out;
    }
    out.push({ role: 'user', text: raw.trim(), el: null });
    return out;
  }

  /* ======================= 提取主流程 ======================= */
  var turns = [];
  var lastSource = 'none';

  function extract() {
    var rule = currentRule();
    var list = [];
    if (rule) {
      list = collectBy(rule.user, 'user').concat(collectBy(rule.model, 'model'));
      lastSource = 'rule:' + rule.name;
    }
    if (!list.length) {
      list = genericCollect();
      lastSource = list.length ? 'generic' : 'none';
    }
    list.sort(domOrder);
    var seen = new Set(), out = [];
    for (var i = 0; i < list.length; i++) {
      var t = list[i];
      var k = turnKey(t.role, t.text);
      if (seen.has(k)) { continue; }
      seen.add(k);
      out.push({
        id: hash(k),
        key: k,
        role: t.role,
        text: t.text,
        el: t.el,
        ts: null,          // 页面未提供时间戳 → 留空，不编造
        capturedAt: Date.now()
      });
    }
    turns = out;
    return turns;
  }

  function addManual(manual) {
    for (var i = 0; i < manual.length; i++) {
      var k = turnKey(manual[i].role, manual[i].text);
      var dup = false;
      for (var j = 0; j < turns.length; j++) { if (turns[j].key === k) { dup = true; break; } }
      if (dup) { continue; }
      turns.push({
        id: hash(k), key: k, role: manual[i].role,
        text: manual[i].text, el: manual[i].el || null,
        ts: null, capturedAt: Date.now()
      });
    }
  }

  /* ======================= 星标 / 文件夹 ======================= */
  function isStar(k) { return !!state.stars[k]; }
  function toggleStar(k) {
    if (state.stars[k]) { delete state.stars[k]; } else { state.stars[k] = true; }
    save();
    return isStar(k);
  }
  function folders() { return Object.keys(state.folders); }
  function createFolder(name) {
    name = (name || '').trim();
    if (!name) { return false; }
    if (!state.folders[name]) { state.folders[name] = { turns: [], createdAt: Date.now() }; save(); }
    return true;
  }
  function renameFolder(from, to) {
    to = (to || '').trim();
    if (!to || from === to || !state.folders[from]) { return false; }
    state.folders[to] = state.folders[from];
    delete state.folders[from];
    save();
    return true;
  }
  function deleteFolder(name) { delete state.folders[name]; save(); }
  function fileTurn(name, k) {
    if (!state.folders[name]) { state.folders[name] = { turns: [], createdAt: Date.now() }; }
    var arr = state.folders[name].turns;
    var i = arr.indexOf(k);
    if (i >= 0) { arr.splice(i, 1); } else { arr.push(k); }
    save();
    return i < 0;
  }
  function inFolder(name, k) {
    return !!(state.folders[name] && state.folders[name].turns.indexOf(k) >= 0);
  }
  function folderOf(k) {
    var names = Object.keys(state.folders);
    for (var i = 0; i < names.length; i++) {
      if (inFolder(names[i], k)) { return names[i]; }
    }
    return null;
  }

  /* ======================= 提示词库 ======================= */
  var promptSeq = 0;
  function addPrompt(title, body) {
    body = (body || '').trim();
    if (!body) { return null; }
    promptSeq += 1;
    var p = {
      /* 时间戳 + 自增序号 + 随机串：同毫秒内多次添加也不会撞 id */
      id: 'p' + Date.now().toString(36) + '_' + promptSeq.toString(36) + '_' +
        Math.random().toString(36).slice(2, 7),
      title: (title || '').trim() || body.slice(0, 18),
      body: body,
      createdAt: Date.now()
    };
    state.prompts.unshift(p);
    save();
    return p;
  }
  function delPrompt(id) {
    state.prompts = state.prompts.filter(function (p) { return p.id !== id; });
    save();
  }

  /* ======================= 输入框 ======================= */
  function findInput() {
    var sel = 'rich-textarea textarea, textarea[aria-label], textarea, ' +
      'div[contenteditable="true"][role="textbox"], [contenteditable="true"]';
    var cand;
    try { cand = document.querySelectorAll(sel); } catch (e) { return null; }
    var best = null;
    for (var i = 0; i < cand.length; i++) {
      var el = cand[i];
      if (el.tagName === 'TEXTAREA') { return el; }
      if (el.offsetParent !== null) { best = el; }
    }
    return best || (cand.length ? cand[0] : null);
  }
  function readInput() {
    var el = findInput();
    if (!el) { return ''; }
    return (el.value != null && el.value.length) ? el.value : (el.innerText || '');
  }
  function insertToInput(text) {
    var el = findInput();
    if (!el) { return false; }
    try { el.focus(); } catch (e) { }
    if (el.tagName === 'TEXTAREA' || el.tagName === 'INPUT') {
      var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
      var setter = Object.getOwnPropertyDescriptor(proto, 'value');
      if (setter && setter.set) { setter.set.call(el, text); }
      else { el.value = text; }
      el.dispatchEvent(new Event('input', { bubbles: true }));
      el.dispatchEvent(new Event('change', { bubbles: true }));
    } else {
      el.textContent = text;
      try { el.dispatchEvent(new InputEvent('input', { bubbles: true })); }
      catch (e) { el.dispatchEvent(new Event('input', { bubbles: true })); }
    }
    return true;
  }

  /* ======================= 导出 ======================= */
  function buildMarkdown(list, title) {
    var lines = [];
    lines.push('# ' + (title || 'AI 对话导出'));
    lines.push('');
    lines.push('> 来源：' + host() + ' ｜ 导出时间：' + tsLabel(new Date()) + ' ｜ 共 ' + list.length + ' 条');
    lines.push('> 时间说明：页面未提供逐条消息时间戳，故仅记录本次采集时间，未标注推测时间。');
    lines.push('');
    for (var i = 0; i < list.length; i++) {
      var t = list[i];
      lines.push('## ' + (i + 1) + '. ' + (t.role === 'user' ? '我' : 'AI'));
      lines.push('');
      lines.push(t.text);
      lines.push('');
    }
    return lines.join('\n');
  }

  function buildJSON(list) {
    return JSON.stringify({
      app: 'VoyagerX',
      version: '1.0.0',
      exportedAt: new Date().toISOString(),
      source: host(),
      extractionMode: lastSource,
      count: list.length,
      timestampNote: '页面未提供逐条消息时间戳，ts 为 null，仅 capturedAt 记录采集时刻。',
      turns: list.map(function (t) {
        return {
          index: 0,
          role: t.role,
          roleLabel: t.role === 'user' ? '我' : 'AI',
          text: t.text,
          starred: !!state.stars[t.key],
          folder: folderOf(t.key),
          ts: t.ts,
          capturedAt: new Date(t.capturedAt).toISOString()
        };
      }),
      folders: state.folders,
      prompts: state.prompts
    }, null, 2);
  }

  function wrapCanvas(ctx, text, maxWidth) {
    var lines = [];
    text.split('\n').forEach(function (para) {
      if (!para.trim()) { lines.push(''); return; }
      var cur = '';
      for (var i = 0; i < para.length; i++) {
        var ch = para[i];
        if (ctx.measureText(cur + ch).width > maxWidth) { lines.push(cur); cur = ch; }
        else { cur += ch; }
      }
      if (cur) { lines.push(cur); }
    });
    return lines;
  }

  function buildPNG(list, title) {
    var W = 900, PAD = 40, MAX = 9000;
    var probe = document.createElement('canvas').getContext('2d');
    probe.font = '16px "Segoe UI","Microsoft YaHei",sans-serif';
    var maxW = W - PAD * 2 - 36;
    var blocks = [], total = 0;
    for (var i = 0; i < list.length; i++) {
      var lines = wrapCanvas(probe, list[i].text, maxW);
      var h = 52 + lines.length * 26 + 16;
      blocks.push({ t: list[i], lines: lines, h: h });
      total += h + 16;
      if (PAD + 90 + total > MAX) { break; }
    }
    var truncated = total > MAX - PAD - 90;
    var H = Math.min(MAX, PAD * 2 + 90 + total);

    var cv = document.createElement('canvas');
    cv.width = W; cv.height = H;
    var ctx = cv.getContext('2d');
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, W, H);
    ctx.fillStyle = '#1f2933';
    ctx.font = '600 24px "Segoe UI","Microsoft YaHei",sans-serif';
    ctx.fillText(title || 'AI 对话导出', PAD, PAD + 30);
    ctx.fillStyle = '#8a94a6';
    ctx.font = '13px "Segoe UI","Microsoft YaHei",sans-serif';
    ctx.fillText('来源 ' + host() + ' · ' + tsLabel(new Date()) + ' · 共 ' + list.length + ' 条', PAD, PAD + 54);

    var y = PAD + 90;
    for (var b = 0; b < blocks.length; b++) {
      var blk = blocks[b];
      if (y + blk.h > H - PAD) { break; }
      var isUser = blk.t.role === 'user';
      ctx.fillStyle = isUser ? '#e8f0fe' : '#f3f4f6';
      ctx.beginPath();
      if (ctx.roundRect) { ctx.roundRect(PAD, y, W - PAD * 2, blk.h, 16); }
      else { ctx.rect(PAD, y, W - PAD * 2, blk.h); }
      ctx.fill();
      ctx.fillStyle = isUser ? '#1a73e8' : '#5f6368';
      ctx.font = '600 14px "Segoe UI","Microsoft YaHei",sans-serif';
      ctx.fillText(isUser ? '我' : 'AI', PAD + 18, y + 26);
      ctx.fillStyle = '#202124';
      ctx.font = '16px "Segoe UI","Microsoft YaHei",sans-serif';
      for (var l = 0; l < blk.lines.length; l++) {
        ctx.fillText(blk.lines[l], PAD + 18, y + 52 + l * 26);
      }
      y += blk.h + 16;
    }
    if (truncated) {
      ctx.fillStyle = '#e5484d';
      ctx.font = '13px "Segoe UI","Microsoft YaHei",sans-serif';
      ctx.fillText('（内容过长，长图已截断，完整内容请导出 Markdown）', PAD, H - PAD / 2);
    }
    return cv.toDataURL('image/png');
  }

  /* ======================= 下载 ======================= */
  function fileName(ext) {
    var d = new Date();
    var p = function (n) { return n < 10 ? '0' + n : '' + n; };
    return 'voyagerx-' + host() + '-' + d.getFullYear() + p(d.getMonth() + 1) + p(d.getDate()) +
      '-' + p(d.getHours()) + p(d.getMinutes()) + '.' + ext;
  }
  function download(filename, content, mime) {
    try {
      var blob = (content instanceof Blob) ? content : new Blob([content], { type: mime || 'text/plain;charset=utf-8' });
      var url = URL.createObjectURL(blob);
      var a = document.createElement('a');
      a.href = url; a.download = filename; a.style.display = 'none';
      (document.body || document.documentElement).appendChild(a);
      a.click();
      setTimeout(function () {
        try { URL.revokeObjectURL(url); } catch (e) { }
        if (a.parentNode) { a.parentNode.removeChild(a); }
      }, 2000);
      return true;
    } catch (e) { console.error('[VoyagerX] 下载失败', e); return false; }
  }
  function downloadDataURL(filename, dataUrl) {
    var a = document.createElement('a');
    a.href = dataUrl; a.download = filename; a.style.display = 'none';
    (document.body || document.documentElement).appendChild(a);
    a.click();
    setTimeout(function () { if (a.parentNode) { a.parentNode.removeChild(a); } }, 1000);
  }
  function toDataURL(content, mime) {
    var type = mime || 'text/plain;charset=utf-8';
    try { return 'data:' + type + ';charset=utf-8,' + encodeURIComponent(content); }
    catch (e) { return 'data:' + type + ';base64,' + btoa(unescape(encodeURIComponent(content))); }
  }
  function isExt() {
    return !!(window.chrome && window.chrome.runtime && window.chrome.runtime.id);
  }
  function exportFile(filename, content, mime) {
    if (isExt() && typeof VX.downloadViaBackground === 'function') {
      return VX.downloadViaBackground(filename, toDataURL(content, mime));
    }
    download(filename, content, mime);
    return Promise.resolve(true);
  }
  function exportImage(filename, dataUrl) {
    if (isExt() && typeof VX.downloadViaBackground === 'function') {
      return VX.downloadViaBackground(filename, dataUrl);
    }
    downloadDataURL(filename, dataUrl);
    return Promise.resolve(true);
  }

  /* ======================= 对外 ======================= */
  window.VX = {
    __ready: true,
    version: '1.0.0',
    state: state,
    save: save,
    extract: extract,
    addManual: addManual,
    fromSelection: fromSelection,
    turns: function () { return turns; },
    source: function () { return lastSource; },
    siteName: function () { var r = currentRule(); return r ? r.name : host(); },
    isStar: isStar,
    toggleStar: toggleStar,
    folders: folders,
    createFolder: createFolder,
    renameFolder: renameFolder,
    deleteFolder: deleteFolder,
    fileTurn: fileTurn,
    inFolder: inFolder,
    folderOf: folderOf,
    prompts: function () { return state.prompts; },
    addPrompt: addPrompt,
    delPrompt: delPrompt,
    findInput: findInput,
    readInput: readInput,
    insertToInput: insertToInput,
    buildMarkdown: buildMarkdown,
    buildJSON: buildJSON,
    buildPNG: buildPNG,
    download: download,
    downloadDataURL: downloadDataURL,
    exportFile: exportFile,
    exportImage: exportImage,
    fileName: fileName,
    esc: esc,
    norm: norm,
    tsLabel: tsLabel,
    host: host,
    reset: function () {
      state.stars = {}; state.folders = {}; state.prompts = [];
      save();
    }
  };
  })();

  /* ====================== 内嵌 ui.js —— 悬浮球与面板 ====================== */
  (function () {
  'use strict';

  'use strict';
  if (!window.VX) { return; }
  var VX = window.VX;

  var CSS = [
    '#vx-root{position:fixed;left:0;top:0;right:0;bottom:0;pointer-events:none;z-index:2147483600;',
    'font-family:"Segoe UI","Microsoft YaHei",system-ui,sans-serif;}',
    '#vx-root *{box-sizing:border-box;}',
    '#vx-bubble{pointer-events:auto;position:fixed;right:22px;bottom:96px;width:52px;height:52px;border-radius:26px;',
    'background:linear-gradient(135deg,#4f8cff,#8a5cf6);color:#fff;display:flex;align-items:center;justify-content:center;',
    'font-size:24px;cursor:pointer;box-shadow:0 6px 20px rgba(79,140,255,.4);user-select:none;transition:transform .15s;}',
    '#vx-bubble:hover{transform:scale(1.08);}',
    '#vx-panel{pointer-events:auto;position:fixed;right:16px;top:64px;bottom:96px;width:400px;max-width:calc(100vw - 32px);',
    'background:#fff;border-radius:14px;box-shadow:0 10px 40px rgba(0,0,0,.18);display:none;flex-direction:column;',
    'overflow:hidden;border:1px solid #e8eaed;}',
    '#vx-panel.vx-open{display:flex;}',
    '#vx-head{padding:12px 14px;border-bottom:1px solid #eceff3;background:#fbfcfe;}',
    '#vx-title{display:flex;align-items:center;justify-content:space-between;margin-bottom:10px;}',
    '#vx-title b{font-size:15px;color:#202124;letter-spacing:.3px;}',
    '#vx-close{border:none;background:transparent;font-size:20px;color:#9aa0a6;cursor:pointer;line-height:1;padding:0 4px;}',
    '#vx-close:hover{color:#202124;}',
    '#vx-tabs{display:flex;gap:6px;}',
    '#vx-tabs button{flex:1;border:1px solid #e2e6ec;background:#fff;color:#5f6368;font-size:12px;padding:6px 0;',
    'border-radius:8px;cursor:pointer;transition:.12s;}',
    '#vx-tabs button:hover{border-color:#4f8cff;color:#4f8cff;}',
    '#vx-tabs button.vx-on{background:#4f8cff;border-color:#4f8cff;color:#fff;}',
    '#vx-body{flex:1;overflow-y:auto;padding:10px 12px;}',
    '#vx-body::-webkit-scrollbar{width:6px;}',
    '#vx-body::-webkit-scrollbar-thumb{background:#d8dce2;border-radius:3px;}',
    '.vx-day{font-size:12px;color:#8a94a6;margin:10px 0 6px;padding-left:2px;letter-spacing:.5px;}',
    '.vx-item{display:flex;gap:8px;padding:8px 9px;border:1px solid #eceff3;border-radius:10px;margin-bottom:6px;',
    'background:#fff;cursor:pointer;transition:.12s;}',
    '.vx-item:hover{border-color:#b9cdff;background:#f8faff;}',
    '.vx-item.vx-sel{border-color:#4f8cff;background:#eef4ff;}',
    '.vx-badge{flex:0 0 22px;height:22px;border-radius:11px;font-size:11px;color:#fff;display:flex;',
    'align-items:center;justify-content:center;font-weight:600;}',
    '.vx-badge.vx-u{background:#4f8cff;}',
    '.vx-badge.vx-m{background:#8a5cf6;}',
    '.vx-badges{flex:0 0 22px;height:22px;display:flex;align-items:center;justify-content:center;font-size:13px;cursor:pointer;}',
    '.vx-badges.vx-on{color:#f5a623;}',
    '.vx-body-t{flex:1;min-width:0;}',
    '.vx-txt{font-size:12.5px;color:#3c4043;line-height:1.55;max-height:4.7em;overflow:hidden;',
    'word-break:break-word;white-space:pre-wrap;}',
    '.vx-meta{font-size:10.5px;color:#9aa0a6;margin-top:4px;display:flex;gap:8px;align-items:center;}',
    '.vx-tag{background:#eef1f6;border-radius:4px;padding:1px 5px;color:#5f6368;}',
    '.vx-act{display:flex;gap:6px;flex-wrap:wrap;margin:8px 0 4px;}',
    '.vx-btn{border:1px solid #dfe3e9;background:#fff;color:#5f6368;font-size:11.5px;padding:4px 9px;',
    'border-radius:7px;cursor:pointer;transition:.12s;}',
    '.vx-btn:hover{border-color:#4f8cff;color:#4f8cff;background:#f5f9ff;}',
    '.vx-btn.vx-primary{background:#4f8cff;border-color:#4f8cff;color:#fff;}',
    '.vx-btn.vx-primary:hover{background:#3b7bf0;color:#fff;}',
    '.vx-btn.vx-danger:hover{border-color:#e5484d;color:#e5484d;background:#fff5f5;}',
    '.vx-inp{width:100%;border:1px solid #dfe3e9;border-radius:8px;padding:7px 9px;font-size:12.5px;outline:none;',
    'margin-bottom:6px;font-family:inherit;}',
    '.vx-inp:focus{border-color:#4f8cff;}',
    '.vx-row{display:flex;gap:6px;align-items:center;margin-bottom:6px;}',
    '.vx-row .vx-inp{margin-bottom:0;}',
    '.vx-empty{text-align:center;color:#9aa0a6;font-size:12.5px;padding:26px 12px;line-height:1.9;}',
    '.vx-empty b{display:block;color:#5f6368;font-size:13.5px;margin-bottom:6px;}',
    '.vx-hint{background:#fff8e6;border:1px solid #ffe4a8;color:#8a6d1f;font-size:11.5px;padding:7px 9px;',
    'border-radius:8px;margin-bottom:8px;line-height:1.6;}',
    '.vx-note{font-size:11px;color:#9aa0a6;margin-top:10px;line-height:1.7;}',
    '.vx-flash{outline:3px solid #4f8cff !important;outline-offset:2px;transition:outline .2s;}',
    '.vx-stat{font-size:11.5px;color:#8a94a6;margin-bottom:8px;}'
  ].join('');

  var panel, body, root, tab = 'timeline', selKey = null, onChange = null;

  function injectCSS() {
    if (document.getElementById('vx-style')) { return; }
    var s = document.createElement('style');
    s.id = 'vx-style';
    s.textContent = CSS;
    (document.head || document.documentElement).appendChild(s);
  }

  function h(html) {
    var d = document.createElement('div');
    d.innerHTML = html.trim();
    return d.firstElementChild;
  }

  function build() {
    if (root) { return; }
    injectCSS();
    root = h('<div id="vx-root"></div>');
    var bubble = h('<div id="vx-bubble" title="VoyagerX for Gemini">◈</div>');
    panel = h(
      '<div id="vx-panel">' +
      '<div id="vx-head">' +
      '<div id="vx-title"><b>VoyagerX</b><span style="font-size:11px;color:#9aa0a6" id="vx-ver"></span>' +
      '<button id="vx-close" style="margin-left:auto">×</button></div>' +
      '<div id="vx-tabs">' +
      '<button data-t="timeline" class="vx-on">时间线</button>' +
      '<button data-t="folders">文件夹</button>' +
      '<button data-t="prompts">提示词</button>' +
      '<button data-t="export">导出</button>' +
      '</div></div><div id="vx-body"></div></div>'
    );
    root.appendChild(bubble);
    root.appendChild(panel);
    (document.body || document.documentElement).appendChild(root);
    body = panel.querySelector('#vx-body');

    bubble.addEventListener('click', function () { toggle(); });
    panel.querySelector('#vx-close').addEventListener('click', function () { close(); });
    panel.querySelectorAll('#vx-tabs button').forEach(function (b) {
      b.addEventListener('click', function () {
        tab = b.getAttribute('data-t');
        panel.querySelectorAll('#vx-tabs button').forEach(function (x) {
          x.classList.toggle('vx-on', x === b);
        });
        render();
      });
    });
    var ver = panel.querySelector('#vx-ver');
    if (ver) { ver.textContent = 'v' + VX.version; }
  }

  function toggle() {
    if (!panel) { build(); }
    var open = panel.classList.toggle('vx-open');
    if (open) { render(); }
  }
  function close() { if (panel) { panel.classList.remove('vx-open'); } }
  function open() {
    if (!panel) { build(); }
    panel.classList.add('vx-open');
    render();
  }
  function isOpen() { return !!(panel && panel.classList.contains('vx-open')); }

  /* ---------------- 渲染 ---------------- */
  function render() {
    if (!body) { return; }
    /* 记录滚动位置，重绘后恢复 —— 否则点星标/归档会把列表弹回顶部。
       注意必须在下一帧恢复：innerHTML 清空后浏览器会立刻把 scrollTop 归零，
       当帧赋值无效，需等布局重算完成。 */
    var keepScroll = body.scrollTop;
    body.innerHTML = '';
    if (tab === 'timeline') { renderTimeline(); }
    else if (tab === 'folders') { renderFolders(); }
    else if (tab === 'prompts') { renderPrompts(); }
    else { renderExport(); }
    if (keepScroll > 0) {
      body.scrollTop = keepScroll;
      requestAnimationFrame(function () { body.scrollTop = keepScroll; });
    }
  }

  function renderTimeline() {
    var list = VX.turns();
    var st = h('<div class="vx-stat"></div>');
    st.textContent = '已识别 ' + list.length + ' 条对话 · 来自 ' + VX.siteName() +
      ' · 点条目可跳回原位置';
    body.appendChild(st);

    if (!list.length) {
      body.appendChild(h(
        '<div class="vx-empty"><b>没有抓到对话内容</b>' +
        '可能是页面结构变化、或当前没有对话。<br>' +
        '可点下方「框选抓取」手动选取页面文本。</div>'
      ));
      body.appendChild(btn('框选抓取', 'vx-primary', function () {
        var m = VX.fromSelection();
        if (!m.length) { alert('请先在页面上框选一段对话文本，再点此按钮'); return; }
        VX.addManual(m);
        render();
        if (onChange) { onChange(); }
      }));
      return;
    }

    for (var i = 0; i < list.length; i++) {
      /* 每轮独立绑定 t —— 若用 var 声明，所有闭包共享同一变量，
         点击第 1 条的星标会作用到最后一条（真实浏览器点击才暴露的 bug） */
      (function (t, idx) {
        var isU = t.role === 'user';
        var starred = VX.isStar(t.key);
        var f = VX.folderOf(t.key);
        var item = h(
          '<div class="vx-item" data-k="' + VX.esc(t.key) + '">' +
          '<div class="vx-badge ' + (isU ? 'vx-u' : 'vx-m') + '">' + (isU ? '我' : 'AI') + '</div>' +
          '<div class="vx-body-t"><div class="vx-txt">' + VX.esc(t.text) + '</div>' +
          '<div class="vx-meta"><span>#' + (idx + 1) + '</span>' +
          (f ? '<span class="vx-tag">📁 ' + VX.esc(f) + '</span>' : '') +
          (starred ? '<span class="vx-tag">★ 星标</span>' : '') +
          '<span class="vx-file" data-file="1" style="cursor:pointer;color:#4f8cff">归档</span>' +
          '</div></div>' +
          '<div class="vx-badges ' + (starred ? 'vx-on' : '') + '" data-star="1">★</div>' +
          '</div>'
        );
        item.addEventListener('click', function (e) {
          var ts = e.target.getAttribute ? e.target.getAttribute('data-star') : null;
          var tf = e.target.getAttribute ? e.target.getAttribute('data-file') : null;
          if (ts) {
            e.stopPropagation();
            VX.toggleStar(t.key);
            render();
            return;
          }
          if (tf) {
            e.stopPropagation();
            fileTurnUI(t);
            return;
          }
          jumpTo(t);
        });
        body.appendChild(item);
      })(list[i], i);
    }
    body.appendChild(h('<div class="vx-note">说明：页面未提供逐条消息时间戳，这里不编造时间，仅按出现顺序编号。<br>' +
      '点右上角 ★ 可加星标；在「文件夹」页可归档到自建文件夹。</div>'));
  }

  function pad(n) { return n < 10 ? '0' + n : '' + n; }

  /* 归档到文件夹：用面板内输入框，不依赖原生 prompt（部分环境会拦截） */
  function fileTurnUI(t) {
    var names = VX.folders();
    var box = h('<div class="vx-item" style="cursor:default;flex-direction:column;align-items:stretch">' +
      '<div class="vx-meta" style="margin:0 0 6px">选择目标文件夹</div>' +
      '<div class="vx-row"><input class="vx-inp" id="vx-fn" placeholder="输入新名称，或点下方已有文件夹">' +
      '<button class="vx-btn vx-primary" id="vx-fok">确定</button>' +
      '<button class="vx-btn" id="vx-fcancel">取消</button></div>' +
      (names.length ? '<div class="vx-act" id="vx-flist">' +
        names.map(function (n) { return '<button class="vx-btn" data-n="' + VX.esc(n) + '">' + VX.esc(n) + '</button>'; }).join('') +
        '</div>' : '') +
      '</div>');

    function closeBox() { if (box.parentNode) { box.parentNode.removeChild(box); } }
    function doFile(name) {
      var added = VX.fileTurn(name, t.key);
      closeBox();
      render();
      alert(added ? '已归档到「' + name + '」' : '已从「' + name + '」移除');
    }

    box.querySelector('#vx-fok').addEventListener('click', function () {
      var v = box.querySelector('#vx-fn').value.trim();
      if (!v) { alert('请输入文件夹名称'); return; }
      VX.createFolder(v);
      doFile(v);
    });
    box.querySelector('#vx-fcancel').addEventListener('click', closeBox);
    var list = box.querySelector('#vx-flist');
    if (list) {
      list.querySelectorAll('button').forEach(function (b) {
        b.addEventListener('click', function () { doFile(b.getAttribute('data-n')); });
      });
    }
    box.querySelector('#vx-fn').addEventListener('keydown', function (e) {
      if (e.key === 'Enter') { box.querySelector('#vx-fok').click(); }
    });

    var target = body.querySelector('.vx-item[data-k="' + (window.CSS && CSS.escape ? CSS.escape(t.key) : t.key) + '"]');
    if (target && target.parentNode) { target.parentNode.insertBefore(box, target.nextSibling); }
    else { body.insertBefore(box, body.firstChild); }
    setTimeout(function () { box.querySelector('#vx-fn').focus(); }, 30);
  }

  function jumpTo(t) {
    if (t.el && t.el.scrollIntoView) {
      t.el.scrollIntoView({ behavior: 'smooth', block: 'center' });
      t.el.classList.add('vx-flash');
      setTimeout(function () { t.el.classList.remove('vx-flash'); }, 1800);
    } else {
      var item = body.querySelector('.vx-item[data-k="' + (window.CSS && CSS.escape ? CSS.escape(t.key) : t.key) + '"]');
      if (item) { item.classList.add('vx-sel'); setTimeout(function () { item.classList.remove('vx-sel'); }, 1600); }
      alert('这条是从框选抓取来的，没有原始位置可跳转。');
    }
  }

  function renderFolders() {
    var names = VX.folders();
    var row = h('<div class="vx-row"><input class="vx-inp" placeholder="新文件夹名称" id="vx-newf">' +
      '<button class="vx-btn vx-primary" id="vx-addf">新建</button></div>');
    body.appendChild(row);
    row.querySelector('#vx-addf').addEventListener('click', function () {
      var inp = row.querySelector('#vx-newf');
      var n = inp.value.trim();
      if (!n) { return; }
      VX.createFolder(n);
      inp.value = '';
      render();
    });

    if (!names.length) {
      body.appendChild(h('<div class="vx-empty"><b>还没有文件夹</b>新建一个，然后在时间线里把条目归档进去。</div>'));
      return;
    }
    var list = VX.turns();
    for (var i = 0; i < names.length; i++) {
      /* 同样用 IIFE 隔离 n，避免所有文件夹的重命名/删除都作用到最后一个 */
      (function (n) {
      var keys = VX.state.folders[n].turns || [];
      var card = h('<div class="vx-item" style="cursor:default"><div class="vx-badge vx-m">📁</div>' +
        '<div class="vx-body-t"><div class="vx-txt" style="max-height:none">' + VX.esc(n) + '</div>' +
        '<div class="vx-meta"><span>' + keys.length + ' 条</span></div></div></div>');
      var act = h('<div class="vx-act">' +
        '<button class="vx-btn" data-a="ren">重命名</button>' +
        '<button class="vx-btn vx-danger" data-a="del">删除</button></div>');
      card.querySelector('[data-a="ren"]').addEventListener('click', function () {
        var old = n;
        var inp = h('<input class="vx-inp" placeholder="输入新名称">');
        var row2 = h('<div class="vx-row" style="flex-wrap:wrap"><span style="font-size:12px;color:#8a94a6">重命名</span></div>');
        row2.appendChild(inp);
        var btns = h('<div class="vx-act"><button class="vx-btn vx-primary" data-a="rok">确定</button>' +
          '<button class="vx-btn" data-a="rcancel">取消</button></div>');
        row2.appendChild(btns);
        body.insertBefore(row2, act.nextSibling);
        inp.focus();
        btns.querySelector('[data-a="rok"]').addEventListener('click', function () {
          var nn = inp.value.trim();
          if (!nn) { alert('请输入新名称'); return; }
          VX.renameFolder(old, nn);
          render();
        });
        btns.querySelector('[data-a="rcancel"]').addEventListener('click', function () {
          if (row2.parentNode) { row2.parentNode.removeChild(row2); }
        });
        inp.addEventListener('keydown', function (e) {
          if (e.key === 'Enter') { btns.querySelector('[data-a="rok"]').click(); }
        });
      });
      card.querySelector('[data-a="del"]').addEventListener('click', function () {
        var nm = n;
        var row2 = h('<div class="vx-row" style="color:#e5484d;font-size:12px;flex-wrap:wrap">' +
          '<span>确认删除「' + VX.esc(nm) + '」？归档记录会一并清除。</span>' +
          '<button class="vx-btn vx-danger" data-a="dyes">删除</button>' +
          '<button class="vx-btn" data-a="dno">取消</button></div>');
        body.insertBefore(row2, act.nextSibling);
        row2.querySelector('[data-a="dyes"]').addEventListener('click', function () {
          VX.deleteFolder(nm);
          render();
        });
        row2.querySelector('[data-a="dno"]').addEventListener('click', function () {
          if (row2.parentNode) { row2.parentNode.removeChild(row2); }
        });
      });
      body.appendChild(card);
      body.appendChild(act);

      for (var j = 0; j < keys.length; j++) {
        (function (k) {
          var found = null;
          for (var q = 0; q < list.length; q++) { if (list[q].key === k) { found = list[q]; break; } }
          if (!found) { return; }
          var it = h('<div class="vx-item" style="margin-left:24px">' +
            '<div class="vx-badge ' + (found.role === 'user' ? 'vx-u' : 'vx-m') + '">' +
            (found.role === 'user' ? '我' : 'AI') + '</div>' +
            '<div class="vx-body-t"><div class="vx-txt">' + VX.esc(found.text) + '</div></div></div>');
          it.addEventListener('click', function () { jumpTo(found); });
          body.appendChild(it);
        })(keys[j]);
      }
      })(names[i]);
    }
  }

  function renderPrompts() {
    var row = h('<div class="vx-row"><input class="vx-inp" placeholder="提示词标题（可空）" id="vx-ptitle">' +
      '<button class="vx-btn vx-primary" id="vx-addp">添加</button></div>');
    body.appendChild(row);
    var hint = h('<div class="vx-hint">「添加」会把当前输入框里的文字存成提示词；点「插入」可回填到 Gemini 输入框。</div>');
    body.appendChild(hint);
    row.querySelector('#vx-addp').addEventListener('click', function () {
      var txt = VX.readInput();
      if (!txt || !txt.trim()) { alert('输入框里没有内容，先在 Gemini 输入框写点什么'); return; }
      var title = row.querySelector('#vx-ptitle').value.trim();
      VX.addPrompt(title, txt);
      row.querySelector('#vx-ptitle').value = '';
      render();
    });

    var ps = VX.prompts();
    if (!ps.length) {
      body.appendChild(h('<div class="vx-empty"><b>提示词库是空的</b>常用指令存进来，一键插入。</div>'));
      return;
    }
    for (var i = 0; i < ps.length; i++) {
      (function (p) {
        var card = h('<div class="vx-item" style="cursor:default"><div class="vx-badge vx-m">P</div>' +
          '<div class="vx-body-t"><div class="vx-txt">' + VX.esc(p.body) + '</div>' +
          '<div class="vx-meta"><span>' + VX.esc(p.title) + '</span></div></div></div>');
        var act = h('<div class="vx-act">' +
          '<button class="vx-btn" data-a="ins">插入输入框</button>' +
          '<button class="vx-btn" data-a="copy">复制</button>' +
          '<button class="vx-btn vx-danger" data-a="del">删除</button></div>');
        act.querySelector('[data-a="ins"]').addEventListener('click', function () {
          if (VX.insertToInput(p.body)) { alert('已插入到输入框'); }
          else { alert('没找到输入框'); }
        });
        act.querySelector('[data-a="copy"]').addEventListener('click', function () {
          if (navigator.clipboard && navigator.clipboard.writeText) {
            navigator.clipboard.writeText(p.body);
            alert('已复制');
          } else {
            var ta = document.createElement('textarea');
            ta.value = p.body; document.body.appendChild(ta); ta.select();
            try { document.execCommand('copy'); } catch (e) { }
            document.body.removeChild(ta);
          }
        });
        act.querySelector('[data-a="del"]').addEventListener('click', function () {
          VX.delPrompt(p.id); render();
        });
        body.appendChild(card);
        body.appendChild(act);
      })(ps[i]);
    }
  }

  function renderExport() {
    var list = VX.turns();
    body.appendChild(h('<div class="vx-stat">当前可导出 ' + list.length + ' 条对话</div>'));
    body.appendChild(h(
      '<div class="vx-hint">导出的是**重排版文本**，不是界面截图：MD / JSON 保留完整原文，PNG 为 900px 宽长图（超 9000px 自动截断）。</div>'
    ));
    var acts = h('<div class="vx-act">' +
      '<button class="vx-btn vx-primary" data-a="md">导出 Markdown</button>' +
      '<button class="vx-btn vx-primary" data-a="json">导出 JSON</button>' +
      '<button class="vx-btn vx-primary" data-a="png">导出 PNG 长图</button>' +
      '</div>');
    acts.querySelector('[data-a="md"]').addEventListener('click', function () {
      VX.exportFile(VX.fileName('md'), VX.buildMarkdown(list, 'Gemini 对话导出'), 'text/markdown;charset=utf-8');
    });
    acts.querySelector('[data-a="json"]').addEventListener('click', function () {
      VX.exportFile(VX.fileName('json'), VX.buildJSON(list), 'application/json;charset=utf-8');
    });
    acts.querySelector('[data-a="png"]').addEventListener('click', function () {
      try {
        var url = VX.buildPNG(list, 'Gemini 对话导出');
        VX.exportImage(VX.fileName('png'), url);
      } catch (e) {
        alert('PNG 生成失败：' + e.message);
      }
    });
    body.appendChild(acts);

    var more = h('<div class="vx-act">' +
      '<button class="vx-btn" data-a="sel">框选抓取</button>' +
      '<button class="vx-btn" data-a="re">重新识别</button>' +
      '<button class="vx-btn vx-danger" data-a="clr">清空本地数据</button>' +
      '</div>');
    more.querySelector('[data-a="sel"]').addEventListener('click', function () {
      var m = VX.fromSelection();
      if (!m.length) { alert('请先框选页面上的对话文本'); return; }
      VX.addManual(m); render();
    });
    more.querySelector('[data-a="re"]').addEventListener('click', function () {
      VX.extract(); render();
    });
    more.querySelector('[data-a="clr"]').addEventListener('click', function () {
      var row2 = h('<div class="vx-row" style="color:#e5484d;font-size:12px;flex-wrap:wrap">' +
        '<span>确认清空所有星标、文件夹与提示词？此操作不可撤销。</span>' +
        '<button class="vx-btn vx-danger" data-a="cyes">清空</button>' +
        '<button class="vx-btn" data-a="cno">取消</button></div>');
      body.insertBefore(row2, more.nextSibling);
      row2.querySelector('[data-a="cyes"]').addEventListener('click', function () {
        VX.reset(); render();
      });
      row2.querySelector('[data-a="cno"]').addEventListener('click', function () {
        if (row2.parentNode) { row2.parentNode.removeChild(row2); }
      });
    });
    body.appendChild(more);
    body.appendChild(h('<div class="vx-note">数据全部存在本机 localStorage，扩展不联网、不上传任何对话内容。</div>'));
  }

  function btn(text, cls, fn) {
    var b = h('<button class="vx-btn ' + (cls || '') + '">' + text + '</button>');
    b.addEventListener('click', fn);
    return b;
  }

  VX.ui = {
    build: build,
    toggle: toggle,
    open: open,
    close: close,
    isOpen: isOpen,
    render: render,
    onChange: function (fn) { onChange = fn; }
  };
  })();

  /* ====================== 内嵌 content.js —— 入口与增量刷新 ====================== */
  (function () {
  'use strict';

  'use strict';
  if (!window.VX) { return; }
  var VX = window.VX;

  /* ---------- 下载：扩展环境走 background，普通网页走 a[download] ---------- */
  var isExtension = !!(window.chrome && chrome.runtime && chrome.runtime.id);
  VX.downloadViaBackground = function (filename, url) {
    return new Promise(function (resolve) {
      try {
        chrome.runtime.sendMessage({ type: 'vx-download', filename: filename, url: url }, function (res) {
          if (chrome.runtime.lastError) {
            VX.downloadDataURL(filename, url);
            resolve(false);
            return;
          }
          resolve(!!(res && res.ok));
        });
      } catch (e) {
        VX.downloadDataURL(filename, url);
        resolve(false);
      }
    });
  };

  /* ---------- 增量刷新 ---------- */
  var timer = null, lastCount = -1;
  function scheduleRefresh(force) {
    if (timer) { clearTimeout(timer); }
    timer = setTimeout(function () {
      timer = null;
      var list = VX.extract();
      if (force || list.length !== lastCount) {
        lastCount = list.length;
        if (VX.ui && VX.ui.isOpen()) { VX.ui.render(); }
      }
    }, 600);
  }

  function boot() {
    if (!VX.ui) { return; }
    VX.ui.build();
    VX.extract();
    lastCount = VX.turns().length;

    /* Gemini 是 SPA，DOM 持续变化，用 MutationObserver 盯着 */
    var obs = new MutationObserver(function () { scheduleRefresh(false); });
    try {
      obs.observe(document.body, { childList: true, subtree: true, characterData: false });
    } catch (e) { /* body 未就绪时忽略 */ }

    /* 键盘快捷键：Alt+V 开合面板 */
    document.addEventListener('keydown', function (e) {
      if (e.altKey && (e.key === 'v' || e.key === 'V')) {
        e.preventDefault();
        VX.ui.toggle();
      }
    });
  }

  if (document.body) { boot(); }
  else {
    document.addEventListener('DOMContentLoaded', boot);
  }
  })();
})();
