/**
 * VoyagerX 逻辑自测 —— 在 Node 里模拟 DOM，验证核心函数真实可用。
 * 不是只查语法，而是真的跑一遍提取、角色判定、导出。
 */
const fs = require('fs');
const path = require('path');
const vm = require('vm');

/* ---------- 极简 DOM 模拟（够 core.js 用到的那部分） ---------- */
class FakeClassList {
  constructor(el) { this.el = el; }
  toString() { return this.el.className || ''; }
  get baseVal() { return this.el.className || ''; }
}
class FakeElement {
  constructor(tag, opts = {}) {
    this.tagName = (tag || 'div').toUpperCase();
    this.className = opts.className || '';
    this.children = [];
    this.attrs = opts.attrs || {};
    this._text = opts.text || '';
    this.innerText = opts.innerText !== undefined ? opts.innerText : this._text;
    this.parentElement = null;
    this.offsetParent = opts.offsetParent === undefined ? {} : opts.offsetParent;
    this.value = opts.value;
    this._order = opts.order || 0;
    this._rect = opts.rect || { left: 0, top: 0, width: 100, height: 20, right: 100, bottom: 20 };
  }
  setAttribute(k, v) { this.attrs[k] = v; }
  getAttribute(k) { return this.attrs[k] !== undefined ? this.attrs[k] : null; }
  querySelector() { return null; }
  querySelectorAll() { return []; }
  appendChild(c) { c.parentElement = this; this.children.push(c); return c; }
  removeChild(c) { this.children = this.children.filter(x => x !== c); }
  getBoundingClientRect() { return this._rect; }
  compareDocumentPosition(other) {
    if (!other || !other._order) { return 0; }
    return this._order < other._order ? FakeNode.DOCUMENT_POSITION_FOLLOWING
                                     : FakeNode.DOCUMENT_POSITION_PRECEDING;
  }
  scrollIntoView() { }
  dispatchEvent() { return true; }
  focus() { }
  addEventListener() { }
  click() { }
}
class FakeDocument {
  constructor() { this._map = new Map(); this.body = new FakeElement('body'); this._all = []; }
  register(el, selectors) { for (const s of selectors) { if (!this._map.has(s)) this._map.set(s, []); this._map.get(s).push(el); } }
  querySelectorAll(sel) {
    if (sel === 'div, section, article, li, p, span') return this._all;
    const out = [];
    for (const [s, list] of this._map) { if (s === sel) out.push(...list); }
    return out;
  }
  querySelector(sel) { const r = this.querySelectorAll(sel); return r.length ? r[0] : null; }
  createElement(tag) { return new FakeElement(tag); }
  getElementById() { return null; }
}
class FakeNode {
  static DOCUMENT_POSITION_FOLLOWING = 4;
  static DOCUMENT_POSITION_PRECEDING = 2;
}

function makeEnv() {
  const doc = new FakeDocument();
  const store = {};
  const win = {
    document: doc,
    Node: FakeNode,
    location: { hostname: 'gemini.google.com' },
    localStorage: {
      getItem: k => (k in store ? store[k] : null),
      setItem: (k, v) => { store[k] = String(v); },
      removeItem: k => { delete store[k]; }
    },
    console,
    setTimeout, clearTimeout,
    Blob: class Blob { constructor(a) { this.parts = a; } },
    URL: { createObjectURL: () => 'blob:fake', revokeObjectURL: () => { } },
    btoa: s => Buffer.from(s, 'binary').toString('base64'),
    encodeURIComponent, decodeURIComponent, unescape,
    Date, Math, JSON, Set, Map, Array, Object, String, Number, RegExp, Error, isNaN, parseInt, parseFloat,
    HTMLTextAreaElement: class HTMLTextAreaElement {
      constructor() { this._v = ''; }
      get value() { return this._v; }
      set value(v) { this._v = v; }
    },
    HTMLInputElement: class HTMLInputElement {
      constructor() { this._v = ''; }
      get value() { return this._v; }
      set value(v) { this._v = v; }
    },
    Event: class Event { constructor(t) { this.type = t; } },
    InputEvent: class InputEvent { constructor(t) { this.type = t; } }
  };
  win.window = win;
  win.self = win;
  win.globalThis = win;
  const ctx = vm.createContext(win);
  return { ctx, doc };
}

/* ---------- 装载 core.js ---------- */
function loadCore() {
  const { ctx, doc } = makeEnv();
  const code = fs.readFileSync(path.join(__dirname, 'extension', 'core.js'), 'utf-8');
  vm.runInContext(code, ctx);
  return { ctx, doc };
}

let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ✓ ' + name); }
  else { fail++; console.log('  ✗ ' + name + (detail ? '  → ' + detail : '')); }
}

/* ============ 测试 1：Gemini 规则提取 ============ */
console.log('\n[1] Gemini 规则提取');
{
  const { ctx, doc } = loadCore();
  const uq = new FakeElement('user-query', { innerText: '帮我整理这份环评报告的排放数据', order: 1 });
  const mr = new FakeElement('model-response', { innerText: '一、废气排放\n- NOx: 38 mg/m3\n- 颗粒物: 12.4 mg/m3', order: 2 });
  doc.register(uq, ['user-query', '.user-query-container', '.user-query', '[data-test-id="user-query"]']);
  doc.register(mr, ['model-response', '.model-response-text', '.model-response', '[data-test-id="model-response"]']);

  const list = ctx.VX.extract();
  check('抓到 2 条', list.length === 2, '实际 ' + list.length);
  check('第 1 条为 user', list[0] && list[0].role === 'user');
  check('第 2 条为 model', list[1] && list[1].role === 'model');
  check('角色分配正确（user 在前）', list[0] && list[0].role === 'user' && list[1] && list[1].role === 'model');
  check('文本完整保留换行', list[1] && list[1].text.includes('NOx'));
  check('时间戳不伪造（ts 为 null）', list.every(t => t.ts === null));
  check('采集时刻有记录', list.every(t => typeof t.capturedAt === 'number'));
  check('提取来源标记为规则', ctx.VX.source() === 'rule:Gemini', ctx.VX.source());
}

/* ============ 测试 2：去重 ============ */
console.log('\n[2] 重复内容去重');
{
  const { ctx, doc } = loadCore();
  const a = new FakeElement('user-query', { innerText: '同一个问题' });
  const b = new FakeElement('user-query', { innerText: '同一个问题' });
  doc.register(a, ['user-query']);
  doc.register(b, ['user-query']);
  const list = ctx.VX.extract();
  check('相同内容只保留一条', list.length === 1, '实际 ' + list.length);
}

/* ============ 测试 3：星标与文件夹 ============ */
console.log('\n[3] 星标与文件夹');
{
  const { ctx } = loadCore();
  const key = 'user::测试条目';
  check('初始未加星', ctx.VX.isStar(key) === false);
  ctx.VX.toggleStar(key);
  check('加星成功', ctx.VX.isStar(key) === true);
  ctx.VX.toggleStar(key);
  check('取消加星成功', ctx.VX.isStar(key) === false);

  ctx.VX.toggleStar(key);
  ctx.VX.createFolder('环评资料');
  check('文件夹已创建', ctx.VX.folders().includes('环评资料'));
  const added = ctx.VX.fileTurn('环评资料', key);
  check('归档成功', added === true);
  check('查到所属文件夹', ctx.VX.folderOf(key) === '环评资料');
  const removed = ctx.VX.fileTurn('环评资料', key);
  check('再点可取消归档', removed === false && ctx.VX.folderOf(key) === null);

  ctx.VX.renameFolder('环评资料', '环评归档');
  check('重命名生效', ctx.VX.folders().includes('环评归档') && !ctx.VX.folders().includes('环评资料'));
}

/* ============ 测试 4：提示词库 ============ */
console.log('\n[4] 提示词库');
{
  const { ctx } = loadCore();
  const p = ctx.VX.addPrompt('翻译', '请把下面这段翻译成英文');
  check('添加成功', !!p && ctx.VX.prompts().length === 1);
  check('标题用传入值', p.title === '翻译');
  const p2 = ctx.VX.addPrompt('', '这是一段没有单独标题的提示词内容');
  check('无标题时回填正文前 18 字', p2.title === '这是一段没有单独标题的提示词内容'.slice(0, 18), p2.title);
  ctx.VX.delPrompt(p.id);
  check('删除成功', ctx.VX.prompts().length === 1);
  ctx.VX.delPrompt(p2.id);
  check('全部删除', ctx.VX.prompts().length === 0);
  const empty = ctx.VX.addPrompt('x', '   ');
  check('空白正文不创建', empty === null);

  /* 回归：同一毫秒内连续添加，id 不能重复（曾用 Date.now() 导致撞 id、误删） */
  const a1 = ctx.VX.addPrompt('A', '内容甲');
  const a2 = ctx.VX.addPrompt('B', '内容乙');
  const a3 = ctx.VX.addPrompt('C', '内容丙');
  check('连续添加 id 不重复', a1.id !== a2.id && a2.id !== a3.id && a1.id !== a3.id);
  ctx.VX.delPrompt(a1.id);
  check('删第一条后仍剩两条', ctx.VX.prompts().length === 2);
  check('删第一条不影响其他', ctx.VX.prompts().some(p => p.id === a2.id) && ctx.VX.prompts().some(p => p.id === a3.id));
  ctx.VX.delPrompt(a2.id);
  ctx.VX.delPrompt(a3.id);
  check('全部清空', ctx.VX.prompts().length === 0);
}

/* ============ 测试 5：Markdown 导出 ============ */
console.log('\n[5] Markdown 导出');
{
  const { ctx } = loadCore();
  const list = [
    { role: 'user', text: '第一条问题', key: 'k1', ts: null, capturedAt: Date.now() },
    { role: 'model', text: '第二条回答\n第二行', key: 'k2', ts: null, capturedAt: Date.now() }
  ];
  const md = ctx.VX.buildMarkdown(list, '测试导出');
  check('含一级标题', md.includes('# 测试导出'));
  check('含来源说明', md.includes('来源：gemini.google.com'));
  check('含条数', md.includes('共 2 条'));
  check('标注时间说明（不伪造）', md.includes('页面未提供逐条消息时间戳'));
  check('角色标为「我」', md.includes('## 1. 我'));
  check('角色标为「AI」', md.includes('## 2. AI'));
  check('保留原文换行', md.includes('第二条回答\n第二行'));
}

/* ============ 测试 6：JSON 导出 ============ */
console.log('\n[6] JSON 导出');
{
  const { ctx } = loadCore();
  const list = [
    { role: 'user', text: '问题', key: 'k1', ts: null, capturedAt: Date.now() },
    { role: 'model', text: '回答', key: 'k2', ts: null, capturedAt: Date.now() }
  ];
  const obj = JSON.parse(ctx.VX.buildJSON(list));
  check('是合法 JSON', !!obj);
  check('app 标识正确', obj.app === 'VoyagerX');
  check('source 正确', obj.source === 'gemini.google.com');
  check('条数正确', obj.count === 2 && obj.turns.length === 2);
  check('ts 为 null（不伪造）', obj.turns.every(t => t.ts === null));
  check('含时间戳说明字段', typeof obj.timestampNote === 'string' && obj.timestampNote.length > 0);
  check('capturedAt 为 ISO 串', /^\d{4}-\d{2}-\d{2}T/.test(obj.turns[0].capturedAt));
}

/* ============ 测试 7：文件名 ============ */
console.log('\n[7] 文件名生成');
{
  const { ctx } = loadCore();
  const fn = ctx.VX.fileName('md');
  check('含域名', fn.includes('gemini.google.com'));
  check('扩展名正确', fn.endsWith('.md'));
  check('含日期格式', /\d{8}-\d{4}\.md$/.test(fn), fn);
}

/* ============ 测试 8：框选抓取 ============ */
console.log('\n[8] 框选抓取（兜底路径）');
{
  const { ctx } = loadCore();
  ctx.window.getSelection = () => ({
    isCollapsed: false,
    toString: () => '你：这是我的问题\nGemini：这是我的回答'
  });
  const m = ctx.VX.fromSelection();
  check('切出 2 段', m.length === 2, '实际 ' + m.length);
  check('第一段是 user', m[0] && m[0].role === 'user');
  check('第二段是 model', m[1] && m[1].role === 'model');
  check('内容正确', m[1] && m[1].text.includes('这是我的回答'));

  ctx.window.getSelection = () => ({ isCollapsed: true, toString: () => '' });
  check('未选中文本时返回空', ctx.VX.fromSelection().length === 0);
}

/* ============ 测试 9：输入框写入 ============ */
console.log('\n[9] 输入框写入');
{
  const { ctx, doc } = loadCore();
  /* 关键：textarea 必须真的是 HTMLTextAreaElement 实例，
     因为 core.js 走的是 Object.getOwnPropertyDescriptor(proto,'value').set.call(el,...) 这条路 */
  const ta = new ctx.HTMLTextAreaElement();
  ta.tagName = 'TEXTAREA';
  ta.children = [];
  ta.offsetParent = {};
  ta.focus = () => { };
  ta.dispatchEvent = () => true;
  ta.addEventListener = () => { };
  ta.getAttribute = () => null;
  doc.register(ta, ['textarea']);
  ctx.document.querySelectorAll = (sel) => (sel.indexOf('textarea') >= 0 ? [ta] : []);

  const ok = ctx.VX.insertToInput('插入的提示词');
  check('插入返回 true', ok === true);
  check('输入框值已写入', ta.value === '插入的提示词', JSON.stringify(ta.value));
  check('可读回输入框', ctx.VX.readInput() === '插入的提示词');
  check('能定位到输入框', ctx.VX.findInput() === ta);
}

/* ============ 测试 10：站点规则覆盖 ============ */
console.log('\n[10] 站点规则覆盖');
{
  const cases = [
    ['chatgpt.com', 'ChatGPT'],
    ['chat.openai.com', 'ChatGPT'],
    ['claude.ai', 'Claude'],
    ['www.doubao.com', '豆包'],
    ['chat.deepseek.com', 'DeepSeek'],
    ['yuanbao.tencent.com', '腾讯元宝'],
    ['kimi.moonshot.cn', 'Kimi']
  ];
  for (const [host, expect] of cases) {
    const { ctx } = loadCore();
    ctx.location.hostname = host;
    check(host + ' → ' + expect, ctx.VX.siteName() === expect, ctx.VX.siteName());
  }
}

console.log('\n════════════════════════════');
console.log('通过 ' + pass + ' 项，失败 ' + fail + ' 项');
console.log('════════════════════════════');
process.exit(fail ? 1 : 0);
