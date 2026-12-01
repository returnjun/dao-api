const numberFormat = new Intl.NumberFormat('zh-CN');
const clockFormat = new Intl.DateTimeFormat('zh-CN', {hour:'2-digit', minute:'2-digit', second:'2-digit', hour12:false});
const dayFormat = new Intl.DateTimeFormat('zh-CN', {year:'numeric', month:'long', day:'numeric', weekday:'long'});

function metricNumber(value) {
  return numberFormat.format(value);
}

function durationParts(ms) {
  if (ms == null) return ['—', ''];
  return ms >= 1000 ? [Number((ms / 1000).toFixed(2)).toString(), 's'] : [metricNumber(Math.round(ms)), 'ms'];
}

function durationText(ms) {
  return durationParts(ms).join(' ').trim();
}

function requestTime(timestamp) {
  const time = new Date(String(timestamp).replace(' ', 'T'));
  return Number.isNaN(time.getTime()) ? '—' : clockFormat.format(time);
}

function asPercent(count, total) {
  return total ? Number((count * 100 / total).toFixed(1)) + '%' : '—';
}

function overviewHeader() {
  const {loading, updatedAt} = state.overview;
  const updated = updatedAt ? '更新于 ' + clockFormat.format(updatedAt) : '';
  return `<header class="overview-header">
    <div><h1>网关概览</h1><p>${dayFormat.format(new Date())}${updated ? '<span class="updated-time">' + updated + '</span>' : ''}</p></div>
    <div class="overview-actions">
      <button type="button" class="btn btn-secondary" onclick="loadDashboard()" ${loading ? 'disabled' : ''}>${I.refresh}${loading ? '正在刷新' : '刷新'}</button>
      <button type="button" class="btn btn-primary" onclick="switchTab('channels'); showChannelModal()">${I.plus}添加渠道</button>
    </div>
  </header>`;
}

function kpiCard(label, value, unit, note, icon, featured = false) {
  return `<article class="kpi-card${featured ? ' kpi-featured contours' : ''}">
    <div class="kpi-top"><h2>${label}</h2><span class="kpi-icon" aria-hidden="true">${icon}</span></div>
    <p class="kpi-value">${value}${unit ? `<small>${unit}</small>` : ''}</p>
    <p class="kpi-note"><i aria-hidden="true"></i>${note}</p>
  </article>`;
}

function overviewMetrics(data) {
  const durations = data.recentRequests.map(row => row.durationMs).filter(Number.isFinite).sort((a,b) => a-b);
  const p95 = durations.length ? durations[Math.ceil(durations.length * .95) - 1] : null;
  const [duration, unit] = durationParts(data.timedRequests ? data.avgDurationMs : null);
  const tokenUnit = data.totalTokens >= 10000 ? '万' : '';
  const tokens = tokenUnit ? Number((data.totalTokens / 10000).toFixed(2)) : data.totalTokens;
  const tokenAverage = data.totalRequests ? metricNumber(Math.round(data.totalTokens / data.totalRequests)) : '—';
  return `<section class="overview-metrics" aria-label="累计指标">
    ${kpiCard('累计请求', metricNumber(data.totalRequests), '', '已调用 ' + metricNumber(data.modelCount) + ' 个模型', I.requests, true)}
    ${kpiCard('Token 用量', metricNumber(tokens), tokenUnit, '平均 ' + tokenAverage + ' Token / 请求', I.layers)}
    ${kpiCard('平均响应耗时', duration, unit, 'P95 ' + durationText(p95) + ' · 近 ' + durations.length + ' 次计时', I.clock)}
    ${kpiCard('启用渠道', metricNumber(data.activeChannels), '/ ' + metricNumber(data.totalChannels), '已启用 ' + metricNumber(data.activeApiKeys) + ' 把密钥', I.route)}
  </section>`;
}

function activityPoints() {
  return state.data.dashboard.recentRequests.slice(0, 7).reverse();
}

function pointValue(row, measure) {
  if (measure === 'durationMs') return durationText(row.durationMs);
  return row.totalTokens == null ? '—' : metricNumber(row.totalTokens) + ' Token';
}

function pointDetail(row, measure) {
  return `<span class="point-time">${requestTime(row.createdAt)}</span><span class="point-model">${esc(row.model || '未记录模型')}</span><strong>${pointValue(row, measure)}</strong>`;
}

function renderActivity() {
  const points = activityPoints();
  const measure = state.overview.measure;
  const durations = measure === 'durationMs';
  const values = points.map(row => row[measure]).filter(Number.isFinite);
  const max = values.length ? Math.max(...values) : 0;
  const scale = value => durations ? durationText(value) : metricNumber(Math.round(value));
  const graph = values.length ? `<div class="chart-area">
    <div class="chart-y" aria-hidden="true"><span>${scale(max)}</span><span>${max > 1 ? scale(max / 2) : ''}</span><span>0</span></div>
    <div class="chart-bars" role="group" aria-label="按入库时间排列的请求">
      ${points.map((row, i) => {
        const value = row[measure];
        const height = max && value != null ? 100 * value / max : 0;
        const selected = i === points.length - 1;
        const label = (row.model || '未记录模型') + ' · ' + requestTime(row.createdAt) + ' · ' + pointValue(row, measure);
        return `<button class="chart-column" type="button" data-point="${i}" aria-pressed="${selected}" aria-label="${esc(label)}" title="${esc(label)}">
          <span class="bar-track"><span class="bar-fill" style="height:${height}%"></span></span>
        </button>`;
      }).join('')}
    </div>
    <div class="chart-x"><span>${requestTime(points[0].createdAt)}</span><span>${requestTime(points[points.length - 1].createdAt)}</span></div>
  </div><div class="point-detail" aria-live="polite">${pointDetail(points[points.length - 1], measure)}</div>`
    : '<p class="panel-empty">暂无' + (durations ? '耗时' : 'Token') + '记录</p>';
  return `<div class="panel-head"><div><h2>请求分析</h2><p>最近 ${points.length} 次入库请求</p></div>
    <div class="measure-tabs" role="group" aria-label="图表指标">
      <button type="button" data-measure="durationMs" aria-pressed="${durations}">耗时</button>
      <button type="button" data-measure="totalTokens" aria-pressed="${!durations}">Token</button>
    </div></div>${graph}`;
}

function selectActivityPoint(button) {
  const panel = button.closest('.activity-panel');
  const point = activityPoints()[Number(button.dataset.point)];
  if (!point) return;
  for (const column of panel.querySelectorAll('[data-point]')) column.setAttribute('aria-pressed', String(column === button));
  panel.querySelector('.point-detail').innerHTML = pointDetail(point, state.overview.measure);
}

function initActivityChart() {
  const page = document.querySelector('[data-page="dashboard"]');
  page.addEventListener('click', event => {
    const tab = event.target.closest('[data-measure]');
    if (tab && tab.dataset.measure !== state.overview.measure) {
      state.overview.measure = tab.dataset.measure;
      const panel = tab.closest('.activity-panel');
      panel.innerHTML = renderActivity();
      panel.querySelector('[aria-pressed="true"]').focus({preventScroll:true});
    }
    const point = event.target.closest('[data-point]');
    if (point) selectActivityPoint(point);
  });
  page.addEventListener('focusin', event => {
    if (event.target.matches('[data-point]')) selectActivityPoint(event.target);
  });
}

function successPanel(data) {
  const ratio = data.totalRequests ? data.successfulRequests / data.totalRequests : 0;
  return `<article class="board-panel success-panel">
    <div class="panel-head"><div><h2>请求成功率</h2><p>累计 HTTP 2xx 占比</p></div></div>
    <div class="gauge"><div class="gauge-arc" style="--sweep:${ratio * 180}deg" aria-hidden="true"></div>
      <strong>${asPercent(data.successfulRequests, data.totalRequests)}</strong></div>
    <dl class="outcomes"><div><dt><i class="success-swatch"></i>成功</dt><dd>${metricNumber(data.successfulRequests)}</dd></div>
      <div><dt><i class="rest-swatch"></i>其他</dt><dd>${metricNumber(data.totalRequests - data.successfulRequests)}</dd></div></dl>
  </article>`;
}

function rankingPanel(sample) {
  const counts = new Map();
  for (const row of sample) {
    const name = row.model || '未记录模型';
    counts.set(name, (counts.get(name) || 0) + 1);
  }
  const sorted = Array.from(counts).sort(([a, countA], [b, countB]) => countB - countA || a.localeCompare(b));
  return `<article class="board-panel rank-panel">
    <div class="panel-head"><div><h2>模型调用排行</h2><p>最近 ${sample.length} 次入库请求</p></div></div>
    ${sample.length ? `<ol class="model-ranking">${sorted.slice(0, 4).map(([name, count], index) => `<li>
      <span class="rank-number">${String(index + 1).padStart(2, '0')}</span>
      <div class="rank-model"><span title="${esc(name)}">${esc(name)}</span><span class="rank-track"><i style="width:${count * 100 / sample.length}%"></i></span></div>
      <strong>${count} <small>次</small></strong></li>`).join('')}</ol>` : '<p class="panel-empty">暂无模型调用</p>'}
  </article>`;
}

function recentPanel(sample) {
  const rows = sample.slice(0, 4);
  return `<article class="board-panel recent-panel">
    <div class="panel-head"><h2>最近请求</h2><button type="button" class="text-action" onclick="switchTab('logs')">全部日志 ${I.arrow}</button></div>
    ${rows.length ? `<div class="table-wrap"><table class="activity-table"><thead><tr><th>模型</th><th>渠道</th><th>状态</th><th>耗时</th><th>时间</th></tr></thead>
      <tbody>${rows.map(row => `<tr><td><span class="table-model" title="${esc(row.model)}">${esc(row.model || '—')}</span></td>
        <td><span class="table-channel" title="${esc(row.channelName)}">${esc(row.channelName || '—')}</span></td>
        <td>${codeBadge(row.statusCode)}</td><td>${durationText(row.durationMs)}</td><td>${requestTime(row.createdAt)}</td></tr>`).join('')}</tbody>
    </table></div>` : '<p class="panel-empty">暂无请求记录</p>'}
  </article>`;
}

function streamPanel(data) {
  const percent = asPercent(data.streamRequests, data.totalRequests);
  return `<article class="board-panel stream-panel contours">
    <div class="panel-head"><div><h2>流式调用</h2><p>占全部请求</p></div><span class="stream-icon">${I.requests}</span></div>
    <strong class="stream-value">${percent}</strong>
    <p class="stream-note">${metricNumber(data.streamRequests)} 次流式请求</p>
    <button type="button" class="stream-link" onclick="switchTab('usage')">查看接入示例 ${I.arrow}</button>
  </article>`;
}

function pgDashboard() {
  const data = state.data.dashboard;
  const {loading, error} = state.overview;
  const message = error ? `<div class="dashboard-alert" role="alert">${data ? '刷新失败，当前显示上次的数据。' : '无法读取网关统计。'} ${esc(error)}</div>` : '';
  const content = data ? `${overviewMetrics(data)}<div class="board-grid">
    <article class="board-panel activity-panel">${renderActivity()}</article>${successPanel(data)}${rankingPanel(data.recentRequests)}
    ${recentPanel(data.recentRequests)}${streamPanel(data)}</div>`
    : loading ? '<div class="dashboard-loading" role="status"><span class="loading"></span> 正在读取网关统计…</div>' : '';
  return `<div class="page-shell overview" aria-busy="${loading}">${overviewHeader()}${message}${content}</div>`;
}

async function loadDashboard() {
  const view = state.overview;
  const revision = ++view.revision;
  view.loading = true;
  view.error = '';
  updatePage('dashboard');
  const response = await api('/dashboard', {cache:'no-store'});
  if (revision !== view.revision) return;
  view.loading = false;
  if (response.code === '0000' && Array.isArray(response.data?.recentRequests)) {
    state.data.dashboard = response.data;
    view.updatedAt = new Date();
  } else {
    view.error = response.code === '0000' ? '统计数据格式不完整' : response.info || '请求失败';
  }
  updatePage('dashboard');
}
