const catalogRows = document.getElementById('catalogRows');
const catalogTable = document.getElementById('catalogTable');
const catalogStatus = document.getElementById('catalogStatus');
const modelSearch = document.getElementById('modelSearch');
let catalog = [];
const milliseconds = new Intl.NumberFormat('zh-CN');

function elapsed(test) {
  return Number.isFinite(test?.durationMs) ? milliseconds.format(test.durationMs) + ' ms' : '—';
}

function outcome(test) {
  if (!test) return {label:'未测试', style:''};
  if (test.successful === true) return {label:'成功', style:'passed'};
  if (test.successful === false) return {label:'失败', style:'failed'};
  return {label:'结果未知', style:''};
}

function renderCatalog() {
  const query = modelSearch.value.trim().toLowerCase();
  const matches = catalog.filter(entry => entry.model.toLowerCase().includes(query));
  const rows = document.createDocumentFragment();
  for (const entry of matches) {
    const row = document.createElement('tr');
    const test = entry.lastTest;
    row.insertCell().textContent = entry.model;
    row.insertCell().textContent = test?.testedAt || '—';
    row.insertCell().textContent = elapsed(test);
    const badge = document.createElement('span');
    const result = outcome(test);
    badge.className = 'test-result ' + result.style;
    badge.textContent = result.label;
    row.insertCell().append(badge);
    rows.append(row);
  }
  catalogRows.replaceChildren(rows);
  catalogTable.hidden = !matches.length;
  catalogStatus.hidden = !query && catalog.length > 0;
  catalogStatus.textContent = matches.length ? '显示 ' + matches.length + ' 个模型'
    : query ? '未找到匹配的模型' : '当前没有可展示的模型';
}

async function loadCatalog() {
  try {
    const response = await fetch('/api/v1/guest/models', {cache:'no-store'});
    if (response.status === 401 || response.status === 403) { location.replace('/login.html'); return; }
    if (!response.ok) throw new Error();
    const result = await response.json();
    if (result.code !== '0000' || !Array.isArray(result.data)) throw new Error();
    catalog = result.data;
    document.getElementById('modelCount').textContent = catalog.length;
    const latest = catalog.find(entry => entry.lastTest);
    document.getElementById('latestDuration').textContent = elapsed(latest?.lastTest);
    document.getElementById('latestModel').textContent = latest
      ? latest.model + ' · ' + outcome(latest.lastTest).label : '暂无测试记录';
    modelSearch.disabled = !catalog.length;
    renderCatalog();
  } catch {
    catalogStatus.textContent = '模型目录暂时无法加载，请重新打开页面。';
  }
}

modelSearch.addEventListener('input', renderCatalog);
document.getElementById('leaveGuest').addEventListener('click', async event => {
  const button = event.currentTarget;
  button.disabled = true;
  try {
    await endConsoleSession();
  } catch {
    button.disabled = false;
    catalogStatus.hidden = false;
    catalogStatus.textContent = '退出失败，请再试一次。';
  }
});
loadCatalog();
