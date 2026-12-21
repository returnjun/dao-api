function val(id){const el=document.getElementById(id);return el?el.value:''}
function esc(s){if(s==null)return'';return String(s).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;').replace(/'/g,'&#39;')}
function fmtDate(d,full){if(!d)return'-';try{const dt=new Date(d);if(full)return dt.toLocaleString('zh-CN');return dt.toLocaleString('zh-CN',{month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit'})}catch{return d}}
function fmtTime(d){if(!d)return'--';try{return new Date(d).toLocaleTimeString('zh-CN',{hour:'2-digit',minute:'2-digit',second:'2-digit'})}catch{return'--'}}
function fmtNum(n){if(n==null)return 0;if(n>=1e9)return(n/1e9).toFixed(1)+'B';if(n>=1e6)return(n/1e6).toFixed(1)+'M';if(n>=1e3)return(n/1e3).toFixed(1)+'K';return n}
function fmtBytes(n){if(!n)return'0 B';const u=['B','KB','MB','GB'];let i=0;while(n>=1024&&i<u.length-1){n/=1024;i++}return n.toFixed(n<10&&i>0?1:0)+' '+u[i]}
function relTime(d){if(!d)return'-';const now=Date.now();const t=new Date(d).getTime();const s=Math.floor((now-t)/1000);if(s<60)return s+'秒前';if(s<3600)return Math.floor(s/60)+'分钟前';if(s<86400)return Math.floor(s/3600)+'小时前';return Math.floor(s/86400)+'天前'}
function emptyState(title,desc,action){return`<div class="empty">${I.empty}<div class="empty-title">${esc(title)}</div><div class="empty-desc">${esc(desc||'')}</div>${action||''}</div>`}
function emptyRow(cols,title,desc){return`<tr><td colspan="${cols}">${emptyState(title,desc)}</td></tr>`}
function randomKey(){return Array.from(crypto.getRandomValues(new Uint8Array(24)),byte=>byte.toString(16).padStart(2,'0')).join('')}
function formatJSON(str){try{return JSON.stringify(JSON.parse(str),null,2)}catch(e){return str}}
const riskLevels = {info:'提示', low:'低危', medium:'中危', high:'高危', critical:'严重'};
const securityActions = {allow:'放行', warn:'告警', redact:'脱敏', block:'阻断'};

function auditBadge(value, labels, colors) {
  const key = String(value || '').toLowerCase();
  const label = Object.hasOwn(labels, key) ? labels[key] : value || '—';
  const color = Object.hasOwn(colors, key) ? colors[key] : 'slate';
  return '<span class="badge badge-' + color + '">' + esc(label) + '</span>';
}

function riskBadge(value) {
  return auditBadge(value, {...riskLevels, clean:'未发现风险', unscanned:'未扫描'},
    {clean:'green', low:'blue', medium:'amber', high:'red', critical:'red'});
}

function securityActionBadge(value) {
  return auditBadge(value, {...securityActions, audit:'仅审计', sanitize:'脱敏'},
    {allow:'green', warn:'amber', redact:'purple', sanitize:'purple', block:'red'});
}

function auditPager(page, hasNext, handler) {
  if (page === 1 && !hasNext) return '';
  return `<div class="audit-pager">
    <button class="btn btn-secondary btn-sm" onclick="${handler}(${page - 1})" ${page <= 1 ? 'disabled' : ''}>上一页</button>
    <span>第 ${page} 页</span>
    <button class="btn btn-secondary btn-sm" onclick="${handler}(${page + 1})" ${hasNext ? '' : 'disabled'}>下一页</button>
  </div>`;
}

function statusBadge(on){return on?'<span class="badge badge-green">启用</span>':'<span class="badge badge-slate">禁用</span>'}
function codeBadge(code) {
  if (code == null) return '<span class="badge badge-slate">—</span>';
  const color = code >= 200 && code < 300 ? 'green' : code >= 400 ? 'red' : 'slate';
  return '<span class="badge badge-' + color + '">' + esc(code) + '</span>';
}
function truncate(s,n){s=s||'';return s.length>n?s.substring(0,n)+'...':s}

function toast(msg,type='success'){
  const c=document.getElementById('toastContainer');
  const t=document.createElement('div');
  t.className='toast toast-'+type;
  const icon=type==='success'?'✓':type==='error'?'✕':'ℹ';
  t.innerHTML='<span style="font-weight:700">'+icon+'</span><span>'+esc(msg)+'</span>';
  c.appendChild(t);
  setTimeout(()=>{t.style.animation='slideOut .25s forwards';setTimeout(()=>t.remove(),250)},3000);
}

// Modal 弹窗
function showModal(html){
  document.getElementById('modalContent').innerHTML=html;
  document.getElementById('modalOverlay').classList.add('show');
}
function closeModal(){
  document.getElementById('modalOverlay').classList.remove('show');
  const form=document.getElementById('channel-discovery');
  if(form)form.dispatchEvent(new Event('dispose'));
  const password=document.querySelector('#modalContent #ch-key');
  if(password)password.value='';
}

// 确认删除
function confirmDel(type,name,callback){
  showModal(`<div class="modal-header"><div class="modal-title">确认删除</div></div>
  <div class="modal-body">
  <div style="font-size:14px;color:var(--muted-foreground);margin-bottom:8px">确定要删除${type} <strong style="color:var(--foreground)">${esc(name)}</strong> 吗？</div>
  <div style="font-size:12px;color:var(--muted-foreground)">此操作不可撤销。</div>
  </div>
  <div class="modal-actions"><button class="btn btn-secondary" onclick="closeModal()">取消</button><button class="btn btn-danger" onclick="confirmDelOk()">确认删除</button></div>`);
  window._delCallback=callback;
}
function confirmDelOk(){closeModal();if(window._delCallback){window._delCallback();window._delCallback=null}}

// 复制文本到剪贴板
async function copyText(text, successMessage = '已复制') {
  let copied = false;
  try {
    await navigator.clipboard.writeText(text);
    copied = true;
  } catch {
    const previousFocus = document.activeElement;
    const field = document.createElement('textarea');
    field.readOnly = true;
    field.style.cssText = 'position:fixed;top:0;left:0;opacity:0;pointer-events:none';
    field.value = text;
    try {
      document.body.appendChild(field);
      field.select();
      copied = document.execCommand('copy');
    } catch {
      copied = false;
    } finally {
      field.remove();
      previousFocus?.focus({preventScroll:true});
    }
  }
  toast(copied ? successMessage : '复制失败，请手动复制', copied ? 'success' : 'error');
}

// 退出登录
async function doLogout(){
  try {
    await endConsoleSession();
  } catch {
    toast('退出失败，请再试一次。', 'error');
  }
}
