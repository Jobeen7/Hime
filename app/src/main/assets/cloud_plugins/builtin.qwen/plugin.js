// Built-in cloud voice plugin: DashScope realtime speech recognition
// (Paraformer) over WebSocket. Auth goes through the host auth-header
// bridge (Authorization: Bearer <api_key>); the script only names the
// field, never sees the key. Audio is sent as raw PCM frames after the
// run-task handshake; sentence ends commit, in-progress text previews,
// and finish-task flushes the tail.

register({
  id: 'builtin.qwen',
  version: '1.0',
  hosts: ['dashscope.aliyuncs.com'],
  features: [{ type: 'voice.asr', sampleRate: 16000 }],
  settings: [
    { key: 'api_key', type: 'secret', label: 'DashScope API Key' },
    {
      key: 'model',
      type: 'text',
      label: '识别模型',
      defaultValue: 'paraformer-realtime-v2'
    }
  ],
  auth: [{ header: 'Authorization', field: 'api_key', prefix: 'Bearer ' }]
});

var ws = null;
var taskId = '';
var started = false;
var finished = false;
var pending = [];
var committed = '';
var MAX_TRANSCRIPT_CHARS = 100000;

function randHex(n) {
  var out = '';
  var chars = '0123456789abcdef';
  for (var i = 0; i < n; i++) {
    out += chars.charAt(Math.floor(Math.random() * 16));
  }
  return out;
}

function start(ctx) {
  var s = ctx.settings;
  var model = s.model ? s.model.trim() : '';
  if (model === '') {
    cb.error();
    return;
  }
  taskId = randHex(32);
  var r = net.websocketConnect(
    'wss://dashscope.aliyuncs.com/api-ws/v1/inference',
    { 'X-DashScope-DataInspection': 'enable' }
  );
  if (!r.ok) {
    cb.error();
    return;
  }
  ws = r.ws;
  var run = {
    header: { action: 'run-task', task_id: taskId, streaming: 'duplex' },
    payload: {
      task_group: 'audio',
      task: 'asr',
      function: 'recognition',
      model: model,
      parameters: { format: 'pcm', sample_rate: 16000 },
      input: {}
    }
  };
  if (!ws.send(JSON.stringify(run))) {
    cb.error();
    return;
  }
  started = true;
  for (var i = 0; i < pending.length; i++) {
    ws.sendBytes(pending[i]);
  }
  pending = [];
}

function audio(ctx) {
  if (finished || !ws) return;
  if (started) {
    ws.sendBytes(ctx.pcmBase64);
  } else if (pending.length < 128) {
    pending.push(ctx.pcmBase64);
  }
}

function onMessage(ctx) {
  if (ctx.isBinary) return;
  var msg;
  try {
    msg = JSON.parse(ctx.data);
  } catch (e) {
    return;
  }
  var header = msg.header || {};
  var event = header.event || '';
  if (event === 'task-failed') {
    cb.error();
    return;
  }
  if (event === 'task-finished') {
    finished = true;
    if (committed) cb.final(committed);
    cb.ended();
    return;
  }
  if (event !== 'result-generated') return;
  var sentence = msg.payload && msg.payload.output && msg.payload.output.sentence;
  if (!sentence || typeof sentence.text !== 'string' || !sentence.text) return;
  // sentence.text 是当前句的最新文本，不是跨句累积，句末才追加进
  // committed，避免多句时只剩最后一句。
  if (sentence.sentence_end) {
    if (committed.length + sentence.text.length > MAX_TRANSCRIPT_CHARS) {
      cb.error();
      return;
    }
    committed += sentence.text;
    cb.final(committed);
  } else if (committed.length + sentence.text.length <= MAX_TRANSCRIPT_CHARS) {
    cb.partial(committed + sentence.text);
  }
}

function stop(ctx) {
  if (ws && !finished) {
    var fin = {
      header: { action: 'finish-task', task_id: taskId, streaming: 'duplex' },
      payload: { input: {} }
    };
    ws.send(JSON.stringify(fin));
  }
}

function onSocketClosed() {
  if (!finished) cb.error();
}
