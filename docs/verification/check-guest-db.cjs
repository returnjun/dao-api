const assert = require('node:assert/strict');
const {execFileSync} = require('node:child_process');

// 在运行网关的本机以只读 SQL 独立计算目录。mysql 使用本地登录配置或 MYSQL_PWD。
const base = new URL(process.env.DAOAPI_VERIFY_URL || 'http://127.0.0.1:8899');
if (!['127.0.0.1', 'localhost', '[::1]'].includes(base.hostname)) throw new Error('请使用本机验证实例');

function readRows(sql) {
  const args = ['--host=127.0.0.1', '--user=' + (process.env.MYSQL_USER || 'root'),
    '--database=' + (process.env.MYSQL_DATABASE || 'daoapi'), '--batch', '--raw',
    '--skip-column-names', '--default-character-set=utf8mb4'];
  const result = execFileSync(process.env.MYSQL_BIN || 'mysql', args, {input: sql, encoding:'utf8'}).trim();
  return result ? result.split(/\r?\n/).map(line => JSON.parse(line)) : [];
}

async function check() {
  const channels = readRows(`SELECT JSON_OBJECT('models', CAST(models AS JSON), 'aliases', JSON_KEYS(model_mapping))
    FROM channels WHERE status = 1`);
  const names = new Set(channels.flatMap(c => [...(c.models || []), ...(c.aliases || [])])
    .filter(name => typeof name === 'string' && name.trim()));
  const history = readRows(`SELECT JSON_OBJECT('model', r.model, 'testedAt', r.created_at,
    'durationMs', r.duration_ms, 'status', r.status_code) FROM request_logs r
    WHERE r.mode = 'model_test' AND EXISTS (
      SELECT 1 FROM channels c WHERE c.id = r.channel_id AND c.status = 1)
    ORDER BY r.seq DESC`);
  const latest = new Map();
  for (const row of history) {
    if (names.has(row.model) && !latest.has(row.model)) {
      latest.set(row.model, {testedAt:row.testedAt, durationMs:row.durationMs,
        successful:row.status == null ? null : row.status >= 200 && row.status < 300});
    }
  }

  const login = await fetch(new URL('/api/v1/auth/guest', base), {method:'POST', redirect:'error'});
  assert.equal((await login.json()).data.role, 'guest');
  const cookie = login.headers.get('set-cookie').split(';')[0];
  try {
    const response = await fetch(new URL('/api/v1/guest/models', base), {headers:{cookie}, redirect:'error'});
    assert.equal(response.status, 200);
    const {data:catalog} = await response.json();
    const order = [...latest.keys(), ...[...names].filter(name => !latest.has(name)).sort()];
    assert.deepEqual(catalog.map(entry => entry.model), order);
    for (const row of catalog) assert.deepEqual(row.lastTest, latest.get(row.model) || null, row.model);
    const summary = {
      enabledChannels:channels.length, comparedModels:names.size, matchingHistoricalTests:history.length,
      latestSuccess:catalog.filter(m => m.lastTest?.successful === true).length,
      latestFailure:catalog.filter(m => m.lastTest?.successful === false).length,
      untested:catalog.filter(m => m.lastTest === null).length,
      latest:catalog.find(m => m.lastTest) || null,
      successExample:catalog.find(m => m.lastTest?.successful === true) || null,
      failureExample:catalog.find(m => m.lastTest?.successful === false) || null
    };
    console.log(JSON.stringify(summary, null, 2));
  } finally {
    const logout = await fetch(new URL('/api/v1/logout', base), {method:'POST', headers:{cookie}, redirect:'error'});
    assert.ok(logout.ok);
  }
}
check().catch(error => {console.error(error.message); process.exitCode = 1;});
