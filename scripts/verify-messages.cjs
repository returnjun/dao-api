// Live test with the official Anthropic SDK. Sends three real, billable requests per model.
'use strict';
const {Anthropic} = require('@anthropic-ai/sdk');
const {randomBytes, createHash} = require('node:crypto');
const url = new URL(process.env.DAOAPI_BASE_URL || 'http://127.0.0.1:8899/v1');
const key = process.env.DAOAPI_API_KEY;
function check(valid, message) {
  if (!valid) throw new Error('Check failed: ' + message);
}

async function main() {
  check(key && !url.username && !url.password && !url.search && !url.hash &&
    ['/', '/v1', '/v1/'].includes(url.pathname) && (url.protocol === 'https:' ||
    (url.protocol === 'http:' && ['127.0.0.1', 'localhost', '[::1]'].includes(url.hostname))), 'gateway configuration');
  const model = process.argv[2] || 'deepseek-flash';
  const client = new Anthropic({apiKey: key, authToken: null, baseURL: url.origin, maxRetries: 0, timeout: 90000,
    fetch: (input, init) => fetch(input, {...init, redirect: 'error'})});
  const common = {model, max_tokens: 384, thinking: {type: 'disabled'}};
  const plain = await client.messages.create({...common, messages: [{role: 'user', content: 'Say only OK.'}]});
  check(plain.type === 'message' && plain.role === 'assistant' && plain.content.some(b =>
    b.type === 'text' && b.text.includes('OK')) && plain.stop_reason === 'end_turn', 'non-streaming message');
  console.log(JSON.stringify({model, stream: false, stop: plain.stop_reason, usage: plain.usage.output_tokens}));
  const nonce = randomBytes(8).toString('hex');
  const messages = [{role: 'user', content: 'Call fingerprint exactly once with text "' + nonce +
    '". After the result reply with only the 16-character digest, without markup.'}];
  const tools = [{name: 'fingerprint', description: 'Compute first 16 hexadecimal characters of SHA-256.',
    input_schema: {type: 'object', properties: {text: {type: 'string'}}, required: ['text'], additionalProperties: false}}];

  async function generate(choice) {
    const stream = client.messages.stream({...common, tools, messages, tool_choice: choice});
    const events = [];
    let json = '', text = '', blocks = 0, open = false, deltas = 0;
    for await (const event of stream) {
      events.push(event.type);
      if (event.type === 'content_block_start') {
        check(!open && event.index === blocks, 'block start');
        open = true;
      } else if (event.type === 'content_block_delta') {
        check(open && event.index === blocks, 'block delta');
        if (event.delta.type === 'input_json_delta') json += event.delta.partial_json;
        if (event.delta.type === 'text_delta') text += event.delta.text;
        deltas++;
      } else if (event.type === 'content_block_stop') {
        check(open && event.index === blocks, 'block end');
        open = false;
        blocks++;
      }
    }
    const result = await stream.finalMessage();
    check(!open && blocks && deltas && events[0] === 'message_start' && events.at(-1) === 'message_stop'
      && events.filter(e => e === 'message_delta').length === 1, 'complete events');
    check(result.usage.output_tokens > 0, 'usage');
    console.log(JSON.stringify({model, stream: true, frames: events.length, blocks, deltas, stop: result.stop_reason,
      input: result.usage.input_tokens, output: result.usage.output_tokens, cached: result.usage.cache_read_input_tokens}));
    return {result, json, text};
  }

  const first = await generate({type: 'tool', name: 'fingerprint'});
  const calls = first.result.content.filter(b => b.type === 'tool_use');
  const call = calls[0];
  check(first.result.stop_reason === 'tool_use' && calls.length === 1 && call.id && call.name === 'fingerprint'
    && call.input?.text === nonce && Object.keys(call.input).length === 1 && JSON.parse(first.json).text === nonce, 'tool arguments');
  const digest = createHash('sha256').update(call.input.text).digest('hex').slice(0, 16);
  messages.push({role: 'assistant', content: first.result.content},
    {role: 'user', content: [{type: 'tool_result', tool_use_id: call.id, content: digest}]});
  const second = await generate({type: 'auto'});
  check(second.result.stop_reason === 'end_turn' && second.text.trim() === digest, 'tool output');
  console.log('Verified synchronous text, streamed tool invocation and streamed result.');
}

main().catch(error => {
  console.error(error.message?.startsWith('Check failed:') ? error.message :
    {status: error.status, type: error.error?.error?.type, category: error.name, request: error.request_id});
  process.exitCode = 1;
});
