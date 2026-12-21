async function api(path,opts={}){
  try{
    const r=await fetch('/api/v1'+path,{headers:{'Content-Type':'application/json'},...opts});
    if(!r.ok){
      let msg='请求失败 ('+r.status+')';
      try{const j=await r.json();msg=j.info||j.error?.message||msg}catch(e){}
      return{code:'ERR',info:msg};
    }
    return await r.json();
  }catch(e){
    return{code:'ERR',info:'网络错误：'+e.message};
  }
}

// 只在服务端明确声明开发模式后使用本机地址。管理端与业务容器可能在不同端口。
async function loadConsoleConfig() {
  const response = await api('/console/config', {cache:'no-store', signal:globalThis.AbortSignal?.timeout?.(6000)});
  const config = response?.data;
  if (response?.code !== '0000' || typeof config?.privateMode !== 'boolean') return null;
  if (!config.privateMode) {
    return {privateMode:false, guestEnabled:config.guestEnabled === true, gatewayBaseUrl:location.origin + '/v1'};
  }
  try {
    const url = new URL(config.gatewayBaseUrl);
    if (!['http:', 'https:'].includes(url.protocol) || !/^[\w.:[\]-]+$/.test(url.hostname)
        || url.username || url.password || url.search || url.hash
        || !/^\/(?:[\w.-]+\/)*v1\/?$/.test(url.pathname)) return null;
    return {privateMode:true, guestEnabled:false, gatewayBaseUrl:url.origin + url.pathname.replace(/\/$/, '')};
  } catch {
    return null;
  }
}
