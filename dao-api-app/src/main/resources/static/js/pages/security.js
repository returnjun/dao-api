const secModes = {audit:'仅审计', warn:'告警', redact:'脱敏', block:'阻断'};
const secChecks = {
  enabled:'安全扫描', scanResponse:'扫描响应', scanUnicode:'Unicode 混淆',
  scanNetwork:'网络请求风险', scanTools:'工具调用风险', redactSecrets:'敏感信息脱敏',
  blockOnCritical:'阻断高危及严重风险', logContent:'保留脱敏正文片段'
};
const secTabs = {findings:'安全发现', events:'管理审计', custom:'自定义规则', builtin:'内置规则'};
const secTypes = {keyword:'关键词', regex:'正则表达式'};
const secCategories = {
  ...secTypes, credentials:'凭据', privacy:'个人隐私', path:'本地路径', network:'网络请求',
  prompt_injection:'提示词注入', unicode:'字符混淆', tool_risk:'工具调用', tracking:'追踪代码', fingerprint:'设备指纹'
};
const secPageSize = 20;
const secPages = {findings:1, events:1};
let secTab = 'findings';

function secOptions(labels, selected) {
  return Object.entries(labels).map(([key, label]) =>
    `<option value="${key}" ${key === selected ? 'selected' : ''}>${label}</option>`).join('');
}

function pgSecurity() {
  const data = state.data.security;
  return `<div class="page-shell">
    <div class="page-header">
      <div><h1 class="page-title">安全审计</h1><p class="page-subtitle">查看规则命中、网关处置和管理员操作记录</p></div>
      <div class="page-header-actions">
        <button class="btn btn-secondary btn-sm" onclick="loadSecurity()">${I.refresh}刷新</button>
        <button id="sec-add-rule" class="btn btn-primary btn-sm" onclick="showSecRuleModal()">${I.plus}添加规则</button>
      </div>
    </div>
    ${data.loaded ? `${secSummary(data.summary)}
      <section id="sec-settings" class="surface">${secPolicy(data.settings)}</section>
      <section id="sec-records" class="surface">${secRecords()}</section>`
      : '<div class="sec-message" role="status">正在读取安全策略和审计记录…</div>'}
  </div>`;
}

function secSummary(summary) {
  if (!summary) return '<p class="sec-message sec-error" role="alert">无法读取统计数据，请刷新重试。</p>';
  const metrics = {total:'安全发现', high:'高危及严重', blocked:'已阻断', redacted:'已脱敏', warned:'已告警', events:'管理事件'};
  return `<dl class="surface sec-metrics" aria-label="安全发现按命中条数统计，管理事件单独计数">
    ${Object.entries(metrics).map(([key, label]) => `<div><dt>${label}</dt>
      <dd data-metric="${key}">${summary[key] == null ? '—' : Number(summary[key]).toLocaleString('zh-CN')}</dd></div>`).join('')}
    </dl>
    ${summary.failedWrites > 0 ? `<p class="sec-message sec-error" role="alert">审计写入失败 ${esc(summary.failedWrites)} 次，记录可能不完整，请检查服务日志。</p>` : ''}`;
}

function secModeHint(policy) {
  if (!policy.enabled) return '安全扫描已关闭，网关不会按扫描规则处置请求和响应。';
  if (policy.mode === 'audit') return '仅记录命中情况，放行原始内容。';
  if (policy.mode === 'warn') return '命中后记录告警，放行原始内容。';
  if (policy.mode === 'redact') return policy.redactSecrets
    ? '脱敏凭据、隐私信息及指定脱敏的自定义匹配。'
    : '敏感信息脱敏已关闭，当前模式不会替换命中内容。';
  return (policy.blockOnCritical ? '阻断高危、严重风险及明确指定阻断的自定义匹配。' : '仅阻断明确指定阻断的自定义匹配。')
    + (policy.redactSecrets ? '其余自定义脱敏规则仍生效。' : '');
}

function secPolicy(saved) {
  if (!saved) return '<p class="sec-message sec-error" role="alert">无法读取安全策略，请刷新后再编辑。</p>';
  const draft = state.data.secPolicy;
  const dirty = draft.version != null;
  const conflict = dirty && saved.version !== draft.version;
  const policy = dirty ? draft : saved;
  return `<form id="sec-policy" autocomplete="off" oninput="editSecPolicy(this)" onsubmit="event.preventDefault();saveSecPolicy()">
    <div class="sec-heading">
      <h2>全局安全策略</h2>
      <span class="badge ${saved.enabled ? 'badge-green' : 'badge-slate'}">当前${saved.enabled ? ' · ' + esc(secModes[saved.mode]) : '已关闭'}</span>
      <span class="sec-spacer"></span>
      <span class="sec-muted" id="sec-dirty" ${dirty ? '' : 'hidden'}>未保存</span>
      <button class="btn btn-secondary btn-sm" id="sec-reset" type="button" onclick="resetSecPolicy()" ${dirty ? '' : 'hidden'}>撤销修改</button>
      <button class="btn btn-primary btn-sm" id="sec-save" ${dirty && !conflict ? '' : 'disabled'}>保存策略</button>
    </div>
    ${conflict ? '<p class="sec-error" role="alert">服务端策略已变更。请撤销本地修改，核对最新策略后再编辑。</p>' : ''}
    <div class="sec-fields">
      <label class="sec-control" for="sec-mode">处置模式
        <select class="input" id="sec-mode">${secOptions(secModes, policy.mode)}</select>
      </label>
      ${Object.entries(secChecks).map(([key, label]) => `<label class="sec-control">${label}
        <input class="sec-switch" type="checkbox" role="switch" id="sec-${key}" ${policy[key] ? 'checked' : ''}>
      </label>`).join('')}
      <label class="sec-control" for="sec-retentionDays">正文保留天数
        <input class="input" id="sec-retentionDays" type="number" min="1" max="365" required value="${esc(policy.retentionDays)}">
      </label>
    </div>
    <div class="sec-notes">
      <p><span id="sec-mode-hint" aria-live="polite">${secModeHint(policy)}</span> 流式响应（SSE）仅支持审计，无法脱敏或阻断已发送的内容。</p>
      <p>正文片段仅供排查，仍可能包含隐私。保留期为 1–365 天，请求元数据不受影响。</p>
    </div>
  </form>`;
}

function editSecPolicy(form) {
  const saved = state.data.security.settings;
  const draft = {version:state.data.secPolicy.version ?? saved.version, mode:val('sec-mode'), retentionDays:val('sec-retentionDays')};
  for (const key in secChecks) draft[key] = form.elements['sec-' + key].checked;
  const dirty = Object.keys(draft).some(key => String(draft[key]) !== String(saved[key]));
  state.data.secPolicy = dirty ? draft : {};
  form.querySelector('#sec-dirty').hidden = form.querySelector('#sec-reset').hidden = !dirty;
  form.querySelector('#sec-save').disabled = !dirty || draft.version !== saved.version;
  form.querySelector('#sec-mode-hint').textContent = secModeHint(draft);
}

function resetSecPolicy() {
  state.data.secPolicy = {};
  updatePartial('#sec-settings', secPolicy(state.data.security.settings));
}

function saveSecPolicy() {
  const draft = state.data.secPolicy;
  return writeSecurity('/settings', 'PUT', {...draft, retentionDays:Number(draft.retentionDays)}, '安全策略已保存');
}

function secRecords() {
  const data = state.data.security;
  const rows = data[secTab];
  const page = secPages[secTab];
  const total = data.summary?.[secTab === 'events' ? 'events' : 'total'];
  const hasNext = total == null ? rows?.length === secPageSize : page * secPageSize < total;
  return `<div class="sec-tabs" role="group" aria-label="审计记录和规则">
    ${Object.entries(secTabs).map(([key, label]) => `<button type="button" id="sec-${key}" aria-pressed="${key === secTab}"
      onclick="selectSecTab('${key}')">${label}${['custom','builtin'].includes(key) && data[key] ? `<span>${data[key].length}</span>` : ''}</button>`).join('')}
    </div>
    ${!rows ? `<p class="sec-message sec-error" role="alert">无法读取${secTabs[secTab]}，请刷新重试。</p>`
      : secTab === 'findings' ? secFindingTable(rows) : secTab === 'events' ? secEventTable(rows) : secRuleTable(rows, secTab)}
    ${page ? auditPager(page, hasNext, 'loadSecPage') : ''}`;
}

function selectSecTab(tab) {
  secTab = tab;
  updatePartial('#sec-records', secRecords());
  document.getElementById('sec-' + tab).focus({preventScroll:true});
}

function secFindingTable(rows, linked = true) {
  if (!rows.length) return '<div class="sec-message">暂无安全发现记录</div>';
  return `<div class="table-wrap"><table class="table audit-table"><thead><tr>
    <th>时间</th><th>阶段</th><th>触发规则</th><th>风险</th><th>位置与脱敏证据</th><th>实际处置</th>${linked ? '<th>关联日志</th>' : ''}
    </tr></thead><tbody>
    ${rows.map(f => `<tr>
      <td class="sec-time">${esc(fmtDate(f.createdAt, true))}</td>
      <td>${esc(f.phase === 'request' ? '请求' : f.phase === 'response' ? '响应' : f.phase || '—')}</td>
      <td><strong>${esc(f.title || f.ruleId || '—')}</strong><small>${esc(f.ruleId)}</small></td>
      <td>${riskBadge(f.severity)}</td>
      <td><code>${esc(f.location || '—')}</code><small>${esc(f.evidenceMasked || '—')}</small></td>
      <td>${securityActionBadge(f.action)}</td>
      ${linked ? `<td>${f.logId ? `<button type="button" class="log-code" data-id="${esc(f.logId)}"
        title="查看关联日志 ${esc(f.logId)}" onclick="openAuditLog(this.dataset.id)">${esc(truncate(f.logId, 8))}</button>` : '—'}</td>` : ''}
    </tr>`).join('')}
  </tbody></table></div>`;
}

const secEventLabels = {
  LOGIN:'登录', LOGOUT:'退出登录', GUEST_LOGIN:'游客登录', API_KEY_AUTH:'密钥认证', RATE_LIMIT:'限流', BUDGET:'预算检查',
  AUTHORIZATION:'权限检查', INPUT_LIMIT:'输入超限', CONCURRENCY_LIMIT:'并发超限', QUOTA_EXCEEDED:'额度用尽',
  CHANNEL_LIST:'查看渠道列表', CHANNEL_READ:'查看渠道', CHANNEL_CREATE:'添加渠道', CHANNEL_UPDATE:'修改渠道', CHANNEL_DELETE:'删除渠道',
  CHANNEL_STATUS:'切换渠道状态', CHANNEL_SYNC:'同步渠道模型', CHANNEL_DISCOVER:'检测渠道模型', CHANNEL_IMPORT:'导入渠道', CHANNEL_EXPORT:'导出渠道',
  CHANNEL_TEST:'测试渠道', CHANNEL_PROBE_ALL:'批量探测渠道', CHANNEL_KEY_LIST:'查看渠道密钥', CHANNEL_KEY_CREATE:'添加渠道密钥',
  CHANNEL_KEY_UPDATE:'修改渠道密钥', CHANNEL_KEY_DELETE:'删除渠道密钥', API_KEY_LIST:'查看密钥列表', API_KEY_READ:'查看密钥',
  API_KEY_CREATE:'添加密钥', API_KEY_UPDATE:'修改密钥', API_KEY_DELETE:'删除密钥', MODEL_PRICE_UPDATE:'更新模型计价',
  BUILTIN_RULE_UPDATE:'修改内置规则', CUSTOM_RULE_LIST:'查看自定义规则', CUSTOM_RULE_CREATE:'添加自定义规则', CUSTOM_RULE_UPDATE:'修改自定义规则',
  CUSTOM_RULE_DELETE:'删除自定义规则', SECURITY_SETTINGS_UPDATE:'修改安全策略', FINDINGS_READ:'查看安全发现',
  LOG_LIST:'查看日志列表', LOG_READ:'查看日志详情', LOG_DELETE:'删除请求日志', LOG_DELETE_ALL:'清空请求日志',
  CACHE_READ:'查看缓存', CACHE_CLEAR:'清空缓存', TEMPLATE_CREATE:'添加模板', TEMPLATE_UPDATE:'修改模板',
  TEMPLATE_DELETE:'删除模板', TEMPLATE_RENDER:'渲染模板', MODEL_TEST:'模型测试', SECURITY_BLOCKED:'安全阻断',
  SECURITY_UNAVAILABLE:'安全服务不可用', GATEWAY_ERROR:'网关错误', ADMIN_WRITE:'管理变更'
};

function secEventTable(rows) {
  if (!rows.length) return '<div class="sec-message">暂无管理审计记录</div>';
  return `<div class="table-wrap"><table class="table audit-table"><thead><tr>
    <th>时间</th><th>操作人 / 来源 IP</th><th>事件</th><th>对象</th><th>结果</th><th>详情</th><th>Trace ID</th>
    </tr></thead><tbody>
    ${rows.map(e => `<tr>
      <td class="sec-time">${esc(fmtDate(e.createdAt, true))}</td>
      <td>${esc(e.actor || '—')}<small>${esc(e.clientIp)}</small></td>
      <td title="${esc(e.action)}">${esc(Object.hasOwn(secEventLabels, e.action) ? secEventLabels[e.action] : e.action)}</td>
      <td>${esc(e.target || '—')}</td>
      <td>${auditBadge(e.result, {success:'成功', failure:'失败', denied:'拒绝'}, {success:'green', failure:'red', denied:'amber'})}</td>
      <td>${esc(e.detail || '—')}</td>
      <td><code>${esc(e.traceId || '—')}</code></td>
    </tr>`).join('')}
  </tbody></table></div>`;
}

function secRuleTable(rows, type) {
  const custom = type === 'custom';
  if (!rows.length) return `<p class="sec-message">${custom ? '暂无自定义规则，可通过「添加规则」创建。' : '暂无内置规则。'}</p>`;
  return `<div class="table-wrap"><table class="table audit-table"><thead><tr>
    <th>规则名称</th><th>类别</th><th>严重度</th>${custom ? '<th>规则动作</th>' : ''}<th>启用</th>${custom ? '<th>操作</th>' : ''}
    </tr></thead><tbody>
    ${rows.map((r, i) => `<tr>
      <td><strong>${esc(r.name || r.ruleId)}</strong><small>${esc(r.description || r.ruleId)}</small></td>
      <td>${esc(Object.hasOwn(secCategories, r.category) ? secCategories[r.category] : r.category)}</td>
      <td>${custom ? riskBadge(r.severity) : `<select class="input" aria-label="${esc(r.name)} 严重度" onchange="changeSecRule('builtin',${i},{severity:this.value})">
        ${secOptions(riskLevels, r.severity?.toLowerCase())}</select>`}</td>
      ${custom ? `<td>${securityActionBadge(r.action)}</td>` : ''}
      <td><input type="checkbox" class="sec-switch" role="switch" aria-label="启用 ${esc(r.name)}"
        onchange="changeSecRule('${type}',${i},{enabled:Number(this.checked)})" ${r.enabled === 1 ? 'checked' : ''}></td>
      ${custom ? `<td><div class="row-actions">
        <button type="button" class="btn btn-secondary btn-sm" onclick="showSecRuleModal(${i})">编辑</button>
        <button type="button" class="btn btn-danger btn-sm" onclick="deleteSecRule(${i})">删除</button>
      </div></td>` : ''}
    </tr>`).join('')}
  </tbody></table></div>`;
}

function changeSecRule(type, index, fields) {
  const rule = state.data.security[type][index];
  return writeSecurity('/rules/' + type + '/' + encodeURIComponent(rule.id), 'PUT', fields, '规则已更新');
}

function deleteSecRule(index) {
  const rule = state.data.security.custom[index];
  confirmDel('自定义规则', rule.name, () =>
    writeSecurity('/rules/custom/' + encodeURIComponent(rule.id), 'DELETE', undefined, '规则已删除'));
}

function showSecRuleModal(index) {
  const rule = state.data.security.custom?.[index];
  showModal(`<form id="sec-rule-form" autocomplete="off">
    <div class="modal-header"><h2 class="modal-title">${rule ? '编辑' : '添加'}自定义规则</h2></div>
    <div class="modal-body">
      <div class="input-group">
        <label class="input-label" for="sr-name">规则名称</label>
        <input class="input" id="sr-name" required maxlength="128" value="${esc(rule?.name)}">
      </div>
      <div class="input-group">
        <label class="input-label" for="sr-type">规则类型</label>
        <select class="input" id="sr-type">${secOptions(secTypes, rule?.category)}</select>
      </div>
      <div class="input-group">
        <label class="input-label" for="sr-pattern">匹配模式</label>
        <textarea class="input" id="sr-pattern" maxlength="512" required spellcheck="false">${esc(rule?.pattern)}</textarea>
        <p class="input-hint">关键词忽略大小写。正则使用 RE2 语法，不支持反向引用或前后查找。请勿填入真实凭据。</p>
      </div>
      <div class="grid grid-2">
        <div class="input-group">
          <label class="input-label" for="sr-severity">严重度</label>
          <select class="input" id="sr-severity">${secOptions(riskLevels, rule?.severity?.toLowerCase() || 'medium')}</select>
        </div>
        <div class="input-group">
          <label class="input-label" for="sr-action">规则动作</label>
          <select class="input" id="sr-action">${secOptions(securityActions, rule?.action?.toLowerCase() || 'warn')}</select>
        </div>
      </div>
      <label class="sec-control">启用规则<input type="checkbox" role="switch" class="sec-switch" id="sr-enabled" ${rule?.enabled === 0 ? '' : 'checked'}></label>
      <p class="input-hint">实际处置取决于安全策略。仅审计和告警模式都不会阻断请求。</p>
    </div>
    <div class="modal-actions">
      <button type="button" class="btn btn-secondary" onclick="closeModal()">取消</button>
      <button class="btn btn-primary" id="sr-save">${rule ? '保存' : '添加'}</button>
    </div>
  </form>`);
  const form = document.getElementById('sec-rule-form');
  form.onsubmit = event => {
    event.preventDefault();
    const body = {
      name:val('sr-name').trim(), category:val('sr-type'), pattern:val('sr-pattern'),
      severity:val('sr-severity'), action:val('sr-action'), enabled:Number(form.elements['sr-enabled'].checked)
    };
    if (!body.name || !body.pattern.trim()) return toast('请填写规则名称和匹配模式', 'error');
    if (rule?.description) body.description = rule.description;
    writeSecurity('/rules/custom' + (rule ? '/' + encodeURIComponent(rule.id) : ''), rule ? 'PUT' : 'POST',
      body, rule ? '规则已更新' : '规则已添加', form);
  };
  form.elements['sr-name'].focus();
}

function secSettingsValid(data) {
  return data?.version != null && Object.hasOwn(secModes, data.mode) &&
    Object.keys(secChecks).every(key => typeof data[key] === 'boolean') &&
    Number.isInteger(data.retentionDays);
}

async function readSecurity(fields) {
  const data = state.data.security;
  const paths = {
    settings:'settings', summary:'summary', builtin:'rules/builtin', custom:'rules/custom',
    findings:'findings?page=' + secPages.findings + '&size=' + secPageSize,
    events:'events?page=' + secPages.events + '&size=' + secPageSize
  };
  async function readField(key) {
    const response = await api('/security/' + paths[key], {cache:'no-store'});
    const value = response?.code === '0000' ? response.data : null;
    const valid = key === 'settings' ? secSettingsValid(value) : key === 'summary' ? value?.total != null : Array.isArray(value);
    data[key] = valid ? value : null;
  }
  // 读取安全发现本身会产生审计事件，待其完成再查询事件和计数。
  await Promise.all(fields.filter(key => key !== 'summary' && key !== 'events').map(readField));
  await Promise.all(fields.filter(key => key === 'summary' || key === 'events').map(readField));
  data.loaded = true;
  updatePage('security');
}

async function withSecBusy(operation) {
  if (state.loading.security) return;
  const page = document.querySelector('[data-page="security"]');
  state.loading.security = page.inert = true;
  page.setAttribute('aria-busy', 'true');
  try {
    await operation();
  } finally {
    state.loading.security = page.inert = false;
    page.removeAttribute('aria-busy');
  }
}

function loadSecurity() {
  return withSecBusy(() => readSecurity(['summary', 'settings', ...Object.keys(secTabs)]));
}

function loadSecPage(page) {
  return withSecBusy(async () => {
    secPages[secTab] = page;
    await readSecurity(['summary', secTab]);
    document.getElementById('sec-records').scrollIntoView({block:'start'});
  });
}

function writeSecurity(path, method, body, message, form) {
  return withSecBusy(async () => {
    if (form) form.inert = true;
    const response = await api('/security' + path, {method, body:JSON.stringify(body)});
    if (form) form.inert = false;
    if (response?.code !== '0000' || !response.data) {
      updatePartial('#sec-records', secRecords());
      return toast(response?.code === '0000' ? '未能更新，请刷新后核对' : response?.info || '保存失败，请刷新后重试', 'error');
    }
    if (path === '/settings') state.data.secPolicy = {};
    if (form) {
      if (form.isConnected) closeModal();
      secTab = 'custom';
    }
    secPages.events = 1;
    await readSecurity(['summary', 'events', path === '/settings' ? 'settings' : secTab]);
    toast(message);
  });
}
