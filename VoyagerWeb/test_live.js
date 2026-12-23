/* 线上页面真实功能验证（走公网链接，非本地文件） */
const path = require('path'); const os = require('os'); const fs = require('fs');
const { httpGetJSON, connectToPage, launchEdge } = require('./cdp.js');
const EDGE = 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe';
const URL = 'https://voyagerx-web.app.workbuddy.host/?sharecode=WY2MRJLYU2';
const PORT = 9339;
const PROFILE = path.join(os.tmpdir(), 'vxlive-' + Date.now());
function sleep(ms) { return new Promise(r => setTimeout(r, ms)); }
let pass = 0, fail = 0;
function check(n, ok, d) {
  if (ok) { pass++; console.log('  ✓ ' + n + (d ? '  → ' + d : '')); }
  else { fail++; console.log('  ✗ ' + n + (d ? '  → ' + d : '')); }
}

(async () => {
  const { edge } = await launchEdge(EDGE, PORT, PROFILE);
  const list = await httpGetJSON(PORT, '/json/list');
  const page = list.find(t => t.type === 'page');
  const { cmd, evalJS, events, close } = await connectToPage(page.webSocketDebuggerUrl);
  await cmd('Page.enable'); await cmd('Runtime.enable'); await cmd('Network.enable');

  console.log('\n[线上] 打开公网链接');
  await cmd('Page.navigate', { url: URL });
  await sleep(4000);
  const title = await evalJS('document.title');
  check('线上页面标题正确', title.value === 'VoyagerX · AI 对话工作台', String(title.value));
  check('CSS 已加载（顶栏有背景色）', (await evalJS(
    'getComputedStyle(document.querySelector(".hd")).backgroundImage.indexOf("gradient")>0')).value === true);

  console.log('\n[线上] 核心功能');
  await evalJS('document.getElementById("btnSample").click()');
  await sleep(300);
  await evalJS('document.getElementById("btnParse").click()');
  await sleep(500);
  check('解析导入 4 条',
    (await evalJS('document.getElementById("cnt").textContent')).value === '4 条对话');
  await evalJS('document.querySelector(\'#tlList [data-a="star"]\').click()');
  await sleep(300);
  check('星标生效', (await evalJS('!!document.querySelector("#tlList .tag.st")')).value === true);
  await evalJS('document.getElementById("fdNew").value="测试";document.getElementById("btnMkFolder").click()');
  await sleep(300);
  check('文件夹创建', (await evalJS('document.querySelectorAll("#fdList .card").length')).value === 1);
  await evalJS('document.getElementById("pmBody").value="测试提示词";document.getElementById("btnAddPrompt").click()');
  await sleep(300);
  check('提示词保存', (await evalJS('document.querySelectorAll("#pmList .card").length')).value === 1);

  console.log('\n[线上] 数据持久化（localStorage 在真实源下）');
  await cmd('Page.navigate', { url: URL });
  await sleep(3500);
  check('刷新后仍在',
    (await evalJS('document.getElementById("cnt").textContent')).value === '4 条对话');

  console.log('\n[线上] 脚本与资源');
  const netReq = events.filter(e => e.method === 'Network.requestWillBeSent')
    .map(e => e.params.request ? e.params.request.url : '');
  const external = netReq.filter(u => u && !u.startsWith('https://voyagerx-web.app.workbuddy.host'));
  check('无第三方外部请求', external.length === 0, external.join(' | ').slice(0, 120));

  const failed = events.filter(e => e.method === 'Network.loadingFailed');
  check('无资源加载失败', failed.length === 0, String(failed.length));

  const errs = events.filter(e => e.method === 'Runtime.exceptionThrown');
  check('无未捕获异常', errs.length === 0, String(errs.length));

  const shot = await cmd('Page.captureScreenshot', { format: 'png' });
  fs.writeFileSync(path.join(__dirname, '_live_shot.png'), Buffer.from(shot.result.data, 'base64'));

  console.log('\n────────────────────────────');
  console.log('  通过 ' + pass + ' / 失败 ' + fail);
  console.log('────────────────────────────');
  close(); edge.kill();
  try { fs.rmSync(PROFILE, { recursive: true, force: true }); } catch (e) { }
  process.exit(fail ? 1 : 0);
})().catch(e => { console.error(e); process.exit(1); });
