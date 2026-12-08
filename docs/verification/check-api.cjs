const fs = require('fs');
const {join} = require('node:path');
const base = new URL(process.env.DAOAPI_VERIFY_URL || 'http://127.0.0.1:8899');
const reportDir = process.env.DAOAPI_VERIFY_OUTPUT || 'docs/verification';
if (!['127.0.0.1', 'localhost', '[::1]'].includes(base.hostname)) throw new Error('请使用本机验证实例');
async function main() {
  const password = process.env.DAOAPI_ADMIN_PASSWORD;
  if (!password) throw new Error('请设置 DAOAPI_ADMIN_PASSWORD 后验证管理员接口');
  const login = await fetch(new URL('/api/v1/login', base), {
    method: 'POST', redirect: 'error', headers: {'Content-Type': 'application/json'},
    body: JSON.stringify({username: process.env.DAOAPI_ADMIN_USERNAME || 'admin', password})
  });
  if (!login.ok || (await login.json()).data?.role !== 'admin') throw new Error('管理员验证未通过');
  const cookie = login.headers.get('set-cookie').split(';')[0];
  const results = [];
  for (const [path, policy] of [
    ['/index.html', 'no-store'], ['/js/pages/apikeys.js', 'no-cache'], ['/css/pages.css', 'no-cache']
  ]) {
    const url = new URL(path, base);
    const r = await fetch(url, {headers:{cookie}, redirect:'manual'});
    const cacheControl = r.headers.get('cache-control');
    results.push({path, status:r.status, expected:200, cacheControl, passed:r.status===200 && cacheControl===policy});
    if (policy !== 'no-cache') continue;
    const modified = Date.parse(r.headers.get('last-modified'));
    if (!Number.isFinite(modified)) throw new Error(path + ' 缺少可用的 Last-Modified');
    for (const [version, time, expected] of [['older', modified - 1000, 200], ['unchanged', modified, 304]]) {
      const headers = {'If-Modified-Since': new Date(time).toUTCString()};
      const asset = await fetch(url, {headers, redirect:'manual'});
      results.push({path:path+' ('+version+')', status:asset.status, expected,
        passed:asset.status===expected && asset.headers.get('cache-control')===policy});
    }
  }
  for (const [path, expected] of [
    ['/api/v1/dashboard',200],['/api/v1/channels',200],['/api/v1/api-keys',200],['/api/v1/logs',200],['/api/v1/security/rules/builtin',200],
    ['/api/v1/agents',404],['/api/v1/kb',404],['/api/v1/wiki/projects',404],['/mcp',404],
    ['/js/pages/agents.js',404],['/js/pages/knowledge.js',404],['/js/pages/wiki.js',404],['/favicon.svg',200],['/unknown-route',404]
  ]) {
    const r = await fetch(new URL(path, base), {headers:{cookie}});
    results.push({path,status:r.status,expected,passed:r.status===expected});
    if (path==='/api/v1/dashboard') fs.writeFileSync(join(reportDir,'dashboard-response.json'),JSON.stringify(await r.json(),null,2));
  }
  const unauthorized = await fetch(new URL('/api/v1/dashboard', base));
  results.push({path:'dashboard without login',status:unauthorized.status,expected:401,passed:unauthorized.status===401});
  const logout = await fetch(new URL('/api/v1/logout', base), {method:'POST', headers:{cookie}});
  if (!logout.ok) throw new Error('退出管理员验证会话失败');
  fs.writeFileSync(join(reportDir,'api-checks.json'),JSON.stringify(results,null,2));
  console.table(results);
  if (results.some(r=>!r.passed)) process.exitCode=1;
}
main().catch(e=>{console.error(e.message);process.exitCode=1;});

