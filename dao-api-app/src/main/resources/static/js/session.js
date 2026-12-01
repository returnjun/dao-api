const sessionNotice = 'daoapi-console-session-change';
function notifyConsoleSessionChange() {
  try { localStorage.setItem(sessionNotice, String(Date.now())); } catch { /* Cookie 会话仍由服务端验证。 */ }
}
async function endConsoleSession() {
  const response = await fetch('/api/v1/logout', {method:'POST'});
  if (!response.ok || (await response.json()).code !== '0000') throw new Error('退出失败，请再试一次。');
  notifyConsoleSessionChange();
  location.replace('/login.html');
}
window.addEventListener('storage', event => {
  if (event.key === sessionNotice) location.reload();
});
window.addEventListener('pagehide', event => {
  if (event.persisted) document.body.hidden = true;
});
window.addEventListener('pageshow', event => {
  if (event.persisted) location.reload();
});
