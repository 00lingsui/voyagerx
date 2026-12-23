/* 极简 WebSocket 客户端 + CDP 辅助（无第三方依赖）
 * 供 test_e2e.js / test_web.js 复用
 */
const net = require('net');
const crypto = require('crypto');
const http = require('http');
const { spawn } = require('child_process');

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
          this.buf = Buffer.concat([this.buf,
            chunk.slice(Buffer.byteLength(s.slice(0, i + 4), 'latin1'))]);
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

function httpGetJSON(port, pathname) {
  return new Promise((resolve, reject) => {
    const req = http.get({ host: '127.0.0.1', port, path: pathname, family: 4 }, res => {
      let b = ''; res.on('data', d => b += d); res.on('end', () => {
        try { resolve(JSON.parse(b)); } catch (e) { reject(new Error('JSON 解析失败: ' + b.slice(0, 120))); }
      });
    });
    req.on('error', reject);
    req.setTimeout(5000, () => { req.destroy(new Error('请求超时')); });
  });
}

/* 连接到一个新建的 page target，返回 { ws, cmd, evalJS, events, close } */
async function connectToPage(wsUrl) {
  const ws = new WS(wsUrl);
  await ws.connect();
  let id = 0;
  const pending = new Map();
  const events = [];
  ws.on(msg => {
    if (msg.id && pending.has(msg.id)) {
      pending.get(msg.id)(msg);
      pending.delete(msg.id);
    } else if (msg.method) {
      events.push(msg);
    }
  });
  const cmd = (method, params) => new Promise(res => {
    const i = ++id;
    pending.set(i, res);
    ws.send(JSON.stringify({ id: i, method, params: params || {} }));
  });
  const evalJS = async expr => {
    const r = await cmd('Runtime.evaluate', {
      expression: expr, awaitPromise: true, returnByValue: true
    });
    if (r.result && r.result.exceptionDetails) {
      return { value: null, err: 'exception' };
    }
    return { value: r.result && r.result.result ? r.result.result.value : null, err: null };
  };
  return { ws, cmd, evalJS, events, close: () => ws.close() };
}

/* 启动一个无头 Edge，返回 { edge, port, kill } */
async function launchEdge(exePath, port, profileDir, extraArgs) {
  const args = [
    '--headless=new', '--disable-gpu', '--no-sandbox', '--hide-scrollbars',
    '--remote-debugging-port=' + port,
    '--user-data-dir=' + profileDir,
    '--window-size=1100,900'
  ].concat(extraArgs || []).concat(['about:blank']);
  const edge = spawn(exePath, args, { stdio: 'ignore', detached: false });
  edge.on('error', () => { });
  for (let i = 0; i < 80; i++) {
    try { await httpGetJSON(port, '/json/version'); return { edge, port }; }
    catch (e) { await new Promise(r => setTimeout(r, 400)); }
  }
  try { edge.kill(); } catch (e) { }
  throw new Error('DevTools 端点未就绪');
}

module.exports = { WS, httpGetJSON, connectToPage, launchEdge };
