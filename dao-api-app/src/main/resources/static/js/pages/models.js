const modelTestTypes={chat:'对话',responses:'Responses 对话',embeddings:'向量嵌入',rerank:'重排',image:'图片生成'};
const modelTestConcurrency=4;

function pgModels(){
  const view=state.modelTests;
  const {channelId,type,channels,loading,error,batch}=view;
  const channel=selectedModelTestChannel(view);
  const models=channel?.models||[];
  const results=view.resultsByChannel.get(channelId);
  const busy=modelTestsBusy(view);
  let rows=emptyRow(5,'暂无可测试模型',channel?'请在渠道管理中为该渠道配置模型':'请先添加渠道');
  if(loading){
    rows=emptyRow(5,'正在加载渠道模型');
  }else if(error){
    rows=emptyRow(5,'无法加载模型',error);
  }else if(models.length){
    rows=models.map(model=>{
      const result=results?.get(model);
      const duration=result?.durationMs!=null?`${esc(result.durationMs)} ms`:'—';
      const channelName=result?.channelName?esc(result.channelName):'—';
      return `<tr>
        <td style="font-weight:600;overflow-wrap:anywhere">${esc(model)}</td>
        <td>${renderModelTestResult(result)}</td>
        <td style="white-space:nowrap;font-variant-numeric:tabular-nums">${duration}</td>
        <td>${channelName}</td>
        <td><button class="btn btn-secondary btn-sm" data-model="${esc(model)}" onclick="testSelectedChannelModel(this.dataset.model)" ${busy?'disabled':''}>${I.test}测试</button></td>
      </tr>`;
    }).join('');
  }
  return `<div class="page-shell">
    <div class="page-header"><div><div class="page-title">模型测试</div><div class="page-subtitle">按渠道查看模型、连通状态和响应时间</div></div>
      <div class="page-header-actions">
        <button class="btn btn-secondary btn-sm" onclick="loadModels()" ${busy?'disabled':''}>${I.refresh}刷新</button>
        ${batch?`<button class="btn btn-secondary btn-sm" onclick="stopModelTests()" ${batch.stopped?'disabled':''}>${batch.stopped?'等待正在进行的测试结束':'停止剩余测试'}</button>`:
          `<button class="btn btn-primary btn-sm" onclick="testAllModels()" ${busy||!models.length?'disabled':''}>${I.test}测试全部</button>`}
      </div>
    </div>
    <div class="surface" style="padding:20px;margin-bottom:16px">
      <div class="grid grid-2">
        <div class="input-group"><label class="input-label" for="model-test-channel">测试渠道</label>
          <select class="input" id="model-test-channel" onchange="selectModelTestChannel(this.value)" ${busy||!channels.length?'disabled':''}>
            ${channels.map(item=>{
              const typeLabel=item.type?` · ${item.type}`:'';
              const statusLabel=item.status===1?'':'（已停用）';
              return `<option value="${esc(item.id)}" ${item.id===channelId?'selected':''}>${esc(item.name+typeLabel+statusLabel)}</option>`;
            }).join('')||'<option value="">暂无渠道</option>'}
          </select>
        </div>
        <div class="input-group"><label class="input-label" for="model-test-type">测试方式</label>
          <select class="input" id="model-test-type" onchange="state.modelTests.type=this.value" ${busy?'disabled':''}>
            ${Object.entries(modelTestTypes).map(([value,label])=>`<option value="${value}" ${value===type?'selected':''}>${label}</option>`).join('')}
          </select>
        </div>
      </div>
      <div class="input-hint">请选择与模型能力一致的方式。「测试全部」会并行测试当前渠道的模型，最多同时发出 ${modelTestConcurrency} 个请求。</div>
      ${batch?`<div class="input-hint" role="status">已完成 ${batch.completed} / ${models.length} · 测试中 ${batch.started-batch.completed}</div>`:''}
    </div>
    <div class="surface" style="overflow:hidden"><div class="table-wrap">
      <table class="table"><thead><tr><th>模型${models.length?`（${models.length}）`:''}</th><th>上次测试</th><th>响应时间</th><th>渠道</th><th>操作</th></tr></thead>
        <tbody>${rows}</tbody>
      </table>
    </div></div>
  </div>`;
}

function renderModelTestResult(result){
  if(!result)return '<span class="badge badge-slate">未测试</span>';
  if(result.loading)return '<span class="badge badge-blue" role="status">测试中</span>';
  const badge=result.success?'badge-green':'badge-red';
  const status=result.success?'通过':'未通过';
  const details=result.message||`HTTP ${result.statusCode}`;
  return `<span class="badge ${badge}" role="status">${status}</span><div class="input-hint">${esc(modelTestTypes[result.type])} · ${esc(details)}</div>`;
}

function selectedModelTestChannel(view){
  return view.channels.find(channel=>channel.id===view.channelId);
}

function modelTestsBusy(view){
  const results=view.resultsByChannel.get(view.channelId);
  return view.loading||view.batch!==null||!!results&&[...results.values()].some(result=>result.loading);
}

async function loadModels(){
  const view=state.modelTests;
  if(modelTestsBusy(view))return;
  view.loading=true;
  view.error='';
  updatePage('models');
  const r=await api('/model-tests/channels',{cache:'no-store'});
  view.loading=false;
  if(r?.code==='0000'){
    view.channels=r.data||[];
    const channel=selectedModelTestChannel(view)||view.channels.find(item=>item.status===1&&item.models.length)||view.channels[0];
    view.channelId=channel?.id||'';
  }else{
    view.channels=[];
    view.error=r?.info||'无法加载渠道模型';
  }
  updatePage('models');
}

function selectModelTestChannel(channelId){
  const view=state.modelTests;
  if(modelTestsBusy(view)||!view.channels.some(channel=>channel.id===channelId))return;
  view.channelId=channelId;
  updatePage('models');
}

async function testSelectedChannelModel(model){
  const view=state.modelTests;
  const channel=selectedModelTestChannel(view);
  if(modelTestsBusy(view)||!channel?.models.includes(model))return;
  await runModelTest(view,channel.id,model,view.type);
  updatePage('models');
}

async function testAllModels(){
  const view=state.modelTests;
  const channel=selectedModelTestChannel(view);
  if(modelTestsBusy(view)||!channel?.models.length)return;
  const {id:channelId,models}=channel;
  const type=view.type;
  const batch={started:0,completed:0,stopped:false};
  view.batch=batch;

  async function testQueuedModels(){
    while(!batch.stopped&&batch.started<models.length){
      const model=models[batch.started];
      batch.started++;
      const receivedResult=await runModelTest(view,channelId,model,type);
      batch.completed++;
      if(!receivedResult)batch.stopped=true;
      updatePage('models');
    }
  }

  try{
    const workers=Array.from({length:Math.min(modelTestConcurrency,models.length)},()=>testQueuedModels());
    await Promise.all(workers);
  }finally{
    view.batch=null;
    updatePage('models');
  }
}

function stopModelTests(){
  const batch=state.modelTests.batch;
  if(!batch)return;
  batch.stopped=true;
  updatePage('models');
}

async function runModelTest(view,channelId,model,type){
  let results=view.resultsByChannel.get(channelId);
  if(!results){
    results=new Map();
    view.resultsByChannel.set(channelId,results);
  }
  results.set(model,{loading:true});
  updatePage('models');
  const r=await api('/model-tests/channels/'+encodeURIComponent(channelId),{
    method:'POST',cache:'no-store',body:JSON.stringify({model,type})
  });
  const result=r?.code==='0000'?r.data:null;
  results.set(model,result||{type,success:false,message:r?.info||'无法读取管理台响应'});
  return !!result;
}
