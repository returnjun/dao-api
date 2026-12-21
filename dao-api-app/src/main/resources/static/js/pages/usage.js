const usageProtocols = {
  chat: {label:'OpenAI Chat', path:'/chat/completions'},
  responses: {label:'OpenAI Responses', path:'/responses'},
  anthropic: {label:'Anthropic Messages', path:'/messages'}
};

function pgUsage(){
  if (!state.consoleConfig) return `<div class="page-shell">
    <div class="page-header"><h1 class="page-title">接入示例</h1></div>
    <div class="surface" style="padding:24px" role="status">尚未获取网关接入配置，请稍后刷新页面。</div>
  </div>`;
  const {privateMode, gatewayBaseUrl:baseUrl} = state.consoleConfig;
  const keys=(state.data.apiKeys||[]).filter(key=>key.status===1);
  const langs=['curl','javascript','typescript','java'];
  return`<div class="page-shell">
  <div class="page-header"><div><div class="page-title">接入示例</div><div class="page-subtitle">${privateMode ? '在同一台服务器的授权容器内调用网关' : 'API 对接指南与在线测试'}</div></div></div>
  <div class="surface" style="padding:24px;margin-bottom:16px">
    <div style="display:flex;align-items:center;gap:12px;flex-wrap:wrap">
      <span style="font-weight:700;font-size:13px">${privateMode ? '容器接入地址' : 'Base URL'}</span>
      <code id="usageEndpoint" style="flex:1;background:var(--slate-l);border:1px solid var(--border);border-radius:var(--rs);padding:10px 14px;font-family:monospace;font-size:13px;color:var(--foreground);min-width:0;overflow-wrap:anywhere">${esc(baseUrl)}</code>
      <button class="btn btn-secondary btn-sm" onclick="copyText(state.consoleConfig.gatewayBaseUrl)">${I.copy}复制</button>
    </div>
  </div>
  <div class="grid grid-2" style="margin-bottom:16px">
    <div class="surface" style="padding:24px">
      ${privateMode ? `
      <div style="font-weight:700;margin-bottom:12px">私有网关</div>
      <p style="font-size:13px;line-height:1.8;margin-bottom:16px">将业务容器接入网关专用网络，通过环境变量 <code>DAOAPI_API_KEY</code> 注入独立的项目密钥。请将示例中的模型名替换为已授权模型，在容器内运行。</p>
      <button type="button" class="btn btn-secondary btn-sm" onclick="switchTab('apikeys')">${I.keys}管理密钥</button>
      <button type="button" class="btn btn-primary btn-sm" onclick="switchTab('models')">${I.test}模型测试</button>
      ` : `
      <div style="font-weight:700;margin-bottom:12px">在线测试</div>
      <div class="input-group"><label class="input-label" for="usage-key">选择 API Key</label><select class="input" id="usage-key" onchange="fillUsageModels()">${keys.map(k=>`<option value="${esc(k.id||k.keyId)}">${esc(k.name)}</option>`).join('')||'<option value="">请先启用项目密钥</option>'}</select></div>
      <div class="input-group"><label class="input-label" for="usage-model">模型</label><select class="input" id="usage-model" onchange="refreshUsageCode()"></select></div>
      <div class="input-group"><label class="input-label" for="usage-message">消息内容</label><textarea class="input" id="usage-message" rows="3">Hello!</textarea></div>
      <div style="display:flex;align-items:center;gap:12px;flex-wrap:wrap">
        <button type="button" class="btn btn-primary" id="usage-send" onclick="usageTest()">${I.send}发送测试</button>
        <button type="button" class="btn btn-secondary btn-sm" id="usage-cancel" hidden>停止接收</button>
      </div>
      <div id="usage-result" role="status" style="margin-top:14px;overflow-wrap:anywhere"></div>`}
    </div>
    <div class="surface" style="padding:24px">
      <div style="font-weight:700;margin-bottom:12px">协议与语言</div>
      <div style="font-size:12px;font-weight:600;color:var(--muted-foreground);margin-bottom:8px">协议</div>
      <div class="tab-bar" style="margin-bottom:16px;flex-wrap:wrap">
        ${Object.entries(usageProtocols).map(([id,p])=>`<button type="button" data-protocol="${id}" aria-pressed="${state.usageProtocol===id}" class="tab-item ${state.usageProtocol===id?'active':''}" onclick="switchUsageProtocol('${id}')">${p.label}</button>`).join('')}
      </div>
      <div class="input-group">
        <label class="input-label" style="display:flex;align-items:center;gap:8px"><input type="checkbox" id="usage-stream" checked onchange="refreshUsageCode()" style="accent-color:var(--primary)">流式输出 (SSE)</label>
        <div class="input-hint"><code id="usage-path">POST /v1${usageProtocols[state.usageProtocol].path}</code></div>
      </div>
      <div style="font-size:12px;font-weight:600;color:var(--muted-foreground);margin-bottom:8px">语言</div>
      <div class="usage-lang-tabs">
        ${langs.map(l=>`<button type="button" data-lang="${l}" aria-pressed="${state.usageLang===l}" class="usage-lang-tab ${state.usageLang===l?'active':''}" onclick="switchUsageLang('${l}')">${l==='curl'?'cURL':l.charAt(0).toUpperCase()+l.slice(1)}</button>`).join('')}
      </div>
    </div>
  </div>
  <div class="surface" style="padding:24px">
    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:12px"><span style="font-weight:700">代码示例</span><button class="btn btn-secondary btn-sm" onclick="copyCode()">${I.copy}复制代码</button></div>
    <div class="input-hint" style="margin-bottom:10px">示例从环境变量 DAOAPI_API_KEY 读取密钥，消息固定为 Hello!。${privateMode?'':'切换协议、模型或流式输出会更新示例。'}</div>
    <pre class="code-block"><code id="usage-code">${usageCode('YOUR_MODEL',true)}</code></pre>
  </div></div>`;
}

// 在线请求与示例使用同一个请求定义。示例不读取实际消息或密钥。
function usageRequest(protocol, model, message, stream) {
  const headers={'Content-Type':'application/json'};
  const body={model,stream};
  if(protocol==='responses') {
    body.input=message;
    body.store=false;
  } else {
    body.messages=[{role:'user',content:message}];
    if(protocol==='anthropic') {
      headers['anthropic-version']='2023-06-01';
      body.max_tokens=1024;
    } else if(stream) {
      body.stream_options={include_usage:true};
    }
  }
  return {path:usageProtocols[protocol].path, headers, body,
    auth:protocol==='anthropic'?'x-api-key':'Authorization',
    prefix:protocol==='anthropic'?'':'Bearer '};
}

function usageCode(model, stream) {
  const {usageLang:lang,usageProtocol:protocol}=state;
  const {path,headers,body,auth,prefix}=usageRequest(protocol,model,'Hello!',stream);
  const url=state.consoleConfig.gatewayBaseUrl+path;
  // HTML 转义和各语言的字符串转义分开，模型 ID 可由上游目录提供。
  const str=value=>`<span class="str">${esc(JSON.stringify(value))}</span>`;
  const title=`<span class="com">${lang==='curl'?'#':'//'} ${usageProtocols[protocol].label} · ${stream?'SSE':'JSON'}</span>`;
  const json=JSON.stringify(body);
  if(lang==='curl') {
    const literal=json.replaceAll("'", "'\"'\"'");
    return `${title}
<span class="kw">curl</span>${stream?' -N':''} -X POST ${str(url)} \\
  ${Object.entries(headers).map(([k,v])=>'-H '+str(k+': '+v)).join(' \\\n  ')} \\
  -H ${str(auth+': '+prefix+'$DAOAPI_API_KEY')} \\
  -d <span class="str">'${esc(literal)}'</span>`;
  }
  const authPrefix=prefix?str(prefix)+' + ':'';
  if(lang==='java') return `${title}
<span class="kw">import</span> java.net.URI;
<span class="kw">import</span> java.net.http.*;

class Example {
  public static void main(String[] args) throws Exception {
    var request = HttpRequest.newBuilder(URI.create(${str(url)}))
        ${Object.entries(headers).map(([k,v])=>`.header(${str(k)}, ${str(v)})`).join('\n        ')}
        .header(${str(auth)}, ${authPrefix}System.getenv("DAOAPI_API_KEY"))
        .POST(HttpRequest.BodyPublishers.ofString(${str(json)}))
        .build();
    var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofInputStream());
    try (var body = response.body()) {
      body.transferTo(System.out);
    }
  }
}`;
  return `${title}
<span class="kw">const</span> key = process.env.DAOAPI_API_KEY;
if (!key) throw new Error("Missing DAOAPI_API_KEY");
<span class="kw">const</span> res${lang==='typescript'?': Response':''} = <span class="kw">await</span> fetch(${str(url)}, {
  method: "POST", redirect: "error",
  headers: {
    ${Object.entries(headers).map(([k,v])=>`${str(k)}: ${str(v)},`).join('\n    ')}
    ${str(auth)}: ${authPrefix}key
  },
  body: JSON.stringify(${esc(json)})
});
if (!res.ok || !res.body) throw new Error("HTTP " + res.status);
${stream?`const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
while (true) {
  const {value, done} = await reader.read();
  if (done) break;
  process.stdout.write(value);
}`:'console.log(await res.json());'}`;
}

function refreshUsageCode() {
  const stream=document.getElementById('usage-stream');
  if(!stream)return;
  document.getElementById('usage-path').textContent='POST /v1'+usageProtocols[state.usageProtocol].path;
  document.getElementById('usage-code').innerHTML=usageCode(val('usage-model')||'YOUR_MODEL',stream.checked);
  for(const tab of document.querySelectorAll('[data-page="usage"] [aria-pressed]')) {
    const selected=tab.dataset.protocol===state.usageProtocol || tab.dataset.lang===state.usageLang;
    tab.setAttribute('aria-pressed',String(selected));
    tab.classList.toggle('active',selected);
  }
}

function switchUsageProtocol(p){state.usageProtocol=p;refreshUsageCode()}
function switchUsageLang(l){state.usageLang=l;refreshUsageCode()}

async function loadUsageData() {
  if(state.consoleConfig?.privateMode===false) {
    await Promise.all([loadApiKeys(),loadChannels()]);
  }
  updatePage('usage');
  fillUsageModels();
}

function fillUsageModels() {
  const sel=document.getElementById('usage-model');
  if(!sel)return;
  const key=findGatewayKey(val('usage-key'));
  const channels=state.data.channels.filter(c=>c.status===1 &&
    (!key?.allowedChannels?.length||key.allowedChannels.includes(c.id)));
  const names=new Set();
  for(const c of channels) {
    for(const name of [...(c.models||[]),...Object.keys(c.modelMapping||{})])names.add(name);
  }
  const models=key?.allowedModels?.length
    ? key.allowedModels.filter(name=>names.has(name)||channels.some(c=>!c.models?.length))
    : [...names];
  const old=sel.value;
  sel.replaceChildren(...models.map(name=>new Option(name,name)));
  if(!models.length)sel.add(new Option('暂无可用模型',''));
  if(models.includes(old))sel.value=old;
  refreshUsageCode();
}

function copyCode(){return copyText(document.getElementById('usage-code').textContent)}

class UsageTestError extends Error {}

// 仅显示协议错误标识，不回显可能包含敏感信息的上游错误原文。
function usageError(data, fallback) {
  const error=data?.error || data?.response?.error || data;
  const labels=[error?.code || error?.type,error?.param].filter(v=>
    typeof v==='string' && /^[\w.\[\]-]{1,96}$/.test(v) && !/sk-/i.test(v));
  return new UsageTestError([fallback,...labels].join(' · '));
}

function usageJsonResult(data, protocol, write) {
  if(data.error || data.type==='error' || data.status==='failed')throw usageError(data,'请求失败');
  const choice=data.choices?.[0];
  if(protocol==='chat' && choice?.message) {
    write(choice.message.content);
  } else if(protocol==='anthropic' && data.type==='message' && Array.isArray(data.content)) {
    for(const block of data.content)if(block.type==='text')write(block.text);
  } else if(protocol==='responses' && Array.isArray(data.output)) {
    for(const item of data.output)for(const block of item.content||[])if(block.type==='output_text')write(block.text);
  } else throw new UsageTestError('响应格式与所选协议不符');
  return {usage:data.usage,reason:choice?.finish_reason || data.stop_reason || data.status};
}

async function usageStreamResult(response, protocol, write) {
  if(!response.body || !response.headers.get('content-type')?.includes('text/event-stream'))
    throw new UsageTestError('未收到 SSE 事件流');
  let buffer='',finished=false,started=false,reason;
  const usage={};
  function accept(frame) {
    const lines=frame.split(/\r?\n/);
    const event=lines.find(s=>s.startsWith('event:'))?.slice(6).trim();
    const raw=lines.filter(s=>s.startsWith('data:')).map(s=>s.slice(5).trimStart()).join('\n');
    if(!raw)return;
    if(raw==='[DONE]' && protocol==='chat') {
      finished=started;
      return;
    }
    const data=JSON.parse(raw);
    const type=data.type || event;
    if(event==='error' || data.error || type==='error' || type==='response.failed')throw usageError(data,'流式请求失败');
    if(protocol==='chat') {
      const choice=data.choices?.[0];
      if(choice)started=true;
      write(choice?.delta?.content);
      if(choice?.finish_reason)reason=choice.finish_reason;
      Object.assign(usage,data.usage);
    } else if(protocol==='anthropic') {
      if(type==='message_start') {
        started=true;
        Object.assign(usage,data.message?.usage);
      }
      if(type==='content_block_start' && data.content_block?.type==='text')write(data.content_block.text);
      if(type==='content_block_delta' && data.delta?.type==='text_delta')write(data.delta.text);
      if(type==='message_delta') {
        reason=data.delta?.stop_reason;
        Object.assign(usage,data.usage);
      }
      if(type==='message_stop')finished=started;
    } else {
      if(type==='response.output_text.delta')write(data.delta);
      if(type==='response.completed' || type==='response.incomplete') {
        reason=data.response?.status || type.slice(9);
        Object.assign(usage,data.response?.usage);
        finished=true;
      }
    }
  }

  // 按 SSE 空行切帧；单次网络读取可能只有部分 UTF-8 字符，或包含多个事件。
  const reader=response.body.pipeThrough(new TextDecoderStream()).getReader();
  try {
    while(true) {
      const {done,value}=await reader.read();
      if(done)break;
      const frames=(buffer+value).split(/\r?\n\r?\n/);
      buffer=frames.pop();
      for(const frame of frames)accept(frame);
    }
  } finally {
    await reader.cancel().catch(()=>{});
  }
  if(!finished || buffer.trim())throw new UsageTestError('事件流提前结束，未收到完整的终止事件');
  return {usage,reason};
}

function usageSummary({usage,reason}) {
  const input=usage?.prompt_tokens ?? (Number.isFinite(usage?.input_tokens)
    ? usage.input_tokens+(usage.cache_read_input_tokens||0)+(usage.cache_creation_input_tokens||0) : null);
  const output=usage?.completion_tokens ?? usage?.output_tokens;
  const total=usage?.total_tokens ?? (Number.isFinite(input)&&Number.isFinite(output)?input+output:null);
  const status=['length','max_tokens','incomplete'].includes(reason)?'输出截断'
    : ['tool_use','tool_calls'].includes(reason)?'等待工具结果'
    : ['content_filter','refusal'].includes(reason)?'输出受限':'已完成';
  return status+' · '+(Number.isFinite(total)?total+' Token':'未报告用量');
}

async function usageTest() {
  if(state.consoleConfig?.privateMode!==false)return;
  const keyId=val('usage-key'),model=val('usage-model'),message=val('usage-message');
  if(!keyId)return toast('请先选择 API Key','error');
  if(!model)return toast('请先选择模型','error');
  if(!message.trim())return toast('请填写消息内容','error');
  const protocol=state.usageProtocol,stream=document.getElementById('usage-stream').checked;
  const {path,headers,auth,prefix,body}=usageRequest(protocol,model,message,stream);
  const result=document.getElementById('usage-result');
  const send=document.getElementById('usage-send'),cancel=document.getElementById('usage-cancel');
  if(send.disabled)return;
  const controller=new AbortController();
  cancel.hidden=false;
  cancel.onclick=()=>controller.abort();
  send.disabled=true;
  result.innerHTML=`<div class="input-label">${esc(usageProtocols[protocol].label)} · ${stream?'流式':'同步'} · ${esc(model)}</div>
    <div style="white-space:pre-wrap;max-height:320px;overflow:auto"></div><div class="input-hint">等待响应…</div>`;
  const output=result.children[1],status=result.lastElementChild;
  function write(text) {
    if(typeof text==='string' && text) {
      output.append(text);
      output.scrollTop=output.scrollHeight;
      status.textContent='接收中…';
    }
  }
  const start=performance.now();
  let trace='';
  try {
    const key=await readGatewayKey(keyId);
    if(!key)throw new UsageTestError('读取项目密钥失败');
    if(!result.isConnected)return;
    const res=await fetch('/v1'+path,{
      method:'POST',cache:'no-store',mode:'same-origin',redirect:'error',signal:controller.signal,
      headers:{...headers,[auth]:prefix+key},body:JSON.stringify(body)
    });
    const id=res.headers.get('X-Trace-Id');
    if(/^[a-f0-9-]{16,64}$/i.test(id))trace=' · Trace ID '+id;
    if(!res.ok)throw usageError(await res.json().catch(()=>null),'HTTP '+res.status);
    const stats=stream?await usageStreamResult(res,protocol,write):usageJsonResult(await res.json(),protocol,write);
    status.textContent=usageSummary(stats)+(output.hasChildNodes()?'':' · 无文本内容');
  } catch(error) {
    status.style.color='var(--red)';
    status.textContent=controller.signal.aborted?'已停止接收'
      :error instanceof UsageTestError?error.message
      :error instanceof SyntaxError?'响应无法解析':'连接异常，请检查网关请求日志';
  } finally {
    status.textContent+=' · '+Math.round(performance.now()-start)+' ms'+trace;
    send.disabled=false;
    cancel.onclick=null;
    cancel.hidden=true;
  }
}
