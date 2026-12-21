// Live opt-in check. Calls the configured DaoApi instance and incurs real upstream usage.
// Node 20+. Only the single, local, deterministic fingerprint function may be invoked.
'use strict';
const { createHash, randomBytes } = require('node:crypto');
const base = new URL(process.env.DAOAPI_BASE_URL || 'http://127.0.0.1:8899/v1');
const key = process.env.DAOAPI_API_KEY;
const model = 'gpt-6-luna';
const fn = {
  name: 'fingerprint',
  description: 'Return the first 16 hexadecimal digits of the SHA-256 hash of the exact input.',
  strict: true,
  parameters: {
    type: 'object', properties: {text: {type: 'string'}},
    required: ['text'], additionalProperties: false
  }
};

function check(ok, description) {
  if (!ok) throw new Error(description);
}

function execute(name, args, nonce) {
  check(name === fn.name, 'Unexpected tool');
  const input = JSON.parse(args);
  check(input?.text === nonce && Object.keys(input).length === 1, 'Unexpected arguments');
  return createHash('sha256').update(input.text, 'utf8').digest('hex').slice(0, 16);
}

async function stream(path, body, handle) {
  const response = await fetch(base.origin + '/v1/' + path, {
    method: 'POST', redirect: 'error', signal: AbortSignal.timeout(120000),
    headers: {'Content-Type': 'application/json', Authorization: 'Bearer ' + key},
    body: JSON.stringify({model, stream: true, ...body})
  });
  const trace = response.headers.get('x-trace-id');
  const summary = {path, trace, http: response.status, frames: 0, textDeltas: 0, toolDeltas: 0};
  if (!response.ok) {
    const {error} = await response.json().catch(() => ({}));
    console.error({...summary, code: error?.code, param: error?.param});
    throw new Error('Gateway rejected request');
  }
  check(response.headers.get('content-type')?.includes('text/event-stream'), 'Expected SSE');
  let pending = '', done = false, result;
  for await (const part of response.body.pipeThrough(new TextDecoderStream())) {
    pending += part;
    const frames = pending.split(/\r?\n\r?\n/);
    pending = frames.pop();
    for (const frame of frames) {
      const lines = frame.split(/\r?\n/);
      const data = lines.filter(line => line.startsWith('data:')).map(line => line.slice(5).trimStart()).join('\n');
      if (!data) continue;
      if (data === '[DONE]') { done = true; continue; }
      const event = JSON.parse(data);
      check(!event.error && !['error', 'response.failed', 'response.incomplete'].includes(event.type), 'Stream failed');
      if (path === 'responses') {
        check(lines.some(line => line.trim() === 'event: ' + event.type), 'Missing named event');
        if (event.type === 'response.completed') result = event.response;
      }
      summary.frames++;
      const usage = event.usage || event.response?.usage;
      if (usage) summary.tokens = usage.total_tokens;
      handle(event, summary);
    }
  }
  const complete = path === 'responses' ? result?.status === 'completed' : done;
  console.log(JSON.stringify({...summary, complete: Boolean(complete)}));
  check(!pending.trim() && complete && summary.tokens > 0, 'Missing terminal frame or usage');
  return result;
}

function instruction(nonce) {
  return 'Call fingerprint exactly once with text "' + nonce +
    '". After receiving the tool result, reply with only the 16-character fingerprint, without markup.';
}

async function chat() {
  const nonce = randomBytes(8).toString('hex');
  const messages = [{role: 'user', content: instruction(nonce)}];
  // Deliberately use the workbench's legacy options to exercise gateway compatibility.
  const body = {messages, max_tokens: 384, temperature: 0, stream_options: {include_usage: true},
    tools: [{type: 'function', function: fn}], parallel_tool_calls: false};
  const call = {id: '', type: 'function', function: {name: '', arguments: ''}};
  let finish, output = '';
  await stream('chat/completions', {...body, tool_choice: {type: 'function', function: {name: fn.name}}}, (event, stats) => {
    const choice = event.choices[0];
    if (choice?.finish_reason) finish = choice.finish_reason;
    for (const delta of choice?.delta?.tool_calls || []) {
      check(delta.index === 0, 'Unexpected additional call');
      call.id += delta.id || '';
      call.function.name += delta.function?.name || '';
      call.function.arguments += delta.function?.arguments || '';
      stats.toolDeltas++;
    }
  });
  check(call.id && finish === 'tool_calls', 'Expected complete Chat tool call');
  const digest = execute(call.function.name, call.function.arguments, nonce);
  messages.push({role: 'assistant', tool_calls: [call]}, {role: 'tool', tool_call_id: call.id, content: digest});
  await stream('chat/completions', {...body, tool_choice: 'none'}, (event, stats) => {
    const choice = event.choices[0];
    if (choice?.finish_reason) finish = choice.finish_reason;
    if (choice?.delta?.content) { output += choice.delta.content; stats.textDeltas++; }
  });
  check(finish === 'stop' && output.trim() === digest, 'Chat result mismatch');
  console.log('Chat tool -> local SHA-256 -> streamed result verified');
}

async function responses() {
  const nonce = randomBytes(8).toString('hex');
  const input = [{role: 'user', content: instruction(nonce)}];
  const body = {input, store: false, max_output_tokens: 384, reasoning: {effort: 'none'},
    tools: [{type: 'function', ...fn}], parallel_tool_calls: false};
  let args = '', output = '';
  const first = await stream('responses', {...body, tool_choice: {type: 'function', name: fn.name}}, (event, stats) => {
    if (event.type === 'response.function_call_arguments.delta') { args += event.delta; stats.toolDeltas++; }
  });
  const calls = first.output.filter(item => item.type === 'function_call');
  const call = calls[0];
  check(calls.length === 1 && call.call_id && args && args === call.arguments, 'Incomplete Responses tool call');
  const digest = execute(call.name, args, nonce);
  input.push(...first.output, {type: 'function_call_output', call_id: call.call_id, output: digest});
  await stream('responses', {...body, tool_choice: 'none'}, (event, stats) => {
    if (event.type === 'response.output_text.delta') { output += event.delta; stats.textDeltas++; }
  });
  check(output.trim() === digest, 'Responses result mismatch');
  console.log('Responses tool -> local SHA-256 -> streamed result verified');
}

async function main() {
  check(key && !base.username && !base.password && !base.search && !base.hash &&
    /^\/v1\/?$/.test(base.pathname) && (base.protocol === 'https:' ||
    (base.protocol === 'http:' && ['localhost', '127.0.0.1', '[::1]'].includes(base.hostname))),
    'Set DAOAPI_API_KEY and a trusted HTTPS or loopback DAOAPI_BASE_URL ending in /v1');
  const mode = process.argv[2] || 'both';
  check(['chat', 'responses', 'both'].includes(mode), 'Use chat, responses or both');
  if (mode !== 'responses') await chat();
  if (mode !== 'chat') await responses();
}

main().catch(error => {
  console.error(error instanceof SyntaxError ? 'Invalid JSON received' : error.message);
  process.exitCode = 1;
});
