const syncingChannelIds=new Set();

function pgChannels(){
  const chs=state.data.channels||[];
  return`<div class="page-shell">
  <div class="page-header"><div><div class="page-title">渠道管理</div><div class="page-subtitle">配置 LLM 供应商渠道 · 负载均衡 · 故障转移</div></div>
    <div class="page-header-actions"><button class="btn btn-secondary btn-sm" onclick="loadChannels()">${I.refresh}刷新</button><button class="btn btn-primary" onclick="showChannelModal()">${I.plus}添加渠道</button></div>
  </div>
  <div class="surface" style="overflow:hidden"><div class="table-wrap">
    <table class="table"><thead><tr><th>名称</th><th>类型</th><th>Base URL</th><th>模型</th><th>优先级</th><th>权重</th><th>状态</th><th>操作</th></tr></thead><tbody>
    ${chs.map(ch=>{
      const syncing=syncingChannelIds.has(ch.id);
      const automatic=ch.models?.length&&ch.config?.modelSyncEnabled!==false;
      const syncMode=ch.status!==1?'同步已暂停':automatic?'每日自动同步':'仅手动同步';
      return `<tr>
      <td><strong>${esc(ch.name)}</strong><div class="input-hint ch-sync-mode">${syncMode}</div></td>
      <td><span class="badge badge-blue">${esc(ch.type)}</span></td>
      <td><span class="ch-url" title="${esc(ch.baseUrl||'')}">${esc(ch.baseUrl||'-')}</span></td>
      <td>${renderChannelModels(ch.models||[])}</td>
      <td><span style="font-variant-numeric:tabular-nums">${ch.priority??0}</span></td>
      <td><span style="font-variant-numeric:tabular-nums">${ch.weight??1}</span></td>
      <td><div class="switch ${ch.status===1?'on':''}" data-id="${esc(ch.id)}" onclick="toggleChannelStatus(this.dataset.id,${ch.status===1?0:1})" title="${ch.status===1?'点击禁用':'点击启用'}"><div class="switch-knob"></div></div></td>
      <td><div class="row-actions" data-id="${esc(ch.id)}">
        <button class="btn btn-secondary btn-sm" data-sync-channel="${esc(ch.id)}" onclick="requestChannelModelSync(this.dataset.syncChannel)" title="${ch.status===1?'从上游同步模型':'启用渠道后可同步模型'}" ${syncing||ch.status!==1?'disabled':''}>${syncing?'<span class="loading"></span>同步中':I.refresh+'同步模型'}</button>
        <button class="btn btn-secondary btn-sm btn-icon" onclick="testChannel(this.parentElement.dataset.id)" title="测试连接">${I.test}</button>
        <button class="btn btn-secondary btn-sm btn-icon" onclick="showChannelModal(this.parentElement.dataset.id)" title="编辑" ${syncing?'disabled':''}>${I.edit}</button>
        <button class="btn btn-danger btn-sm btn-icon" data-name="${esc(ch.name)}" onclick="confirmDel('渠道',this.dataset.name,()=>delChannel(this.parentElement.dataset.id))" title="删除" ${syncing?'disabled':''}>${I.trash}</button>
      </div></td>
    </tr>`}).join('')||emptyRow(8,'暂无渠道','点击右上角添加渠道')}
    </tbody></table>
  </div></div></div>`;
}

function renderChannelModels(models){
  const visible=models.slice(0,3).map(model=>`<span class="tag" title="${esc(model)}">${esc(model)}</span>`).join('');
  const remaining=models.slice(3);
  const more=remaining.length?`<span class="tag" title="${esc(remaining.join(', '))}">+${remaining.length}</span>`:'';
  return `<div class="ch-models">${visible||'全部模型'}${more}</div>`;
}

async function loadChannels(){
  const r=await api('/channels',{cache:'no-store'});
  if(r.code==='0000')state.data.channels=r.data||[];
  else toast('无法刷新渠道列表，请重试','error');
  updatePage('channels');
  if(state.activeTab==='usage')fillUsageModels();
}

function channelSyncCounts(result){
  return `新增 ${result.added} · 移除 ${result.removed} · 仍缺失 ${result.missing} · 共 ${result.total} 个模型`;
}

function requestChannelModelSync(id){
  const ch=state.data.channels.find(c=>c.id===id);
  if(ch?.status!==1||syncingChannelIds.has(id))return;
  if(ch.models?.length)return syncChannelModels(ch);
  showModal(`<div class="modal-header"><div class="modal-title">确认同步模型</div></div>
    <div class="modal-body">「${esc(ch.name)}」目前允许所有模型。同步后将按上游目录填写模型列表，未列出的模型可能无法再通过此渠道调用。</div>
    <div class="modal-actions"><button class="btn btn-secondary" onclick="closeModal()">取消</button><button class="btn btn-primary" id="ch-confirm-sync">确认同步</button></div>`);
  document.getElementById('ch-confirm-sync').onclick=()=>{closeModal();syncChannelModels(ch,true)};
}

async function syncChannelModels(ch,replaceWildcard=false){
  syncingChannelIds.add(ch.id);
  updatePage('channels');
  try{
    const path='/channels/'+encodeURIComponent(ch.id)+'/sync-models';
    const r=await api(replaceWildcard?path+'?replaceWildcard=true':path,{method:'POST'});
    const result=r.code==='0000'?r.data:null;
    if(!result?.success){
      const reason=r.code==='0000'?result?.message:r.info;
      toast(`${ch.name} 同步失败 · ${reason||'无法读取同步结果'}`,'error');
      return;
    }
    toast(`${ch.name} 同步成功 · ${channelSyncCounts(result)}`);
    await loadChannels();
    if(state.activeTab==='models')loadModels();
    if(state.activeTab==='dashboard')loadDashboard();
  }finally{
    syncingChannelIds.delete(ch.id);
    updatePage('channels');
  }
}

async function loadChannelSyncStatus(id){
  const output=document.getElementById('ch-model-sync-status');
  const r=await api('/channels/'+encodeURIComponent(id)+'/model-sync',{cache:'no-store'});
  if(r.code!=='0000'){output.textContent='无法读取最近同步记录';return}
  if(!r.data){output.textContent='暂无同步记录';return}
  const result=r.data;
  output.dataset.success=String(result.success);
  const detail=result.success?channelSyncCounts(result):result.message||'同步失败';
  output.textContent=`最近同步 · ${fmtDate(result.syncedAt,true)} · ${result.success?'成功':'失败'}\n${detail}`;
}

function showChannelModal(id){
  if(!id)return showChannelDiscovery();
  const ch=id?(state.data.channels||[]).find(c=>c.id===id):null;
  if(id&&!ch){toast('渠道已变更，请刷新列表','error');return}
  const originalModels=ch?[...(ch.models||[])]:undefined;
  const title=id?'编辑渠道':'添加渠道';
  showModal(`<div class="modal-header"><div class="modal-title">${title}</div></div>
  <div class="modal-body">
  <div class="input-group"><label class="input-label">渠道名称</label><input class="input" id="ch-name" value="${ch?esc(ch.name):''}" placeholder="如：OpenAI 官方"></div>
  <div class="input-group"><label class="input-label">渠道类型</label><select class="input" id="ch-type">
  ${['openai','deepseek','claude','gemini','qwen','zhipu','moonshot','doubao','ollama','custom'].map(t=>`<option value="${t}" ${ch&&ch.type===t?'selected':''}>${t==='claude'?'Claude / Anthropic':t.charAt(0).toUpperCase()+t.slice(1)}</option>`).join('')}
  </select></div>
  <div class="input-group"><label class="input-label">Base URL</label><input class="input" id="ch-url" value="${ch?esc(ch.baseUrl||''):''}" placeholder="https://api.openai.com/v1"></div>
  <div class="input-group"><label class="input-label" for="ch-key">API Key</label><input class="input" type="password" autocomplete="new-password" id="ch-key" placeholder="${ch?.apiKey?'已配置，留空保持不变':'填写供应商密钥'}"><div class="input-hint">${ch?.apiKey?'仅在更换密钥或更改上游地址、类型时重新填写。':'密钥仅供网关转发使用，保存后不再显示。'}</div></div>
  <div class="input-group"><label class="input-label" for="ch-models">模型列表</label><input class="input" id="ch-models" value="${esc(originalModels?.join(', '))}" placeholder="gpt-4o, gpt-4o-mini"><div class="input-hint">多个模型用逗号分隔。留空表示允许所有模型，自动同步会跳过此渠道。</div></div>
  <div class="input-group surface-soft ch-sync-settings">
    <label class="input-label" for="ch-model-sync-enabled"><input type="checkbox" id="ch-model-sync-enabled" ${ch?.config?.modelSyncEnabled!==false?'checked':''}>每日自动同步模型</label>
    <div class="input-hint">关闭后仍可手动同步。仅在上游连续缺失超过 30 天且近期无成功调用时移除模型。同步失败不会移除模型。</div>
    ${ch.config?.modelSyncExcluded?.length?`<label class="input-hint"><input type="checkbox" id="ch-restore-models"> 取消原先对 ${ch.config.modelSyncExcluded.length} 个模型的排除，下次同步时重新检查</label>`:''}
    ${ch?'<div class="input-hint" id="ch-model-sync-status" role="status">正在读取最近同步记录…</div>':''}
  </div>
  <div style="display:grid;grid-template-columns:1fr 1fr;gap:12px">
    <div class="input-group"><label class="input-label">优先级</label><input class="input" type="number" id="ch-pri" value="${ch?ch.priority:0}"><div class="input-hint">数字越大越优先</div></div>
    <div class="input-group"><label class="input-label">权重</label><input class="input" type="number" id="ch-wt" value="${ch?ch.weight:1}"><div class="input-hint">同优先级负载分配</div></div>
  </div>
  </div>
  <div class="modal-actions"><button class="btn btn-secondary" onclick="closeModal()">取消</button><button class="btn btn-primary" id="ch-save">确认</button></div>`);
  document.getElementById('ch-save').onclick=()=>saveChannel(id,originalModels);
  if(ch)loadChannelSyncStatus(id);
}

async function saveChannel(id,originalModels){
  const input=val('ch-models');
  const models=input===originalModels?.join(', ')?originalModels:input.split(',').map(s=>s.trim()).filter(Boolean);
  const previous=id?state.data.channels.find(c=>c.id===id):null;
  const config={...previous?.config,modelSyncEnabled:document.getElementById('ch-model-sync-enabled').checked};
  if(document.getElementById('ch-restore-models')?.checked)config.modelSyncExcluded=[];
  const body={name:val('ch-name'),type:val('ch-type'),baseUrl:val('ch-url'),apiKey:val('ch-key'),models,originalModels,priority:+val('ch-pri'),weight:+val('ch-wt'),status:previous?.status??1,config,modelMapping:previous?.modelMapping};
  if(!body.name){toast('请输入渠道名称','error');return}
  if(previous&&!body.apiKey) delete body.apiKey;
  const r=await api(id?'/channels/'+encodeURIComponent(id):'/channels',{method:id?'PUT':'POST',body:JSON.stringify(body)});
  if(r.code==='0000'&&r.data!==false){toast(id?'渠道更新成功':'渠道添加成功');closeModal();loadChannels();loadDashboard()}
  else if(r.data===false){toast('渠道已变更，请重新打开编辑窗口','error');loadChannels()}
  else toast(r.info||'操作失败','error');
}
async function delChannel(id){const r=await api('/channels/'+id,{method:'DELETE'});if(r.code==='0000'){toast('渠道已删除');loadChannels();loadDashboard()}else toast(r.info||'删除失败','error')}
async function testChannel(id){
  toast('正在测试渠道连通性...','info');
  const r=await api('/channels/'+id+'/test',{method:'POST'});
  if(r.code==='0000'&&r.data?.success){
    const catalog=state.data.channels.find(c=>c.id===id)?.config?.probeMode==='models';
    toast(catalog?'模型目录可访问，请在「模型测试」中验证生成能力':'渠道测试成功，连接正常');
  }else toast(r.code==='0000'?r.data?.message||'渠道连通性测试失败':r.info||'测试失败','error');
}
async function toggleChannelStatus(id,status){const r=await api('/channels/'+id+'/status?status='+status,{method:'PATCH'});if(r.code==='0000'){toast(status===1?'渠道已启用':'渠道已禁用');loadChannels()}else toast(r.info||'操作失败','error')}
