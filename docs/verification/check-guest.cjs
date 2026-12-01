const assert = require('node:assert/strict');

const origin = new URL(process.env.DAOAPI_VERIFY_URL || 'http://127.0.0.1:8899');
if (!['127.0.0.1', 'localhost', '[::1]'].includes(origin.hostname)) {
  throw new Error('请使用本机验证实例');
}
const checks = [];
async function request(method, path, status, cookie, body) {
  const headers = {'Content-Type':'application/json'};
  if (cookie) headers.Cookie = cookie;
  const response = await fetch(new URL(path, origin), {
    method, headers, redirect:'manual', body:body === undefined ? undefined : JSON.stringify(body)
  });
  assert.equal(response.status, status, method + ' ' + path);
  checks.push({method, path, status});
  return response;
}
async function guest(cookie) {
  const res = await request('POST', '/api/v1/auth/guest', 200, cookie);
  assert.equal((await res.json()).data.role, 'guest');
  const header = res.headers.get('set-cookie');
  assert.ok(header && header.includes('HttpOnly'));
  return header.split(';')[0];
}
async function run() {
  const loginPage = await (await request('GET', '/login.html', 200)).text();
  assert.match(loginPage, /以游客身份查看/);
  assert.doesNotMatch(loginPage, /<input\b[^>]*type="password"[^>]*value=|默认密码/);
  await request('GET', '/api/v1/guest/models', 401);
  assert.equal((await request('GET', '/guest.html', 302)).headers.get('location').split('/').pop(), 'login.html');
  const visitor = await guest();
  const identity = await (await request('GET', '/api/v1/auth/check', 200, visitor)).json();
  assert.equal(identity.data.role, 'guest');
  const home = await request('GET', '/', 302, visitor);
  assert.ok(home.headers.get('location').endsWith('/guest.html'));
  assert.ok((await request('GET','/index.html',302,visitor)).headers.get('location').endsWith('/guest.html'));
  const page = await request('GET', '/guest.html', 200, visitor);
  assert.match(await page.text(), /模型目录/);
  const res = await request('GET', '/api/v1/guest/models', 200, visitor);
  assert.equal(res.headers.get('cache-control'), 'no-store');
  const catalog = (await res.json()).data;
  const publicModels = (await (await request('GET', '/v1/models', 200)).json()).data.map(m => m.id);
  assert.deepEqual(catalog.map(m => m.model).sort(), publicModels.sort());
  for (const item of catalog) {
    assert.deepEqual(Object.keys(item).sort(), ['lastTest','model']);
    if (item.lastTest === null) continue;
    assert.deepEqual(Object.keys(item.lastTest).sort(), ['durationMs','successful','testedAt']);
    assert.ok(item.lastTest.durationMs === null || Number.isFinite(item.lastTest.durationMs));
  }
  for (const path of ['/api/v1/api-keys','/api/v1/channels','/api/v1/channels/export','/api/v1/logs',
                      '/api/v1/dashboard','/api/v1/security/rules/builtin','/api/v1/model-tests',
                      '/api/v1/model-tests/channels','/api/v1/prompt-templates','/api/v1/semantic-cache',
                      '/v1/models/accessible']) {
    const denial = await (await request('GET', path, 403, visitor)).json();
    assert.equal(denial.data, null);
  }
  // 使用空请求验证操作入口的权限，避免触发有效配置写入或模型推理。
  for (const [method, path] of [['PUT','/api/v1/api-keys'], ['POST','/api/v1/model-tests'],
                               ['POST','/api/v1/channels'], ['POST','/v1/chat/completions'],
                               ['POST','/v1/models/test']]) {
    await request(method, path, 403, visitor);
  }
  await request('GET', '/v1/models/accessible', 401);
  await request('POST', '/api/v1/logout', 200, visitor);
  await request('GET', '/api/v1/guest/models', 401, visitor);
  if (process.env.DAOAPI_ADMIN_PASSWORD) {
    const firstGuest = await guest();
    const login = await request('POST', '/api/v1/login', 200, firstGuest, {
      username:process.env.DAOAPI_ADMIN_USERNAME || 'admin', password:process.env.DAOAPI_ADMIN_PASSWORD
    });
    assert.equal((await login.json()).data.role, 'admin');
    const admin = login.headers.get('set-cookie').split(';')[0];
    assert.notEqual(admin, firstGuest);
    await request('GET','/api/v1/guest/models',401,firstGuest);
    const overview = await (await request('GET','/api/v1/dashboard',200,admin)).json();
    assert.equal(overview.code, '0000');
    const downgraded = await guest(admin);
    assert.notEqual(downgraded, admin);
    await request('GET','/api/v1/dashboard',401,admin);
    await request('GET','/api/v1/api-keys',403,downgraded);
    await request('POST','/api/v1/logout',200,downgraded);
  }
  console.log(JSON.stringify({checks, modelCount:catalog.length,
    tested:catalog.filter(row => row.lastTest).length, latest:catalog.find(row => row.lastTest) || null}, null, 2));
}
run().catch(error => { console.error(error.message); process.exitCode = 1; });
