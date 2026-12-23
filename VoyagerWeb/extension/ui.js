/*!
 * VoyagerX for Gemini — ui.js
 * 悬浮球 + 侧边面板（时间线 / 文件夹 / 提示词 / 导出）
 */
(function () {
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
