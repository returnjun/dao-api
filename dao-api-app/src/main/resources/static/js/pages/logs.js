const logPageSize = 20;
const logQuery = {keyword:'', model:'', page:1};
let logRevision = 0;

function pgLogs() {
  return `<div class="page-shell">
    <div class="page-header">
      <div><h1 class="page-title">请求日志</h1><p class="page-subtitle">展开查看渠道尝试、错误原因和安全记录，正文片段需单独读取</p></div>
      <div class="page-header-actions">
        <button class="btn btn-secondary btn-sm" onclick="loadLogs()">${I.refresh}刷新</button>
        <button class="btn btn-danger btn-sm" onclick="confirmDel('','所有请求日志',clearLogs)">${I.trash}清空</button>
      </div>
    </div>
    <div class="surface log-panel">
      <form class="filter-bar" autocomplete="off" onsubmit="event.preventDefault();searchLogs()">
        <input class="input" type="search" id="log-search" placeholder="搜索关键词、日志 ID 或 Trace ID" aria-label="搜索关键词、日志 ID 或 Trace ID" value="${esc(logQuery.keyword)}">
        <input class="input" type="search" id="log-model" placeholder="模型筛选" aria-label="精确匹配模型" value="${esc(logQuery.model)}">
        <button class="btn btn-primary btn-sm">${I.search}搜索</button>
        <button class="btn btn-secondary btn-sm" type="button" onclick="searchLogs(true)">重置</button>
      </form>
      <div id="log-table">${logTable()}</div>
    </div>
  </div>`;
}

function logTable() {
  if (state.loading.logs || !logRevision) return '<div class="sec-message" role="status">正在读取请求日志…</div>';
  const logs = state.data.logs;
  if (!logs) return '<div class="sec-message sec-error" role="alert">无法读取请求日志，请刷新重试。</div>';
  return `<div class="table-wrap"><table class="table audit-table">
    <thead><tr><th>时间</th><th>Trace ID</th><th>最终渠道</th><th>模型 / 上游模型</th><th>状态</th><th>Token</th><th>耗时</th><th>模式</th><th>风险</th><th>处置</th></tr></thead>
    <tbody>${logs.map(log => {
      const expanded = state.expandedLogId === log.id;
      return `<tr class="log-row" data-id="${esc(log.id)}" onclick="toggleLogExpand(this.dataset.id)">
        <td class="sec-time">${esc(fmtDate(log.createdAt))}</td>
        <td><button class="log-code" type="button" aria-expanded="${expanded}" title="${esc(log.traceId || log.id)}">${esc((log.traceId || log.id).slice(0, 8))}</button></td>
        <td>${esc(log.channelName || '—')}${log.isRetry ? '<small>已重试</small>' : ''}</td>
        <td><strong>${esc(log.model || '—')}</strong><small>${esc(log.upstreamModel || '—')}</small></td>
        <td>${codeBadge(log.statusCode)}</td>
        <td>${esc(log.totalTokens ?? '—')}</td>
        <td>${log.durationMs == null ? '—' : esc(log.durationMs) + ' ms'}</td>
        <td>${log.isStream ? '流式' : '非流式'}</td>
        <td>${riskBadge(log.riskLevel)}</td>
        <td>${securityActionBadge(log.securityAction)}</td>
      </tr>${expanded ? logDetails(log) : ''}`;
    }).join('') || emptyRow(10, '暂无请求日志', logQuery.keyword || logQuery.model ? '尝试修改或重置筛选条件' : '')}
    </tbody>
  </table></div>
  ${auditPager(logQuery.page, logs.length === logPageSize, 'loadLogs')}`;
}

function logProtocol(value, mode) {
  if(value==='openai' && mode && !['chat','model_test'].includes(mode))value=mode;
  switch (value) {
    case 'chat':
    case 'openai': return 'Chat Completions';
    case 'completions': return 'Completions';
    case 'embeddings': return 'Embeddings';
    case 'image':
    case 'images': return 'Images';
    case 'moderations': return 'Moderations';
    case 'responses': return 'Responses';
    case 'anthropic': return 'Messages';
    default: return esc(value || '—');
  }
}

function logDetails(log) {
  return `<tr class="expand-row"><td colspan="10"><div class="expand-content">
    <div class="expand-grid">
      <div><strong>Trace ID</strong><code>${esc(log.traceId || '—')}</code></div>
      <div><strong>日志 ID</strong><code>${esc(log.id)}</code></div>
      <div><strong>请求时间</strong>${esc(fmtDate(log.createdAt, true))}</div>
      <div><strong>调用方式</strong>${logProtocol(log.protocolType,log.mode)} · ${log.isStream ? '流式' : '非流式'}${log.mode==='model_test'?' · 模型测试':''}${log.isRetry ? ' · 重试' : ''}</div>
      <div><strong>密钥 ID</strong><code>${esc(log.apiKeyId || '—')}</code></div>
      <div><strong>渠道</strong>${esc(log.channelName || '—')} <code>${esc(log.channelId)}</code></div>
      <div><strong>模型</strong>${esc(log.model || '—')} → ${esc(log.upstreamModel || '—')}</div>
      <div><strong>Token</strong>输入 ${esc(log.promptTokens ?? '—')} · 输出 ${esc(log.completionTokens ?? '—')} · 合计 ${esc(log.totalTokens ?? '—')}</div>
      <div><strong>风险</strong>${riskBadge(log.riskLevel)} ${log.riskScore == null ? '' : '评分 ' + esc(log.riskScore)}</div>
      <div><strong>安全动作</strong>${securityActionBadge(log.securityAction)} ${log.sanitized ? '已处理敏感内容' : ''}</div>
    </div>
    ${log.riskSummary ? `<p class="sec-muted">${esc(log.riskSummary)}</p>` : ''}
    ${log.blockedReason ? `<p class="sec-error">阻断原因 · ${esc(log.blockedReason)}</p>` : ''}
    ${log.errorMessage ? `<p class="sec-error">请求错误 · ${esc(log.errorMessage)}</p>` : ''}
    <h3>渠道尝试</h3>
    <div id="log-attempts" aria-live="polite">正在读取…</div>
    <h3>关联安全发现</h3>
    <div id="log-findings" aria-live="polite">正在读取…</div>
    <details id="log-content" data-id="${esc(log.id)}" ontoggle="loadLogContent(this)">
      <summary>查看脱敏正文片段</summary>
      <div aria-live="polite"></div>
    </details>
  </div></td></tr>`;
}

async function toggleLogExpand(id) {
  state.expandedLogId = state.expandedLogId === id ? null : id;
  updatePartial('#log-table', logTable());
  const target = document.getElementById('log-findings');
  if (!target) return;
  loadLogAttempts(id);
  const response = await api('/security/findings/by-log/' + encodeURIComponent(id), {cache:'no-store'});
  if (!target.isConnected) return;
  target.innerHTML = response?.code === '0000' && Array.isArray(response.data)
    ? secFindingTable(response.data, false) : '<span class="sec-error">读取安全发现失败，请收起后重试。</span>';
}

async function loadLogAttempts(id) {
  const target = document.getElementById('log-attempts');
  if (!target) return;
  const response = await api('/logs/' + encodeURIComponent(id) + '?includeContent=false', {cache:'no-store'});
  if (!target.isConnected) return;
  if (response?.code !== '0000' || response.data?.id !== id) {
    target.textContent = '无法读取渠道记录，请收起后重试。';
    return;
  }
  const attempts = response.data.attempts;
  if (!Array.isArray(attempts)) {
    target.textContent = '渠道追踪尚未启用，请核对数据库迁移和授权。';
    return;
  }
  if (!attempts.length) {
    target.textContent = '没有渠道尝试记录。旧日志、缓存命中或转发前被拦截的请求可能没有明细。';
    return;
  }
  target.innerHTML = `<ol class="log-attempts">${attempts.map(a => `<li>
    <div class="attempt-summary">
      <strong title="${esc(a.channelId)}">#${esc(a.sequence)} · ${esc(a.channelName || a.channelId || '未知渠道')}</strong>
      ${a.statusCode > 0 ? codeBadge(a.statusCode) : '<span class="badge badge-slate">无 HTTP 响应</span>'}
      <span>${esc(a.durationMs)} ms</span>
      <span>${logProtocol(a.protocol)} · ${esc(a.upstreamModel || '—')} · ${a.stream ? '流式' : '非流式'}</span>
      ${a.switched ? '<span class="badge badge-slate">已切换渠道</span>' : ''}
    </div>
    ${a.errorCode || a.parameter ? `<div class="sec-error">错误码 <code>${esc(a.errorCode || '—')}</code>${a.parameter ? ` · 参数 <code>${esc(a.parameter)}</code>` : ''} · ${a.retryable ? '可重试' : '不可重试'}${a.outputStarted ? ' · 已开始输出' : ''}</div>` : ''}
    ${a.adjustments ? `<div>协议调整 · <code>${esc(a.adjustments)}</code></div>` : ''}
    ${a.requestId ? `<div>上游请求 ID · <code>${esc(a.requestId)}</code></div>` : ''}
  </li>`).join('')}</ol>`;
}

async function loadLogContent(details) {
  const target = details.querySelector('div');
  target.replaceChildren();
  if (!details.open) return;
  const status = document.createElement('p');
  status.textContent = '正在读取…';
  target.append(status);
  const response = await api('/logs/' + encodeURIComponent(details.dataset.id), {cache:'no-store'});
  if (!status.isConnected || !details.open) return;
  if (response?.code !== '0000' || response.data?.id !== details.dataset.id) {
    status.textContent = '无法读取正文，请收起后重试。';
    return;
  }
  // 正文仅存在于本次展开的区域，不写入列表状态或浏览器存储。
  const {requestBody, responseChoices} = response.data;
  status.textContent = '没有可查看的正文片段。默认不记录正文，过期或未留存的内容无法查看。';
  for (const [label, content] of [['请求', requestBody], ['响应', responseChoices]]) {
    if (!content) continue;
    status.remove();
    const heading = document.createElement('h3');
    heading.textContent = label;
    const pre = document.createElement('pre');
    pre.className = 'expand-pre';
    pre.textContent = formatJSON(content);
    target.append(heading, pre);
  }
}

function searchLogs(reset = false) {
  logQuery.keyword = reset ? '' : val('log-search').trim();
  logQuery.model = reset ? '' : val('log-model').trim();
  return loadLogs(1);
}

async function openAuditLog(id) {
  Object.assign(logQuery, {keyword:id, model:'', page:1});
  await switchTab('logs');
  if (state.activeTab === 'logs' && logQuery.keyword === id && state.data.logs?.some(log => log.id === id)) {
    await toggleLogExpand(id);
  }
}

async function loadLogs(page = logQuery.page) {
  const revision = ++logRevision;
  state.expandedLogId = null;
  logQuery.page = page;
  state.loading.logs = true;
  updatePage('logs');
  const params = new URLSearchParams({page, size:logPageSize});
  if (logQuery.keyword) params.set('keyword', logQuery.keyword);
  if (logQuery.model) params.set('model', logQuery.model);
  const response = await api('/logs?' + params, {cache:'no-store'});
  if (revision !== logRevision) return;
  state.loading.logs = false;
  state.data.logs = response?.code === '0000' && Array.isArray(response.data) ? response.data : null;
  updatePartial('#log-table', logTable());
}

async function clearLogs() {
  const response = await api('/logs', {method:'DELETE'});
  if (response?.code !== '0000' || !response.data) return toast('未能清空请求日志，请刷新核对', 'error');
  toast('请求日志已清空');
  loadLogs(1);
  loadDashboard();
}
