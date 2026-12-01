function applyTheme(theme) {
  document.documentElement.dataset.theme = theme;
  const button = document.getElementById('themeBtn');
  if (!button) return;
  const dark = theme === 'dark';
  button.title = dark ? '切换到浅色主题' : '切换到深色主题';
  button.setAttribute('aria-pressed', String(dark));
  button.innerHTML = dark
    ? '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7"><circle cx="12" cy="12" r="4"/><path d="M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M19 5l-1.5 1.5m-11 11L5 19"/></svg>'
    : '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7"><path d="M20.5 14A8.5 8.5 0 0 1 10 3.5 8.5 8.5 0 1 0 20.5 14Z"/></svg>';
}

function toggleTheme() {
  const next = document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark';
  localStorage.setItem('dao-api-theme', next);
  applyTheme(next);
}

applyTheme(localStorage.getItem('dao-api-theme') === 'dark' ? 'dark' : 'light');
document.addEventListener('DOMContentLoaded', () => applyTheme(document.documentElement.dataset.theme));
