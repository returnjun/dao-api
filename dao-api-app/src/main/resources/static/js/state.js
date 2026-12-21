const state = {
  consoleConfig: null,
  activeTab: 'dashboard',
  expandedLogId: null,
  keyVisible: {},
  usageProtocol: 'chat',
  usageLang: 'curl',
  modelTests: {channelId:'', type:'auto', search:'', channels:[], resultsByChannel:new Map(), loading:false, error:'', batch:null},
  overview: {measure:'durationMs', loading:false, error:'', updatedAt:null, revision:0},
  loading: {},
  data: {
    dashboard:null, channels:[], apiKeys:[], logs:[],
    security:{builtin:[], custom:[], findings:[]}, secPolicy:{}
  }
};

function switchTab(id) {
  const container = document.querySelector(`.page-container[data-page="${id}"]`);
  if (!container) return;
  state.activeTab = id;
  for (const item of document.querySelectorAll('.nav-item')) {
    const active = item.dataset.tab === id;
    item.classList.toggle('active', active);
    if (active) item.setAttribute('aria-current', 'page');
    else item.removeAttribute('aria-current');
  }
  for (const page of document.querySelectorAll('.page-container')) page.hidden = page !== container;
  setSidebar(false);
  document.getElementById('workspace').scrollTop = 0;
  if (!container.firstElementChild) updatePage(id);
  const loaders = {dashboard:loadDashboard, channels:loadChannels, models:loadModels,
    apikeys:loadApiKeys, logs:loadLogs, security:loadSecurity, usage:loadUsageData};
  return loaders[id]();
}

function updatePage(id) {
  const renderers = {dashboard:pgDashboard, channels:pgChannels, models:pgModels,
    apikeys:pgApiKeys, logs:pgLogs, security:pgSecurity, usage:pgUsage};
  const container = document.querySelector(`.page-container[data-page="${id}"]`);
  if (container && renderers[id]) container.innerHTML = renderers[id]();
}

function updatePartial(selector, html) {
  const element = document.querySelector(selector);
  if (element) element.innerHTML = html;
}
