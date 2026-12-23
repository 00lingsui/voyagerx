/*!
 * VoyagerX for Gemini — core.js
 * 纯前端、零依赖、可审计。同时被「Chrome/Edge MV3 扩展」与「油猴脚本」复用。
 *
 * 设计原则：
 *  1) 不伪造数据 —— 页面没有的时间戳绝不编造，时间列留空并注明来源。
 *  2) 分层提取 —— 站点规则优先，通用启发式兜底。
 *  3) 数据不出本机 —— 全部写在 localStorage，扩展不申请网络权限。
 */
(function () {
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
