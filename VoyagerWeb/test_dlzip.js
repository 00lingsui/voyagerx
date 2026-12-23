/* 验证「下载扩展包」按钮：真实点击 → 落盘 → 内容与源 zip 逐字节比对 */
const path = require('path'); const os = require('os'); const fs = require('fs');
const crypto = require('crypto');
const { httpGetJSON, connectToPage, launchEdge } = require('./cdp.js');
const EDGE = 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe';
const PAGE = path.join(__dirname, 'app', 'index.html');
const PORT = 9341;
const PROFILE = path.join(os.tmpdir(), 'vxdz-' + Date.now());
const DL = path.join(__dirname, '_dl2');
function sleep(ms) { return new Promise(r => setTimeout(r, ms)); }
let pass = 0, fail = 0;
function check(n, ok, d) {
  if (ok) { pass++; console.log('  ✓ ' + n + (d ? '  → ' + d : '')); }
  else { fail++; console.log('  ✗ ' + n + (d ? '  → ' + d : '')); }
}
function sha(f) { return crypto.createHash('sha256').update(fs.readFileSync(f)).digest('hex'); }

(async () => {
  if (fs.existsSync(DL)) fs.rmSync(DL, { recursive: true, force: true });
  fs.mkdirSync(DL, { recursive: true });

  const { edge } = await launchEdge(EDGE, PORT, PROFILE);
  const list = await httpGetJSON(PORT, '/json/list');
  const page = list.find(t => t.type === 'page');
  const { cmd, evalJS, close } = await connectToPage(page.webSocketDebuggerUrl);
  await cmd('Page.enable'); await cmd('Runtime.enable');
  await cmd('Browser.setDownloadBehavior',
    { behavior: 'allow', downloadPath: DL, eventsEnabled: true });

  await cmd('Page.navigate', { url: 'file:///' + PAGE.replace(/\\/g, '/') });
  await sleep(1800);

  /* 打开帮助折叠区，露出下载按钮 */
  await evalJS('document.querySelector("details.help").open = true');
  await sleep(300);
  check('下载按钮存在', (await evalJS('!!document.getElementById("btnDlExt")')).value === true);

  await evalJS('document.getElementById("btnDlExt").click()');
  await sleep(1600);

  const files = fs.readdirSync(DL);
  const zip = files.find(f => f.endsWith('.zip'));
  check('zip 已落盘', !!zip, files.join(','));

  if (zip) {
    const got = path.join(DL, zip);
    const src = path.join(__dirname, 'voyagerx-extension.zip');
    check('大小与源 zip 一致',
      fs.statSync(got).size === fs.statSync(src).size,
      fs.statSync(got).size + ' vs ' + fs.statSync(src).size);
    check('SHA256 与源 zip 一致', sha(got) === sha(src));
    const head = fs.readFileSync(got).slice(0, 2).toString('latin1');
    check('ZIP magic 正确 (PK)', head === 'PK', head);
  }

  console.log('\n  通过 ' + pass + ' / 失败 ' + fail);
  close(); edge.kill();
  try { fs.rmSync(PROFILE, { recursive: true, force: true }); } catch (e) { }
  process.exit(fail ? 1 : 0);
})().catch(e => { console.error(e); process.exit(1); });
