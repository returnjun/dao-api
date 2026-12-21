// 凭据只存在当前表单内。发现请求由管理员主动发起，未勾选的项不会因筛选而丢失。
function showChannelDiscovery(){
  const sources={
    openai:['OpenAI','https://api.openai.com/v1'],deepseek:['DeepSeek','https://api.deepseek.com/v1'],
    claude:['Claude / Anthropic','https://api.anthropic.com'],gemini:['Gemini','https://generativelanguage.googleapis.com/v1beta'],
    qwen:['通义千问','https://dashscope.aliyuncs.com/compatible-mode/v1'],zhipu:['智谱','https://open.bigmodel.cn/api/paas/v4'],
    moonshot:['Moonshot','https://api.moonshot.cn/v1'],doubao:['豆包','https://ark.cn-beijing.volces.com/api/v3'],
    ollama:['Ollama','http://localhost:11434/v1'],custom:['自定义','']
  };
  showModal(`<form id="channel-discovery" autocomplete="off">
    <div class="modal-header">
      <div class="disc-heading"><h2 class="modal-title">添加渠道</h2>
      <button class="btn btn-icon" type="button" aria-label="关闭" data-close>×</button></div>
      <div class="disc-steps"><span><b>1</b>连接上游</span><i></i><span><b>2</b>选择模型</span></div>
    </div>
    <div class="modal-body">
      <section id="disc-connection">
        <div class="disc-pair">
          <label class="input-group"><span class="input-label">渠道名称</span><input class="input" id="ch-name" required maxlength="100" placeholder="如 OpenAI 官方"></label>
          <label class="input-group"><span class="input-label">渠道类型</span><select class="input" id="ch-type">
            ${Object.entries(sources).map(([type,[name]])=>`<option value="${type}">${name}</option>`).join('')}
          </select></label>
        </div>
        <label class="input-group"><span class="input-label">Base URL</span>
          <input class="input" id="ch-url" type="url" required maxlength="1024" value="${sources.openai[1]}" placeholder="https://api.example.com/v1">
        </label>
        <label class="input-group"><span class="input-label" id="disc-key-label">上游 API Key</span>
          <input class="input" type="password" autocomplete="new-password" id="ch-key" required maxlength="8192" placeholder="请输入供应商提供的密钥">
        </label>
        <div class="disc-note" id="disc-note">检测只读取上游模型目录，不调用模型。请核对地址，密钥将发往该服务。</div>
        <label class="disc-check"><input type="checkbox" id="disc-manual">手动填写模型</label>
        <div id="disc-custom" hidden>
          <label><span class="input-label">模型列表</span><textarea class="input" id="ch-models" placeholder="每行一个模型 ID，或用英文逗号分隔"></textarea></label>
          <label class="disc-check"><input type="checkbox" id="disc-wildcard">允许所有模型（通配，跳过自动同步）</label>
        </div>
        <details class="disc-settings"><summary>路由设置</summary>
          <div class="disc-pair">
            <label><span class="input-label">优先级 · 数值越大越优先</span><input class="input" id="ch-pri" type="number" value="0" required></label>
            <label><span class="input-label">权重 · 同优先级分流</span><input class="input" id="ch-wt" type="number" min="1" value="1" required></label>
          </div>
        </details>
      </section>
      <section id="disc-picker" hidden>
        <div class="disc-catalog"><strong id="disc-result"></strong><span class="badge badge-green">目录已读取</span></div>
        <div class="input-hint">类型和协议为推断结果。实际可用性需保存后主动测试，调用可能产生费用。</div>
        <div class="disc-search">
          <input type="search" id="disc-query" class="input" placeholder="搜索模型 ID" aria-label="搜索模型 ID">
          <select id="disc-category" class="input" aria-label="筛选模型类型"></select>
        </div>
        <div class="disc-selector"><label><input type="checkbox" id="disc-all"> <span id="disc-count"></span></label>
          <button type="button" class="disc-link" id="disc-none">清空选择</button>
          <label><input type="checkbox" id="disc-only-selected">只看已选</label>
          <strong id="disc-selected" aria-live="polite"></strong>
        </div>
        <div class="disc-list" id="disc-options" role="group" aria-label="上游目录"></div>
      </section>
      <div id="disc-sync" hidden>
        <label class="disc-check"><input type="checkbox" id="ch-model-sync-enabled" checked>每日同步新模型</label>
        <div class="input-hint" id="disc-sync-note">保留本次排除的模型。渠道健康检查仅读取目录。</div>
      </div>
      <div id="disc-error" role="alert" hidden></div>
    </div>
    <div class="modal-actions">
      <button class="btn btn-secondary" id="disc-back" type="button">取消</button>
      <button class="btn btn-secondary" id="disc-test" type="button" hidden>保存并前往测试</button>
      <button class="btn btn-primary" id="ch-save" type="submit">检测模型</button>
    </div>
  </form>`);

  const form=document.getElementById('channel-discovery');
  const el=id=>form.querySelector('#'+id);
  const value=id=>el(id).value.trim();
  const manual=()=>el('disc-manual').checked;
  const wildcard=()=>manual()&&el('disc-wildcard').checked;
  const chosen=new Set();
  let preview=null,filtered=[],busy=false,disposed=false,controller=null;
  const error=message=>{
    el('disc-error').textContent=message;
    el('disc-error').hidden=!message;
  };
  form.addEventListener('dispose',()=>{
    disposed=true;
    controller?.abort();
    el('ch-key').value='';
    form.remove();
  },{once:true});
  form.querySelector('[data-close]').onclick=closeModal;
  const selectedCount=()=>{
    const n=filtered.filter(id=>chosen.has(id)).length;
    el('disc-all').checked=n>0&&n===filtered.length;
    el('disc-all').indeterminate=n>0&&n<filtered.length;
    el('disc-all').disabled=!filtered.length;
    el('disc-count').textContent='全选当前 '+filtered.length+' 项';
    el('disc-selected').textContent='已选 '+chosen.size+' / '+preview.models.length;
    el('disc-none').disabled=chosen.size===0;
    el('ch-save').disabled=busy||chosen.size===0;
    el('disc-test').disabled=busy||chosen.size===0;
  };
  function renderModels(){
    const term=value('disc-query').toLowerCase(),type=value('disc-category');
    filtered=preview.models.filter(id=>(!el('disc-only-selected').checked||chosen.has(id))
      &&id.toLowerCase().includes(term)&&(!type||preview.capabilities[id].category===type));
    const list=el('disc-options');
    list.innerHTML=filtered.map((id,index)=>{
      const cap=preview.capabilities[id];
      const badge=cap.autoTest?'blue':cap.testType?'amber':'slate';
      const hint=cap.autoTest?cap.protocol:cap.testType?cap.protocol+' · 单测':cap.protocol==='待确认'?'待确认':cap.protocol+' · 暂不支持';
      return `<label class="disc-row" title="${esc(cap.note)}">
        <input type="checkbox" data-option="${index}" ${chosen.has(id)?'checked':''}>
        <span class="disc-id">${esc(id)}</span><span class="disc-kind">${esc(modelTestCategories[cap.category]||'待识别')}</span>
        <span class="badge badge-${badge}">${esc(hint)}</span>
      </label>`;
    }).join('')||'<div class="disc-empty">没有匹配的模型</div>';
    list.scrollTop=0;
    selectedCount();
  }
  function display(){
    const picking=!!preview;
    form.classList.toggle('is-picking',picking);
    el('disc-connection').hidden=picking;
    el('disc-picker').hidden=!picking;
    el('disc-test').hidden=!picking;
    el('disc-custom').hidden=!manual();
    el('ch-models').disabled=wildcard();
    el('disc-note').hidden=manual();
    el('disc-sync').hidden=!picking&&(!manual()||wildcard());
    el('disc-sync-note').textContent=picking?'未勾选的模型不会被同步加回。健康检查仅读取目录。':'手动渠道会按原有方式探活，可能产生上游费用。';
    el('disc-back').textContent=picking?'上一步':'取消';
    el('ch-save').textContent=picking||manual()?'保存渠道':'检测模型';
    el('ch-save').disabled=false;
    if(picking)renderModels();
    form.closest('.modal').scrollTop=0;
  }
  el('ch-type').onchange=()=>{
    const type=value('ch-type');
    el('ch-url').value=sources[type][1];
    el('ch-key').value='';
    el('ch-key').required=type!=='ollama';
    el('disc-key-label').textContent=type==='ollama'?'上游 API Key（可选）':'上游 API Key';
    error('');
  };
  el('disc-manual').onchange=el('disc-wildcard').onchange=()=>{error('');display()};
  el('disc-back').onclick=()=>{
    if(!preview)return closeModal();
    preview=null;
    chosen.clear();
    el('disc-options').replaceChildren();
    error('');display();
  };
  el('disc-query').oninput=el('disc-category').onchange=el('disc-only-selected').onchange=renderModels;
  el('disc-options').onchange=event=>{
    const id=filtered[Number(event.target.dataset.option)];
    if(id)event.target.checked?chosen.add(id):chosen.delete(id);
    if(el('disc-only-selected').checked)renderModels();
    else selectedCount();
  };
  el('disc-all').onchange=()=>{
    const all=el('disc-all').checked;
    filtered.forEach(id=>all?chosen.add(id):chosen.delete(id));
    renderModels();
  };
  el('disc-none').onclick=()=>{chosen.clear();el('disc-only-selected').checked=false;renderModels()};
  el('disc-test').onclick=()=>submit(true);
  form.onsubmit=e=>{e.preventDefault();if(!preview||!el('disc-query').matches(':focus'))submit(false)};
  // 不允许输入框中的 Enter 意外触发保存。
  el('disc-query').onkeydown=e=>{if(e.key==='Enter')e.preventDefault()};
  async function submit(openTests){
    if(busy||disposed||!form.isConnected||!form.reportValidity())return;
    const name=value('ch-name');
    if(!name)return error('请填写渠道名称');
    const source={type:value('ch-type'),baseUrl:value('ch-url'),apiKey:value('ch-key')};
    if(!source.apiKey&&source.type!=='ollama')return error('请填写上游 API Key');
    const discovering=!preview&&!manual();
    const models=preview?preview.models.filter(id=>chosen.has(id)):wildcard()?[]:
      [...new Set(value('ch-models').split(/[,\n，]/).map(id=>id.trim()).filter(Boolean))];
    if(!discovering&&!models.length&&!wildcard())return error('请至少选择或填写一个模型');
    const body=discovering?source:{...source,name,models,status:1,priority:+value('ch-pri'),weight:+value('ch-wt'),
      config:{modelSyncEnabled:!wildcard()&&el('ch-model-sync-enabled').checked},
      ...(preview?{discoveredModels:preview.models}:{})};
    busy=true;
    error('');
    controller=new AbortController();
    const controls=Array.from(form.querySelectorAll('button:enabled,input:enabled,select:enabled,textarea:enabled'));
    controls.forEach(control=>control.disabled=true);
    if(discovering)el('disc-back').disabled=false;
    el('ch-save').textContent=discovering?'正在读取目录…':'正在保存…';
    try{
      const r=await api(discovering?'/channels/discover-models':'/channels',{
        method:'POST',redirect:'error',cache:'no-store',signal:controller.signal,body:JSON.stringify(body)
      });
      if(!discovering&&r.code==='0000'&&r.data?.id){
        const active=!disposed&&form.isConnected;
        if(active)closeModal();
        toast('渠道已添加 · '+(models.length?models.length+' 个模型':'允许全部模型'));
        loadChannels();loadDashboard();
        if(active&&openTests)openChannelModelTests(r.data.id);
        return;
      }
      if(disposed||!form.isConnected)return;
      if(r.code!=='0000')return error(r.info||'操作失败，请重试');
      if(!discovering||!r.data?.models?.length||!r.data.capabilities)return error('未获取完整的模型目录，可切换为手动填写。');
      preview=r.data;
      el('ch-url').value=preview.baseUrl;
      el('disc-result').textContent=name+' · '+preview.models.length+' 个模型';
      el('disc-query').value='';
      el('disc-only-selected').checked=false;
      const counts=new Map();
      preview.models.forEach(id=>{
        chosen.add(id);
        const type=preview.capabilities[id].category;
        counts.set(type,(counts.get(type)||0)+1);
      });
      el('disc-category').innerHTML='<option value="">全部类型</option>'+Array.from(counts,([type,n])=>
        `<option value="${esc(type)}">${esc(modelTestCategories[type]||'待识别')} · ${n}</option>`).join('');
    }finally{
      busy=false;
      if(!disposed&&form.isConnected){
        controls.forEach(control=>control.disabled=false);
        if(discovering&&preview)display();
        else el('ch-save').textContent=discovering?'检测模型':'保存渠道';
      }
    }
  }
  el('ch-name').focus();
}
