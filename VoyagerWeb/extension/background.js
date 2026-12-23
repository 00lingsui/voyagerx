/*
 * VoyagerX for Gemini — background.js
 * 统一处理文件下载（内容脚本无法直接调用 chrome.downloads）
 */
chrome.runtime.onMessage.addListener(function (msg, sender, sendResponse) {
  if (!msg || msg.type !== 'vx-download') { return false; }
  try {
    chrome.downloads.download(
      { url: msg.url, filename: msg.filename, saveAs: false, conflictAction: 'uniquify' },
      function (id) {
        if (chrome.runtime.lastError) {
          sendResponse({ ok: false, error: chrome.runtime.lastError.message });
        } else {
          sendResponse({ ok: true, id: id });
        }
      }
    );
  } catch (e) {
    sendResponse({ ok: false, error: String(e && e.message || e) });
  }
  return true; // 异步响应
});
