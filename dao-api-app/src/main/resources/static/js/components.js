const menus = [
  {section:'工作台', items:[
    {id:'dashboard', label:'网关概览', icon:I.dashboard, keywords:'仪表盘 首页 dashboard 统计'},
    {id:'channels', label:'渠道管理', icon:I.route, keywords:'路由 上游 channel'},
    {id:'models', label:'模型测试', icon:I.test, keywords:'模型 连通性 model'},
    {id:'apikeys', label:'API 密钥', icon:I.keys, keywords:'密钥 配额 key'}
  ]},
  {section:'运维工具', items:[
    {id:'logs', label:'请求日志', icon:I.logs, keywords:'调用 追踪 log'},
    {id:'security', label:'安全审计', icon:I.security, keywords:'规则 风险 audit'},
    {id:'usage', label:'接入示例', icon:I.usage, keywords:'指南 SDK API 调用'}
  ]}
];

function renderNav() {
  document.getElementById('nav').innerHTML = menus.map(group => `
    <div class="nav-section-label">${group.section}</div>
    ${group.items.map(item => `<button type="button" class="nav-item" data-tab="${item.id}" onclick="switchTab('${item.id}')">
      <span aria-hidden="true">${item.icon}</span>${item.label}
    </button>`).join('')}`).join('');
}

const mobileNav = window.matchMedia('(max-width: 850px)');

function setSidebar(open) {
  const sidebar = document.getElementById('sidebar');
  const toggle = document.getElementById('menuToggle');
  const wasOpen = sidebar.classList.contains('open');
  sidebar.classList.toggle('open', open && mobileNav.matches);
  sidebar.inert = mobileNav.matches && !open;
  document.getElementById('backdrop').hidden = !(mobileNav.matches && open);
  toggle.setAttribute('aria-expanded', String(mobileNav.matches && open));
  document.getElementById('workspace').inert = mobileNav.matches && open;
  document.querySelector('.topbar').inert = mobileNav.matches && open;
  if (open) sidebar.querySelector('.drawer-close').focus();
  else if (wasOpen && mobileNav.matches) toggle.focus();
}

function initSearch() {
  const dialog = document.getElementById('pageSearch');
  const input = document.getElementById('searchInput');
  const results = document.getElementById('searchResults');
  const pages = menus.flatMap(group => group.items);
  function listMatches() {
    const term = input.value.trim().toLowerCase();
    const matches = pages.filter(page => (page.label + ' ' + page.keywords).toLowerCase().includes(term));
    results.innerHTML = matches.map(page => `<button type="button" class="search-result" data-page-id="${page.id}">
      ${page.icon}<span>${page.label}</span>${I.arrow}</button>`).join('') || '<p class="search-empty">没有匹配的功能</p>';
  }
  function openSearch() {
    if (dialog.open || document.getElementById('modalOverlay').classList.contains('show')) return;
    setSidebar(false);
    input.value = '';
    listMatches();
    dialog.showModal();
    input.focus();
  }
  document.getElementById('searchLaunch').addEventListener('click', openSearch);
  if (/Mac|iPhone|iPad/.test(navigator.platform)) document.getElementById('searchShortcut').textContent = '⌘ K';
  input.addEventListener('input', listMatches);
  input.addEventListener('keydown', event => {
    const first = results.querySelector('button');
    if (event.isComposing || !first) return;
    if (event.key === 'Enter') { event.preventDefault(); first.click(); }
    if (event.key === 'ArrowDown') { event.preventDefault(); first.focus(); }
  });
  results.addEventListener('click', event => {
    const target = event.target.closest('[data-page-id]');
    if (target) { dialog.close(); switchTab(target.dataset.pageId); }
  });
  document.addEventListener('keydown', event => {
    if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
      event.preventDefault();
      openSearch();
    }
    if (event.key === 'Escape') {
      if (dialog.open) {
        event.preventDefault();
        dialog.close();
      } else {
        closeModal();
        setSidebar(false);
      }
    }
  });
}

async function refreshServiceState() {
  if (document.hidden) return;
  const status = document.getElementById('serviceState');
  let online = false;
  try {
    const response = await fetch('/health', {cache:'no-store', signal:AbortSignal.timeout(8000)});
    online = response.ok && (await response.json()).status === 'ok';
  } catch { /* 连接超时与断开使用相同的页面状态。 */ }
  status.dataset.online = String(online);
  status.lastElementChild.textContent = online ? '网关在线' : '连接异常';
}

async function showAccount() {
  const response = await api('/auth/check');
  if (response.code === '0000' && response.data?.username) {
    document.getElementById('accountName').textContent = response.data.username;
    document.getElementById('accountMark').textContent = Array.from(response.data.username)[0].toUpperCase();
  }
}

function initConsole() {
  document.getElementById('menuToggle').innerHTML = I.menu;
  document.getElementById('searchIcon').innerHTML = I.search;
  document.getElementById('endpointIcon').innerHTML = I.usage;
  document.getElementById('logoutBtn').innerHTML = I.logout + '退出登录';
  const copy = document.getElementById('copyEndpoint');
  copy.innerHTML = I.copy + '复制地址';
  loadConsoleConfig().then(config => {
    state.consoleConfig = config;
    if (config?.privateMode) document.getElementById('endpointLabel').textContent = '容器接入地址';
    document.getElementById('endpointUrl').textContent = config?.gatewayBaseUrl || '暂时无法获取地址';
    if (config) {
      copy.disabled = false;
      copy.addEventListener('click', () => copyText(config.gatewayBaseUrl));
    }
    if (state.activeTab === 'usage') loadUsageData();
  });
  mobileNav.addEventListener('change', () => setSidebar(false));
  document.getElementById('modalOverlay').addEventListener('click', event => {
    if (event.target === event.currentTarget) closeModal();
  });
  renderNav();
  initSearch();
  initActivityChart();
  showAccount();
  refreshServiceState();
  setInterval(refreshServiceState, 30000);
  document.addEventListener('visibilitychange', refreshServiceState);
  switchTab('dashboard');
}
