const modelTestTypes={auto:'智能匹配',chat:'对话',responses:'Responses 对话',embeddings:'向量嵌入',rerank:'重排',moderation:'内容审核',image:'图片生成'};
const modelTestCategories={text:'文本',embedding:'向量',rerank:'重排',image:'图片',moderation:'审核',audio:'音频',realtime:'实时',unknown:'待识别'};
const modelTestConcurrency=4;

function selectedModelTestChannel(view){
  return view.channels.find(channel=>channel.id===view.channelId);
}

function modelTestsBusy(view){
  const results=view.resultsByChannel.get(view.channelId);
  return view.loading||view.batch!==null||!!results&&[...results.values()].some(result=>result.loading);
}

function testCapability(channel,model){
  return Object.hasOwn(channel.capabilities||{},model)?channel.capabilities[model]:null;
}

function canAutoTest(cap){
  return cap?.autoTest===true&&!!cap.testType&&Object.hasOwn(modelTestTypes,cap.testType)
    &&cap.testType!=='image'&&!['unknown','image','audio','realtime'].includes(cap.category);
}

function modelTestChoice(channel,model,type){
  const cap=testCapability(channel,model);
  if(channel.status!==1||(cap&&!cap.testType&&cap.protocol!=='待确认'))return null;
  if(type==='auto')return canAutoTest(cap)?'auto':cap?.testType||null;
  if(cap?.category==='image'&&type!=='image')return null;
  if(type==='image'&&cap&&!['unknown','image'].includes(cap.category))return null;
  return Object.hasOwn(modelTestTypes,type)?type:null;
}

function visibleTestModels(view,channel){
  const term=view.search.trim().toLowerCase();
  const models=channel?.models||[];
  return term?models.filter(model=>model.toLowerCase().includes(term)):models;
}

function autoTestModels(view,channel){
  if(channel?.status!==1)return [];
  return visibleTestModels(view,channel).filter(model=>canAutoTest(testCapability(channel,model)));
}

function pgModels(){
  const view=state.modelTests;
  const {channelId,type,channels,search,batch}=view;
  const channel=selectedModelTestChannel(view);
  const busy=modelTestsBusy(view);
  const hint=channel&&channel.status!==1?'渠道已停用，请启用后再测试。':
    '批量测试按模型匹配协议，跳过图片、搜索、待识别和不支持的模型。单项测试可手动指定协议。';
  return `<div class="page-shell">
    <div class="page-header"><div><div class="page-title">模型测试</div>
      <div class="page-subtitle">类型与协议为推断结果。测试会真实调用上游，可能产生费用。</div></div>
      <div class="page-header-actions">
        <button class="btn btn-secondary btn-sm" onclick="loadModels()" ${busy?'disabled':''}>${I.refresh}刷新</button>
        ${batch?`<button class="btn btn-secondary btn-sm" onclick="stopModelTests()" ${batch.stopped?'disabled':''}>${batch.stopped?'等待进行中的测试结束':'停止剩余测试'}</button>`:
          `<button id="model-test-all" class="btn btn-primary btn-sm" onclick="testAllModels()" ${busy||!autoTestModels(view,channel).length?'disabled':''}>${I.test}<span>${search.trim()?'测试筛选结果':'测试全部'}</span></button>`}
      </div>
    </div>
    <div class="surface test-controls">
      <div class="test-fields">
        <label><span class="input-label">测试渠道</span>
          <select class="input" id="model-test-channel" onchange="selectModelTestChannel(this.value)" ${busy||!channels.length?'disabled':''}>
            ${channels.map(item=>{
              const typeLabel=item.type?' · '+item.type:'';
              const statusLabel=item.status===1?'':'（已停用）';
              return `<option value="${esc(item.id)}" ${item.id===channelId?'selected':''}>${esc(item.name+typeLabel+statusLabel)}</option>`;
            }).join('')||'<option value="">暂无渠道</option>'}
          </select>
        </label>
        <label><span class="input-label">单项测试方式</span>
          <select class="input" id="model-test-type" onchange="state.modelTests.type=this.value;updateModelTestList()" ${busy?'disabled':''}>
            ${Object.entries(modelTestTypes).map(([value,label])=>`<option value="${value}" ${value===type?'selected':''}>${label}</option>`).join('')}
          </select>
        </label>
        <label><span class="input-label">查找模型</span>
          <input id="model-test-search" class="input" type="search" placeholder="输入模型名称" value="${esc(search)}" oninput="state.modelTests.search=this.value;updateModelTestList()" ${busy?'disabled':''}>
        </label>
      </div>
      <div class="input-hint">${hint}</div>
      <div id="model-test-stats" role="status">${modelTestStats(view,channel)}</div>
    </div>
    <div class="surface test-list"><div class="table-wrap">
      <table class="table"><thead><tr><th>模型</th><th>建议协议</th><th>最近测试</th><th>响应时间</th><th>操作</th></tr></thead>
        <tbody id="model-test-rows">${modelTestRows(view,channel)}</tbody>
      </table>
    </div></div>
  </div>`;
}

function modelTestStats(view,channel){
  if(view.loading||!channel?.models?.length)return '';
  const visible=visibleTestModels(view,channel);
  const results=view.resultsByChannel.get(channel.id);
  let passed=0,failed=0;
  for(const model of visible){
    const item=results?.get(model);
    if(!item||item.loading)continue;
    if(item.success)passed++;
    else failed++;
  }
  const batch=view.batch;
  const summary=batch?`已完成 ${batch.completed} / ${batch.total} · 测试中 ${batch.started-batch.completed}`:
    `共 ${visible.length} 个模型 · 可批量测试 ${autoTestModels(view,channel).length} 个`;
  return `<span>${summary}</span><span class="badge badge-green">通过 ${passed}</span>
    <span class="badge ${failed?'badge-red':'badge-slate'}">失败 ${failed}</span>
    ${batch?`<progress aria-label="批量测试进度" max="${batch.total}" value="${batch.completed}"></progress>`:''}`;
}

function modelTestRows(view,channel){
  if(view.loading)return emptyRow(5,'正在加载渠道模型');
  if(view.error)return emptyRow(5,'无法加载模型',view.error);
  if(!channel?.models?.length)return emptyRow(5,'暂无可测试模型',channel?'请在渠道管理中为该渠道配置模型':'请先添加渠道');
  const models=visibleTestModels(view,channel);
  if(!models.length)return emptyRow(5,'未找到匹配模型','试试其他关键词');
  const busy=modelTestsBusy(view);
  return models.map(model=>{
    const cap=testCapability(channel,model);
    const result=view.resultsByChannel.get(channel.id)?.get(model);
    const category=modelTestCategories[cap?.category]||modelTestCategories.unknown;
    const choice=modelTestChoice(channel,model,view.type);
    const tip=canAutoTest(cap)?'':cap?.note||'请选择单项测试方式';
    return `<tr data-test-row="${esc(model)}">
      <td><strong>${esc(model)}</strong><span class="tag">${esc(category)}</span></td>
      <td>${esc(cap?.protocol||'待确认')}${tip?`<div class="input-hint">${esc(tip)}</div>`:''}</td>
      <td class="test-result">${renderModelTestResult(result)}</td>
      <td class="test-time">${modelTestDuration(result)}</td>
      <td><button class="btn btn-secondary btn-sm" data-model="${esc(model)}" onclick="testSelectedChannelModel(this.dataset.model)" ${busy||!choice?'disabled':''}>${I.test}${choice&&!canAutoTest(cap)?'单独测试':'测试'}</button></td>
    </tr>`;
  }).join('');
}

function modelTestDuration(result){
  return result?.durationMs!=null?`${esc(result.durationMs)} ms`:'—';
}

function renderModelTestResult(result){
  if(!result)return '<span class="badge badge-slate">未测试</span>';
  if(result.loading)return '<span class="badge badge-blue" role="status">测试中</span>';
  const badge=result.success?'badge-green':'badge-red';
  const status=result.success?'通过':'失败';
  const method=modelTestTypes[result.type]||result.type;
  const details=[method,result.statusCode?'HTTP '+result.statusCode:'',result.message].filter(Boolean).join(' · ');
  return `<span class="badge ${badge}" role="status">${status}</span>
    ${result.testedAt?`<span class="input-hint"> ${esc(fmtDate(result.testedAt))}</span>`:''}
    <div class="input-hint">${esc(details)}</div>`;
}

function updateModelTestList(){
  const view=state.modelTests;
  const channel=selectedModelTestChannel(view);
  updatePartial('#model-test-rows',modelTestRows(view,channel));
  updatePartial('#model-test-stats',modelTestStats(view,channel));
  const button=document.getElementById('model-test-all');
  if(button){
    button.disabled=modelTestsBusy(view)||!autoTestModels(view,channel).length;
    button.querySelector('span').textContent=view.search.trim()?'测试筛选结果':'测试全部';
  }
}

async function loadModels(){
  const view=state.modelTests;
  if(modelTestsBusy(view))return;
  view.loading=true;
  view.error='';
  updatePage('models');
  const r=await api('/model-tests/channels',{cache:'no-store'});
  view.loading=false;
  if(r?.code==='0000'&&Array.isArray(r.data)){
    view.channels=r.data;
    view.resultsByChannel=new Map(view.channels.map(item=>[item.id,new Map(Object.entries(item.latestTests||{}))]));
    const channel=selectedModelTestChannel(view)||view.channels.find(item=>item.status===1&&item.models.length)||view.channels[0];
    if(channel?.id!==view.channelId)view.search='';
    view.channelId=channel?.id||'';
  }else{
    view.channels=[];
    view.error=r?.info||'无法加载渠道模型';
  }
  updatePage('models');
}

function openChannelModelTests(id){
  const view=state.modelTests;
  if(!view.loading&&modelTestsBusy(view)){
    toast('请等待当前测试结束后再切换渠道','info');
    return switchTab('models');
  }
  view.channelId=id;
  view.type='auto';
  view.search='';
  return switchTab('models');
}

function selectModelTestChannel(channelId){
  const view=state.modelTests;
  if(modelTestsBusy(view)||!view.channels.some(channel=>channel.id===channelId))return;
  view.channelId=channelId;
  view.type='auto';
  view.search='';
  updatePage('models');
}

function confirmModelTest(title,description,start){
  showModal(`<div class="modal-header"><div class="modal-title">${esc(title)}</div></div>
    <div class="modal-body test-confirm">${esc(description)}</div>
    <div class="modal-actions"><button class="btn btn-secondary" onclick="closeModal()">取消</button>
    <button class="btn btn-primary" id="model-test-confirm">确认测试</button></div>`);
  document.getElementById('model-test-confirm').onclick=()=>{
    closeModal();
    start();
  };
}

function testSelectedChannelModel(model){
  const view=state.modelTests;
  const channel=selectedModelTestChannel(view);
  if(modelTestsBusy(view)||!channel?.models.includes(model))return;
  const type=modelTestChoice(channel,model,view.type);
  if(!type)return;
  const cap=testCapability(channel,model);
  const start=async()=>{
    if(modelTestsBusy(view)||selectedModelTestChannel(view)!==channel)return;
    await runModelTest(view,channel,model,type);
    updatePage('models');
  };
  if(type==='image'||(cap?.testType&&!cap.autoTest)){
    const cost=type==='image'?'将生成一张图片，可能产生较高费用。':'联网搜索可能产生额外费用。';
    return confirmModelTest('确认单独测试',`使用「${channel.name}」测试 ${model}。${cost}`,start);
  }
  return start();
}

function testAllModels(){
  const view=state.modelTests;
  const channel=selectedModelTestChannel(view);
  if(modelTestsBusy(view)||!channel)return;
  const queue=autoTestModels(view,channel);
  if(!queue.length)return;
  const skipped=visibleTestModels(view,channel).length-queue.length;
  confirmModelTest('确认批量测试',
    `在「${channel.name}」按推荐协议测试 ${queue.length} 个模型，跳过 ${skipped} 个。将真实调用上游，可能产生费用。最多同时发出 ${modelTestConcurrency} 个请求，可随时停止后续测试。`,
    ()=>runModelTestBatch(view,channel,queue));
}

async function runModelTestBatch(view,channel,queue){
  if(modelTestsBusy(view)||selectedModelTestChannel(view)!==channel)return;
  const batch={total:queue.length,started:0,completed:0,stopped:false};
  view.batch=batch;
  updatePage('models');
  async function testQueuedModels(){
    while(!batch.stopped&&batch.started<queue.length){
      const model=queue[batch.started++];
      const receivedResult=await runModelTest(view,channel,model,'auto');
      batch.completed++;
      if(!receivedResult)batch.stopped=true;
      updatePartial('#model-test-stats',modelTestStats(view,channel));
    }
  }
  try{
    const workers=Array.from({length:Math.min(modelTestConcurrency,queue.length)},()=>testQueuedModels());
    await Promise.all(workers);
  }finally{
    view.batch=null;
    updatePage('models');
    if(batch.stopped)toast(`测试已停止，完成 ${batch.completed} / ${batch.total} 个`,'info');
  }
}

function stopModelTests(){
  const batch=state.modelTests.batch;
  if(batch){
    batch.stopped=true;
    updatePage('models');
  }
}

async function runModelTest(view,channel,model,type){
  let results=view.resultsByChannel.get(channel.id);
  if(!results){
    results=new Map();
    view.resultsByChannel.set(channel.id,results);
  }
  function showResult(item){
    results.set(model,item);
    if(!view.batch)return;
    const row=document.querySelector(`#model-test-rows [data-test-row="${CSS.escape(model)}"]`);
    if(!row)return;
    row.querySelector('.test-result').innerHTML=renderModelTestResult(item);
    row.querySelector('.test-time').textContent=modelTestDuration(item);
  }
  showResult({loading:true});
  if(view.batch)updatePartial('#model-test-stats',modelTestStats(view,channel));
  else updatePage('models');
  const r=await api('/model-tests/channels/'+encodeURIComponent(channel.id),{
    method:'POST',cache:'no-store',body:JSON.stringify({model,type})
  });
  const result=r?.code==='0000'?r.data:null;
  showResult(result||{type,success:false,message:r?.info||'无法读取管理台响应'});
  return !!result;
}
