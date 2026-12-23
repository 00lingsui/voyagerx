/* VoyagerX 网页版 —— 端到端验证（真实浏览器 + CDP，零第三方依赖） */
const { spawn } = require('child_process');
const fs = require('fs');
const path = require('path');
const os = require('os');
const { httpGetJSON, connectToPage, launchEdge } = require('./cdp.js');

const EDGE = 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe';
const PAGE = path.join(__dirname, 'app', 'index.html');
const PORT = 9333;
const PROFILE = path.join(os.tmpdir(), 'vxweb-' + Date.now());
const DOWNLOADS = path.join(__dirname, '_dl');

let pass = 0, fail = 0;
function check(name, ok, detail) {
  if (ok) { pass++; console.log('  ✓ ' + name + (detail ? '  → ' + detail : '')); }
  else { fail++; console.log('  ✗ ' + name + (detail ? '  → ' + detail : '')); }
}
function sleep(ms) { return new Promise(r => setTimeout(r, ms)); }

(async function main() {
  if (fs.existsSync(DOWNLOADS)) { fs.rmSync(DOWNLOADS, { recursive: true, force: true }); }
  fs.mkdirSync(DOWNLOADS, { recursive: true });

  const { edge } = await launchEdge(EDGE, PORT, PROFILE);
  const list = await httpGetJSON(PORT, '/json/list');
  const page = list.find(t => t.type === 'page');
  if (!page) { throw new Error('未找到页面目标'); }

  const { cmd, evalJS, events, close } = await connectToPage(page.webSocketDebuggerUrl);

  await cmd('Page.enable');
  await cmd('Runtime.enable');
  await cmd('Log.enable');
  await cmd('Network.enable');
  await cmd('Browser.setDownloadBehavior',
    { behavior: 'allow', downloadPath: DOWNLOADS, eventsEnabled: true });

  console.log('\n[1] 打开页面');
  await cmd('Page.navigate', { url: 'file:///' + PAGE.replace(/\\/g, '/') });
  await sleep(1800);
  const title = await evalJS('document.title');
  check('页面标题正确', title.value === 'VoyagerX · AI 对话工作台', String(title.value));
  check('标签页渲染', (await evalJS('!!document.querySelector("#tabs")')).value === true);

  console.log('\n[2] 填入示例并解析导入');
  await evalJS('document.getElementById("btnSample").click()');
  await sleep(250);
  await evalJS('document.getElementById("btnParse").click()');
  await sleep(450);
  const cnt = await evalJS('document.getElementById("cnt").textContent');
  check('顶栏计数 = 4 条对话', cnt.value === '4 条对话', String(cnt.value));
  const roles = await evalJS(
    'Array.from(document.querySelectorAll("#tlList .item")).map(function(e){' +
    'return e.classList.contains("u")?"user":"model";}).join(",")');
  check('角色顺序 user,model,user,model', roles.value === 'user,model,user,model', String(roles.value));
  check('时间线渲染 4 个条目',
    (await evalJS('document.querySelectorAll("#tlList .item").length')).value === 4);

  console.log('\n[3] 星标（真实点击）');
  await evalJS('document.querySelector(\'#tlList [data-a="star"]\').click()');
  await sleep(300);
  const starOn = await evalJS(
    '(function(){var it=document.querySelectorAll("#tlList .item")[0];' +
    'return it.querySelector("[data-a=star]").classList.contains("on");})()');
  check('第一条星标点亮', starOn.value === true);
  check('星标标签出现', (await evalJS('!!document.querySelector("#tlList .tag.st")')).value === true);
  const persisted = await evalJS(
    'Object.keys(JSON.parse(localStorage.getItem("voyagerx.web.v1")).stars).length');
  check('星标已持久化', persisted.value === 1, String(persisted.value));

  console.log('\n[4] 文件夹归档');
  await evalJS('document.getElementById("fdNew").value="环评资料";' +
    'document.getElementById("btnMkFolder").click()');
  await sleep(300);
  check('文件夹已创建',
    (await evalJS('document.querySelectorAll("#fdList .card").length')).value === 1);
  await evalJS('document.querySelector(\'#tlList [data-a="file"]\').click()');
  await sleep(300);
  check('归档行已展开', (await evalJS('!!document.querySelector("#tlList .chip")')).value === true);
  await evalJS('document.querySelector("#tlList .chip").click()');
  await sleep(300);
  check('条目出现文件夹标签', (await evalJS('!!document.querySelector("#tlList .tag.fd")')).value === true);
  const inFd = await evalJS(
    'JSON.parse(localStorage.getItem("voyagerx.web.v1")).folders["环评资料"].turns.length');
  check('归档记录已保存', inFd.value === 1, String(inFd.value));

  console.log('\n[5] 提示词库');
  await evalJS('document.getElementById("pmBody").value="请把下面内容改写成环评报告工程分析章节";' +
    'document.getElementById("btnAddPrompt").click()');
  await sleep(300);
  check('提示词已保存',
    (await evalJS('document.querySelectorAll("#pmList .card").length')).value === 1);
  const pmTitle = await evalJS('document.querySelector("#pmList .card h2").textContent');
  check('标题自动取正文前 18 字',
    pmTitle.value.indexOf('请把下面内容改写成环评报告工程分析') === 0, String(pmTitle.value));

  console.log('\n[6] 导出真实落盘');
  await evalJS('document.querySelector(\'#tabs button[data-t="export"]\').click()');
  await sleep(250);
  await evalJS('document.getElementById("btnMd").click()');
  await sleep(1000);
  await evalJS('document.getElementById("btnJson").click()');
  await sleep(1000);
  await evalJS('document.getElementById("btnPng").click()');
  await sleep(2000);

  const files = fs.readdirSync(DOWNLOADS);
  const md = files.find(f => f.endsWith('.md'));
  const js = files.find(f => f.endsWith('.json'));
  const png = files.find(f => f.endsWith('.png'));
  check('Markdown 已落盘', !!md, files.join(','));
  check('JSON 已落盘', !!js, files.join(','));
  check('PNG 已落盘', !!png, files.join(','));

  if (md) {
    const c = fs.readFileSync(path.join(DOWNLOADS, md), 'utf8');
    check('MD 含 4 个二级标题', (c.match(/^## /gm) || []).length === 4,
      String((c.match(/^## /gm) || []).length));
    check('MD 含时间说明（未伪造时间戳）', c.indexOf('未标注推测时间') > 0);
    check('MD 含原文内容', c.indexOf('锅炉 NOx 排放浓度') > 0);
  }
  if (js) {
    const o = JSON.parse(fs.readFileSync(path.join(DOWNLOADS, js), 'utf8'));
    check('JSON count = 4', o.count === 4, String(o.count));
    check('JSON 记录星标', o.turns[0].starred === true);
    check('JSON 记录文件夹', o.turns[0].folder === '环评资料', String(o.turns[0].folder));
    check('JSON ts 为 null', o.turns[0].ts === null);
    check('JSON 含提示词库', Array.isArray(o.prompts) && o.prompts.length === 1);
  }
  if (png) {
    const st = fs.statSync(path.join(DOWNLOADS, png));
    const buf = fs.readFileSync(path.join(DOWNLOADS, png));
    check('PNG 体积合理 (>10KB)', st.size > 10000, st.size + ' 字节');
    check('PNG 文件头正确', buf.slice(1, 4).toString() === 'PNG');
  }

  console.log('\n[7] 隐私核对');
  /* 只统计「对外」请求：排除页面自身与本地 file:// 资源 */
  const netReq = events.filter(e => e.method === 'Network.requestWillBeSent')
    .map(e => e.params.request ? e.params.request.url : '')
    .filter(u => u && !/^(file|data|blob):/.test(u));
  netReq.forEach(u => console.log('    对外请求 → ' + u));
  check('零对外网络请求', netReq.length === 0, String(netReq.length));

  console.log('\n[8] 刷新后数据持久化');
  await cmd('Page.navigate', { url: 'file:///' + PAGE.replace(/\\/g, '/') });
  await sleep(1600);
  const after = await evalJS('document.getElementById("cnt").textContent');
  check('刷新后仍为 4 条对话', after.value === '4 条对话', String(after.value));
  check('刷新后星标仍在', (await evalJS(
    'Object.keys(JSON.parse(localStorage.getItem("voyagerx.web.v1")).stars).length')).value === 1);

  console.log('\n[9] 控制台报错检查');
  check('无未捕获异常',
    events.filter(e => e.method === 'Runtime.exceptionThrown').length === 0);
  check('无 console.error', events.filter(e =>
    e.method === 'Runtime.consoleAPICalled' && e.params.type === 'error').length === 0);

  const shot = await cmd('Page.captureScreenshot', { format: 'png' });
  if (shot.result && shot.result.data) {
    fs.writeFileSync(path.join(__dirname, '_app_shot.png'), Buffer.from(shot.result.data, 'base64'));
    console.log('\n截图已保存: _app_shot.png');
  }

  console.log('\n────────────────────────────');
  console.log('  通过 ' + pass + ' / 失败 ' + fail);
  console.log('────────────────────────────');

  close();
  edge.kill();
  try { fs.rmSync(PROFILE, { recursive: true, force: true }); } catch (e) { }
  process.exit(fail ? 1 : 0);
})().catch(e => { console.error(e); process.exit(1); });
