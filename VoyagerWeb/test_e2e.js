/**
 * 真实浏览器端到端验证（CDP + 无头 Edge）
 * 验证：面板渲染、点击导出是否真的触发下载、下载文件内容是否正确。
 */
const { spawn } = require('child_process');
const fs = require('fs');
const path = require('path');
const os = require('os');
const http = require('http');

const EDGE = 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe';
const PAGE = 'file:///C:/Users/f/WorkBuddy/2026-10-22-22-20-05/VoyagerWeb/demo.html';
const PORT = 9333;
const DL = path.join(os.tmpdir(), 'vx_dl_' + Date.now());

fs.mkdirSync(DL, { recursive: true });

const profile = path.join(os.tmpdir(), 'vx_profile_' + Date.now());
const args = [
  '--headless=new', '--disable-gpu', '--no-sandbox', '--no-first-run',
  '--remote-debugging-port=' + PORT,
  '--user-data-dir=' + profile,
  '--window-size=1200,900'
];
if (fs.existsSync(EDGE)) {
  args.push('--enable-features=NetworkService');
}
args.push(PAGE);

const proc = spawn(EDGE, args, { stdio: 'ignore', detached: false });

function getJSON(url) {
  return new Promise((res, rej) => {
    http.get(url, r => {
      let d = '';
      r.on('data', c => d += c);
      r.on('end', () => { try { res(JSON.parse(d)); } catch (e) { rej(e); } });
    }).on('error', rej);
  });
}
const sleep = ms => new Promise(r => setTimeout(r, ms));

async function waitForDevTools() {
  for (let i = 0; i < 40; i++) {
    try { return await getJSON(`http://127.0.0.1:${PORT}/json/list`); }
    catch (e) { await sleep(500); }
  }
  throw new Error('DevTools 端点未就绪');
}

/* 极简 WebSocket 客户端（够用即可，避免引依赖） */
const net = require('net');
const crypto = require('crypto');

class WS {
  constructor(url) {
    const u = new URL(url);
    this.host = u.hostname;
    this.port = u.port || 80;
    this.path = u.pathname + u.search;
    this.buf = Buffer.alloc(0);
    this.handlers = [];
  }
  connect() {
    return new Promise((resolve, reject) => {
      const key = crypto.randomBytes(16).toString('base64');
      this.sock = net.connect(this.port, this.host, () => {
        this.sock.write(
          `GET ${this.path} HTTP/1.1\r\nHost: ${this.host}:${this.port}\r\n` +
          `Upgrade: websocket\r\nConnection: Upgrade\r\n` +
          `Sec-WebSocket-Key: ${key}\r\nSec-WebSocket-Version: 13\r\n\r\n`
        );
      });
      let handshake = false;
      this.sock.on('data', chunk => {
        if (!handshake) {
          const s = chunk.toString('latin1');
          const i = s.indexOf('\r\n\r\n');
          if (i < 0) { return; }
          handshake = true;
          this.buf = Buffer.concat([this.buf, chunk.slice(Buffer.byteLength(s.slice(0, i + 4), 'latin1'))]);
          resolve();
          this.drain();
          return;
        }
        this.buf = Buffer.concat([this.buf, chunk]);
        this.drain();
      });
      this.sock.on('error', reject);
    });
  }
  drain() {
    while (this.buf.length >= 2) {
      const b1 = this.buf[0], b2 = this.buf[1];
      const opcode = b1 & 0x0f;
      let len = b2 & 0x7f;
      let off = 2;
      if (len === 126) { if (this.buf.length < 4) return; len = this.buf.readUInt16BE(2); off = 4; }
      else if (len === 127) { if (this.buf.length < 10) return; len = Number(this.buf.readBigUInt64BE(2)); off = 10; }
      if (this.buf.length < off + len) return;
      const payload = this.buf.slice(off, off + len).toString('utf8');
      this.buf = this.buf.slice(off + len);
      if (opcode === 1) {
        let msg;
        try { msg = JSON.parse(payload); } catch (e) { continue; }
        this.handlers.forEach(h => h(msg));
      }
    }
  }
  send(str) {
    const data = Buffer.from(str, 'utf8');
    const mask = crypto.randomBytes(4);
    let header;
    if (data.length < 126) header = Buffer.from([0x81, 0x80 | data.length]);
    else if (data.length < 65536) {
      header = Buffer.alloc(4);
      header[0] = 0x81; header[1] = 0x80 | 126; header.writeUInt16BE(data.length, 2);
    } else {
      header = Buffer.alloc(10);
      header[0] = 0x81; header[1] = 0x80 | 127; header.writeBigUInt64BE(BigInt(data.length), 2);
    }
    const masked = Buffer.alloc(data.length);
    for (let i = 0; i < data.length; i++) masked[i] = data[i] ^ mask[i % 4];
    this.sock.write(Buffer.concat([header, mask, masked]));
  }
  on(fn) { this.handlers.push(fn); }
  close() { try { this.sock.destroy(); } catch (e) { } }
}

let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; console.log('  ✓ ' + name + (detail ? '  → ' + detail : '')); }
  else { fail++; console.log('  ✗ ' + name + (detail ? '  → ' + detail : '')); }
}

(async () => {
  try {
    const list = await waitForDevTools();
    const page = list.find(t => t.type === 'page' && t.url.includes('demo.html')) || list.find(t => t.type === 'page');
    if (!page) { throw new Error('未找到页面目标'); }

    const ws = new WS(page.webSocketDebuggerUrl);
    await ws.connect();

    let id = 0;
    const pending = new Map();
    ws.on(msg => {
      if (msg.id && pending.has(msg.id)) {
        pending.get(msg.id)(msg);
        pending.delete(msg.id);
      }
    });
    const cmd = (method, params) => new Promise(res => {
      const i = ++id;
      pending.set(i, res);
      ws.send(JSON.stringify({ id: i, method, params: params || {} }));
    });
    const evalJS = async expr => {
      const r = await cmd('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true });
      if (r.result && r.result.exceptionDetails) {
        return { error: r.result.exceptionDetails.text + ' ' + (r.result.exceptionDetails.exception || {}).description };
      }
      return { value: r.result && r.result.result ? r.result.result.value : undefined };
    };

    await cmd('Page.enable');
    await cmd('Runtime.enable');
    /* 允许下载到指定目录 */
    await cmd('Page.setDownloadBehavior', { behavior: 'allow', downloadPath: DL });
    await cmd('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: DL, browserContextId: undefined })
      .catch(() => { });

    await sleep(2500);

    console.log('\n[E2E-1] 面板注入与渲染');
    const hasPanel = await evalJS('!!document.querySelector("#vx-panel")');
    check('面板已注入 DOM', hasPanel.value === true);
    const isOpen = await evalJS('document.querySelector("#vx-panel").classList.contains("vx-open")');
    check('面板处于展开状态', isOpen.value === true);
    const bubble = await evalJS('!!document.querySelector("#vx-bubble")');
    check('悬浮球存在', bubble.value === true);
    const bodyHtml = await evalJS('document.querySelector("#vx-body").innerHTML.length');
    check('面板内容区非空', bodyHtml.value > 100, '长度 ' + bodyHtml.value);

    console.log('\n[E2E-2] 对话提取（真实 DOM）');
    const cnt = await evalJS('VX.turns().length');
    check('抓到 4 条对话', cnt.value === 4, '实际 ' + cnt.value);
    const roles = await evalJS('JSON.stringify(VX.turns().map(t=>t.role))');
    check('角色顺序 user,model,user,model', roles.value === '["user","model","user","model"]', roles.value);
    const src = await evalJS('VX.source()');
    check('来源为 Gemini 规则', src.value === 'rule:Gemini', src.value);

    console.log('\n[E2E-3] 星标与归档（真实点击）');
    const starred = await evalJS(`(() => {
      const it = document.querySelectorAll('#vx-body .vx-item')[0];
      const key = it.getAttribute('data-k');
      it.querySelector('[data-star]').click();
      return VX.isStar(key) && document.querySelector('#vx-body [data-star]').classList.contains('vx-on');
    })()`);
    check('点击★后星标生效且图标高亮', starred.value === true);
    const persisted = await evalJS(`JSON.parse(localStorage.getItem('voyagerx.state.v1')).stars ? Object.keys(JSON.parse(localStorage.getItem('voyagerx.state.v1')).stars).length : 0`);
    check('星标已持久化到 localStorage', persisted.value >= 1, persisted.value + ' 条');

    /* 回归：点星标重绘后滚动位置应保留。
       注意不能靠临时占位元素撑高度 —— render() 会 innerHTML='' 把它一起清掉，
       重绘后内容变短就没有滚动条了。必须让「重绘后的真实内容」本身就够长。 */
    await evalJS(`(() => {
      /* 往页面里塞够多的真实 user-query，让时间线本身就有 40+ 条 */
      const host = document.createElement('div');
      let html = '';
      for (let i = 0; i < 40; i++) {
        html += '<user-query><div>压测条目 ' + i + ' —— 这是一段足够长的文本用于让列表产生滚动条高度，验证重绘后滚动位置是否被保留。</div></user-query>';
      }
      host.innerHTML = html;
      document.body.appendChild(host);
      VX.extract();
      document.querySelectorAll('#vx-tabs button').forEach(b => { if (b.getAttribute('data-t')==='timeline') b.click(); });
    })()`);
    await sleep(300);
    const before = await evalJS(`(() => {
      const b = document.querySelector('#vx-body');
      b.scrollTop = 300;
      return b.scrollTop;
    })()`);
    check('条目足够多时 scrollTop 可设置', before.value > 100, 'before=' + before.value);
    await evalJS(`document.querySelector('#vx-body [data-star]').click()`);
    await sleep(300);
    const after = await evalJS(`document.querySelector('#vx-body').scrollTop`);
    check('重绘后保留滚动位置', after.value >= before.value - 2, 'after=' + after.value + ' before=' + before.value);
    const nItems = await evalJS(`document.querySelectorAll('#vx-body .vx-item').length`);
    check('重绘后条目数不变', nItems.value >= 40, 'items=' + nItems.value);
    /* 复原：确保后续导出时星标处于点亮状态（此时列表是 40+ 条） */
    await evalJS(`(() => {
      const it = document.querySelectorAll('#vx-body .vx-item')[0];
      it.querySelector('[data-star]').click();
    })()`);
    const starOn = await evalJS(`(() => {
      const it = document.querySelectorAll('#vx-body .vx-item')[0];
      return VX.isStar(it.getAttribute('data-k'));
    })()`);
    check('第一条星标保持点亮（用于导出校验）', starOn.value === true);

    /* 移除压测条目，回到 4 条干净数据 */
    await evalJS(`(() => {
      Array.from(document.querySelectorAll('user-query')).forEach(el => {
        if (el.textContent.indexOf('压测条目') >= 0) { el.parentNode.removeChild(el); }
      });
      VX.extract();
      document.querySelectorAll('#vx-tabs button').forEach(b => { if (b.getAttribute('data-t')==='timeline') b.click(); });
    })()`);
    await sleep(200);
    const backTo4 = await evalJS(`VX.turns().length`);
    check('压测数据已清理', backTo4.value === 4, 'turns=' + backTo4.value);

    const filed = await evalJS(`(() => {
      VX.createFolder('环评资料');
      const names = VX.folders();
      VX.fileTurn(names[0], VX.turns()[1].key);
      return VX.folderOf(VX.turns()[1].key);
    })()`);
    check('归档成功', filed.value === '环评资料', String(filed.value));

    /* 回归：归档交互不依赖原生 prompt（面板内输入框） */
    const noPrompt = await evalJS(`(() => {
      document.querySelectorAll('#vx-tabs button').forEach(b => { if (b.getAttribute('data-t')==='timeline') b.click(); });
      const el = document.querySelector('#vx-body [data-file]');
      if (!el) { return 'no-file-btn'; }
      el.click();
      return !!document.querySelector('#vx-fn');
    })()`);
    check('归档用面板内输入框（不依赖 prompt）', noPrompt.value === true, String(noPrompt.value));

    console.log('\n[E2E-4] 真实下载（点击导出按钮）');
    await evalJS(`(() => {
      document.querySelectorAll('#vx-tabs button').forEach(b => { if (b.getAttribute('data-t')==='export') b.click(); });
    })()`);
    await sleep(300);
    const hasBtns = await evalJS(`(() => {
      const bs = document.querySelectorAll('#vx-body [data-a]');
      return Array.from(bs).map(b=>b.getAttribute('data-a')).join(',');
    })()`);
    check('导出页三个按钮存在', /md/.test(hasBtns.value) && /json/.test(hasBtns.value) && /png/.test(hasBtns.value), hasBtns.value);

    /* 用 Blob + 触发下载的方式模拟点击（无头模式下 a.click() 也会走真实下载） */
    await evalJS(`(() => { document.querySelector('#vx-body [data-a="md"]').click(); })()`);
    await sleep(1200);
    await evalJS(`(() => { document.querySelector('#vx-body [data-a="json"]').click(); })()`);
    await sleep(1200);

    const files = fs.existsSync(DL) ? fs.readdirSync(DL).filter(f => !f.endsWith('.crdownload')) : [];
    check('下载目录出现文件', files.length >= 2, files.join(', ') || '(空)');

    const mdFile = files.find(f => f.endsWith('.md'));
    if (mdFile) {
      const content = fs.readFileSync(path.join(DL, mdFile), 'utf8');
      check('Markdown 内容含标题', content.includes('# Gemini 对话导出'));
      check('Markdown 含 4 条', content.includes('共 4 条'));
      check('Markdown 含时间戳说明', content.includes('页面未提供逐条消息时间戳'));
      check('Markdown 保留原文 NOx', content.includes('NOx'));
      check('Markdown 角色标注', content.includes('## 1. 我') && content.includes('## 2. AI'));
    } else {
      check('Markdown 文件已下载', false, '未找到 .md');
    }

    const jsonFile = files.find(f => f.endsWith('.json'));
    if (jsonFile) {
      let obj = null;
      try { obj = JSON.parse(fs.readFileSync(path.join(DL, jsonFile), 'utf8')); } catch (e) { }
      check('JSON 合法解析', !!obj);
      if (obj) {
        check('JSON count=4', obj.count === 4, String(obj.count));
        check('JSON ts 全为 null', obj.turns.every(t => t.ts === null));
        check('JSON 含 capturedAt', /^\d{4}-\d{2}-\d{2}T/.test(obj.turns[0].capturedAt));
        check('JSON 含 folders 归档结果', !!obj.folders && Object.keys(obj.folders).length >= 1,
          JSON.stringify(Object.keys(obj.folders || {})));
        check('JSON 含 starred 标记', obj.turns.some(t => t.starred === true));
      }
    } else {
      check('JSON 文件已下载', false, '未找到 .json');
    }

    console.log('\n[E2E-5] PNG 长图');
    const pngOk = await evalJS(`(() => {
      try {
        const u = VX.buildPNG(VX.turns(), 'Gemini 对话导出');
        return u.indexOf('data:image/png;base64,') === 0 && u.length > 5000;
      } catch(e) { return 'ERR:' + e.message; }
    })()`);
    check('PNG 可生成且非空', pngOk.value === true, String(pngOk.value));

    console.log('\n[E2E-6] 面板各标签切换');
    for (const t of ['folders', 'prompts', 'timeline', 'export']) {
      const r = await evalJS(`(() => {
        document.querySelectorAll('#vx-tabs button').forEach(b => { if (b.getAttribute('data-t')==='${t}') b.click(); });
        const b = document.querySelector('#vx-body');
        return b.innerHTML.length > 30;
      })()`);
      check('切到「' + t + '」页有内容', r.value === true);
    }

    console.log('\n[E2E-7] 无网络请求（隐私核对）');
    const netCount = await evalJS('performance.getEntriesByType("resource").filter(r=>!r.name.startsWith("file:")).length');
    check('页面未发起任何网络请求', netCount.value === 0, String(netCount.value));

    ws.close();
    console.log('\n════════════════════════════');
    console.log('通过 ' + pass + ' 项，失败 ' + fail + ' 项');
    console.log('════════════════════════════');
    process.exitCode = fail ? 1 : 0;
  } catch (e) {
    console.error('E2E 运行失败:', e.message);
    process.exitCode = 1;
  } finally {
    try { proc.kill(); } catch (e) { }
    try { fs.rmSync(profile, { recursive: true, force: true }); } catch (e) { }
  }
})();
