function findGatewayKey(id) {
  return state.data.apiKeys.find(key => String(key.id || key.keyId) === id);
}

function gatewayKeyValue(key) {
  return key?.key || key?.apiKey || '';
}

async function readGatewayKey(id) {
  const result = await api('/api-keys/' + encodeURIComponent(id), {cache:'no-store'});
  return result.code === '0000' ? gatewayKeyValue(result.data) : '';
}

async function copyGatewayKey(id) {
  const value = id === undefined ? val('key-key') : await readGatewayKey(id);
  if (!value) return toast('没有可复制的密钥', 'error');
  return copyText(value, '密钥已复制');
}

function usdAmount(value) {
  const amount = String(value ?? '0');
  const decimal = /e/i.test(amount) ? Number(amount).toFixed(12) : amount;
  return decimal.replace(/(\.\d*?[1-9])0+$|\.0+$/, '$1');
}

function pgApiKeys(){
  const keys=state.data.apiKeys||[];
  return`<div class="page-shell">
  <div class="page-header"><div><div class="page-title">API 密钥</div><div class="page-subtitle">管理模型访问权限和美元预算</div></div>
    <div class="page-header-actions"><button class="btn btn-secondary btn-sm" onclick="loadApiKeys()">${I.refresh}刷新</button><button class="btn btn-secondary btn-sm" onclick="showModelPriceModal()">模型计价</button><button class="btn btn-primary" onclick="showKeyModal()">${I.plus}添加密钥</button></div>
  </div>
  <div class="surface" style="overflow:hidden"><div class="table-wrap">
    <table class="table"><thead><tr><th>名称</th><th>密钥</th><th>状态</th><th>可用模型</th><th>已用 / 预算（USD）</th><th>用量额度</th><th>创建时间</th><th>操作</th></tr></thead><tbody>
    ${keys.map(k=>{
      const kid=k.id||k.keyId||'';
      const kkey=gatewayKeyValue(k);
      const showFull=Object.hasOwn(state.keyVisible,kid);
      const pct=k.quotaLimit>0?Math.min(k.quotaUsed/k.quotaLimit*100,100):0;
      const pctColor=pct>=90?'var(--red)':pct>=70?'var(--amber)':'var(--primary)';
      const hasBudget = Number(k.budgetLimitUsd) > 0;
      const budgetReached = hasBudget && Number(k.spentUsd) >= Number(k.budgetLimitUsd);
      return `<tr>
      <td class="gateway-key-name">${esc(k.name)}</td>
      <td><div class="gateway-key-field">
        <span class="gateway-key-value">${showFull?esc(state.keyVisible[kid]):'••••••••'+esc(kkey.slice(-4))}</span>
        <button type="button" class="btn btn-secondary btn-sm gateway-key-copy" data-key-id="${esc(kid)}" onclick="copyGatewayKey(this.dataset.keyId)" aria-label="复制密钥" title="复制完整密钥" ${kid && kkey ? '' : 'disabled'}>${I.copy}复制</button>
        <button type="button" class="btn btn-secondary btn-sm btn-icon" data-key-id="${esc(kid)}" onclick="toggleKey(this.dataset.keyId)" title="${showFull?'隐藏':'显示'}">${showFull?I.eyeOff:I.eye}</button>
      </div></td>
      <td><div class="switch ${(k.status===1?'on':'')}" onclick="toggleKeyStatus('${kid}',${k.status===1?0:1})" title="${k.status===1?'点击禁用':'点击启用'}"><div class="switch-knob"></div></div></td>
      <td>${k.allowedModels?.length ? renderChannelModels(k.allowedModels) : '<span class="tag">全部模型</span>'}</td>
      <td><span class="key-usd ${budgetReached ? 'key-usd-reached' : ''}" title="包含正在处理的请求预扣金额">$${esc(usdAmount(k.spentUsd))} / ${hasBudget ? '$' + esc(usdAmount(k.budgetLimitUsd)) : '不限'}</span></td>
      <td><div style="display:flex;align-items:center;gap:10px"><div class="progress" style="width:90px"><div class="progress-bar" style="width:${pct}%;background:${pctColor}"></div></div><span style="font-size:11px;color:var(--muted-foreground);font-variant-numeric:tabular-nums;white-space:nowrap">${k.quotaUsed||0}/${k.quotaLimit===0?'∞':k.quotaLimit}</span></div></td>
      <td style="color:var(--muted-foreground);font-size:12px">${fmtDate(k.createdAt)}</td>
      <td><div class="row-actions">
        <button class="btn btn-secondary btn-sm btn-icon" onclick="showKeyModal('${kid}')" title="编辑">${I.edit}</button>
        <button class="btn btn-danger btn-sm btn-icon" data-name="${esc(k.name)}" data-id="${esc(kid)}" onclick="confirmDel('密钥',this.dataset.name,()=>delKey(this.dataset.id))" title="删除">${I.trash}</button>
      </div></td>
    </tr>`;
    }).join('')||emptyRow(8,'暂无密钥','点击右上角添加密钥')}
    </tbody></table>
  </div></div></div>`;
}

async function loadApiKeys(){state.keyVisible={};const r=await api('/api-keys');if(r.code==='0000')state.data.apiKeys=r.data||[];updatePage('apikeys')}

function generateGatewayApiKey() {
  return 'sk-daoapi-' + randomKey();
}

async function loadKeyModelCatalog() {
  const result = await api('/api-keys/model-prices', {cache:'no-store'});
  if (result.code !== '0000') {
    toast(result.info || '无法读取模型列表', 'error');
    return null;
  }
  return result.data;
}

async function showKeyModal(id){
  const k=id?findGatewayKey(id):null;
  if (id && !k) return;
  const catalog = await loadKeyModelCatalog();
  if (!catalog) return;
  const available = new Set(catalog.models);
  const priced = new Set(catalog.prices.map(price => price.model));
  const selected = new Set(k?.allowedModels || []);
  const models = Array.from(new Set([...available, ...selected])).sort();
  const title=id?'编辑密钥':'添加密钥';
  showModal(`<div class="modal-header"><div class="modal-title">${title}</div></div>
  <div class="modal-body">
  <div class="input-group"><label class="input-label">密钥名称</label><input class="input" id="key-name" value="${k?esc(k.name):''}" placeholder="如：测试密钥"></div>
  ${!id?`<div class="input-group"><label class="input-label" for="key-key">密钥</label>
    <div class="gateway-key-field">
      <input class="input" id="key-key" value="${generateGatewayApiKey()}" readonly>
      <button type="button" class="btn btn-secondary btn-sm gateway-key-copy" onclick="copyGatewayKey()" aria-label="复制密钥" title="复制完整密钥">${I.copy}复制</button>
      <button type="button" class="btn btn-secondary btn-sm btn-icon" aria-label="重新生成密钥" title="重新生成密钥" onclick="document.getElementById('key-key').value=generateGatewayApiKey()">${I.refresh}</button>
    </div>
    <div class="input-hint">点击「确认」保存后，密钥才会生效。</div>
  </div>`:''}
  <div class="input-group">
    <label class="input-label" for="key-model-mode">可用模型</label>
    <select class="input" id="key-model-mode" onchange="document.getElementById('key-model-options').hidden=this.value==='all'">
      <option value="all" ${selected.size ? '' : 'selected'}>全部可用模型</option>
      <option value="selected" ${selected.size ? 'selected' : ''}>仅允许选中的模型</option>
    </select>
    <div id="key-model-options" class="key-model-options" role="group" aria-label="选择可用模型" ${selected.size ? '' : 'hidden'}>
      ${models.map(model => `<label class="key-model-option">
        <input type="checkbox" name="key-allowed-model" value="${esc(model)}" ${selected.has(model) ? 'checked' : ''}>
        <span>${esc(model)}</span>
        <small>${!available.has(model) ? '当前不可用' : priced.has(model) ? '' : '未计价'}</small>
      </label>`).join('') || '<div class="input-hint">请先在启用的渠道中配置模型。</div>'}
    </div>
  </div>
  <div class="key-budget-fields">
    <div class="input-group"><label class="input-label" for="key-budget-usd">累计预算（USD）</label><input class="input" type="number" min="0" step="any" id="key-budget-usd" value="${esc(usdAmount(k?.budgetLimitUsd))}" placeholder="0"></div>
    <div class="input-group"><label class="input-label" for="key-quota">原用量额度</label><input class="input" type="number" min="0" step="1" id="key-quota" value="${k?.quotaLimit ?? 0}" placeholder="0"></div>
  </div>
  <div class="input-hint">0 表示不限。设置美元预算后，只有已计价的模型才能发起付费调用。</div>
  </div>
  <div class="modal-actions"><button class="btn btn-secondary" onclick="closeModal()">取消</button><button class="btn btn-primary" onclick="saveKey('${id||''}')">确认</button></div>`);
}

async function saveKey(id){
  const allowedModels = val('key-model-mode') === 'selected'
    ? Array.from(document.querySelectorAll('#key-model-options input:checked'), input => input.value)
    : [];
  if (val('key-model-mode') === 'selected' && !allowedModels.length) {
    return toast('请至少选择一个模型，或改为全部模型', 'error');
  }
  const quota = document.getElementById('key-quota');
  const budget = document.getElementById('key-budget-usd');
  if (!quota.reportValidity() || !budget.reportValidity()) return;
  const body = {
    name: val('key-name').trim(),
    quotaLimit: Number(quota.value || 0),
    budgetLimitUsd: budget.value || '0',
    allowedModels
  };
  if(!body.name){toast('请输入密钥名称','error');return}
  if(!id)body.key=val('key-key');
  const path = id ? '/api-keys/' + encodeURIComponent(id) : '/api-keys';
  const r = await api(path, {method:id ? 'PUT' : 'POST', body:JSON.stringify(body)});
  if(r.code==='0000'){toast(id?'密钥更新成功':'密钥添加成功');closeModal();loadApiKeys();loadDashboard()}else toast(r.info||'操作失败','error');
}

async function showModelPriceModal() {
  const catalog = await loadKeyModelCatalog();
  if (!catalog) return;
  const prices = new Map(catalog.prices.map(price => [price.model, price]));
  const models = Array.from(new Set([...catalog.models, ...prices.keys()])).sort();
  if (!models.length) return toast('请先在启用的渠道中配置模型', 'info');
  showModal(`<div class="modal-header"><div class="modal-title">模型计价</div></div>
    <div class="modal-body">
      <div class="input-group">
        <label class="input-label" for="price-model">网关模型</label>
        <select class="input" id="price-model">${models.map(model => `<option value="${esc(model)}">${esc(model)}${prices.has(model) ? '' : '（未计价）'}</option>`).join('')}</select>
      </div>
      <div class="key-budget-fields">
        <div class="input-group"><label class="input-label" for="price-input">输入（USD / 百万 Token）</label><input class="input" type="number" min="0" step="any" id="price-input" required></div>
        <div class="input-group"><label class="input-label" for="price-output">输出（USD / 百万 Token）</label><input class="input" type="number" min="0" step="any" id="price-output" required></div>
        <div class="input-group"><label class="input-label" for="price-max-input">最大输入 Token</label><input class="input" type="number" min="1" step="1" id="price-max-input" required></div>
        <div class="input-group"><label class="input-label" for="price-max-output">最大输出 Token</label><input class="input" type="number" min="1" step="1" id="price-max-output" required></div>
      </div>
      <div class="input-hint">填写上游模型的单价与 Token 上限。网关按上限预扣，结束后按上游返回的用量结算。</div>
    </div>
    <div class="modal-actions"><button class="btn btn-secondary" onclick="closeModal()">取消</button><button class="btn btn-primary" onclick="saveModelPrice(this)">保存单价</button></div>`);
  const modelSelect = document.getElementById('price-model');
  const fillPrice = () => {
    const price = prices.get(modelSelect.value);
    document.getElementById('price-input').value = price ? usdAmount(price.inputUsdPerMillion) : '';
    document.getElementById('price-output').value = price ? usdAmount(price.outputUsdPerMillion) : '';
    document.getElementById('price-max-input').value = price?.maxInputTokens ?? '';
    document.getElementById('price-max-output').value = price?.maxOutputTokens ?? '';
  };
  modelSelect.addEventListener('change', fillPrice);
  fillPrice();
}

async function saveModelPrice(button) {
  const fields = ['price-input', 'price-output', 'price-max-input', 'price-max-output']
    .map(id => document.getElementById(id));
  if (!fields.every(field => field.reportValidity())) return;
  const [input, output, maxInput, maxOutput] = fields.map(field => field.value);
  const body = {
    model: val('price-model'),
    inputUsdPerMillion: input,
    outputUsdPerMillion: output,
    maxInputTokens: Number(maxInput),
    maxOutputTokens: Number(maxOutput)
  };
  button.disabled = true;
  try {
    const result = await api('/api-keys/model-prices', {method:'PUT', body:JSON.stringify(body)});
    if (result.code !== '0000') return toast(result.info || '计价保存失败', 'error');
    toast('模型单价已保存', 'success');
    closeModal();
  } finally {
    button.disabled = false;
  }
}

async function delKey(id){const r=await api('/api-keys/'+id,{method:'DELETE'});if(r.code==='0000'){toast('密钥已删除');loadApiKeys();loadDashboard()}else toast(r.info||'删除失败','error')}
async function toggleKeyStatus(id,status){const r=await api('/api-keys/'+id,{method:'PUT',body:JSON.stringify({status})});if(r.code==='0000'){toast(status===1?'密钥已启用':'密钥已禁用');loadApiKeys()}else toast(r.info||'操作失败','error')}
async function toggleKey(id) {
  if (Object.hasOwn(state.keyVisible,id)) {
    delete state.keyVisible[id];
  } else {
    const value = await readGatewayKey(id);
    if (!value) return toast('读取密钥失败', 'error');
    state.keyVisible[id] = value;
    setTimeout(() => {
      if (Object.hasOwn(state.keyVisible,id)) {
        delete state.keyVisible[id];
        updatePage('apikeys');
      }
    }, 15000);
  }
  updatePage('apikeys');
}
