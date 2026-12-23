/*
 * VoyagerX for Gemini — content.js
 * 入口：识别对话 → 挂载悬浮球 → 监听 DOM 变化增量刷新
 */
(function () {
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
