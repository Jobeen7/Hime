// Built-in cloud voice plugin: OpenAI Realtime transcription over
// WebSocket (GPT-4o transcribe family). Auth goes through the host
// auth-header bridge (Authorization: Bearer <api_key>); the script only
// names the field, never sees the key. PCM is appended as base64 audio
// chunks, transcript deltas preview, and commit settles one utterance.

register({
  id: 'builtin.openai',
  version: '1.0',
  hosts: ['api.openai.com'],
  features: [{ type: 'voice.asr', sampleRate: 16000 }],
  settings: [
    { key: 'api_key', type: 'secret', label: 'OpenAI API Key' },
    {
      key: 'model',
      type: 'select',
      label: '识别模型',
      options: ['gpt-4o-transcribe', 'gpt-4o-mini-transcribe'],
      defaultValue: 'gpt-4o-transcribe'
    }
  ],
  auth: [{ header: 'Authorization', field: 'api_key', prefix: 'Bearer ' }]
});

var ws = null;
var started = false;
var finished = false;
var pending = [];
var transcript = '';
/** 单条 utterance 内 transcript 累积上限，与宿主 MAX_FINAL_CHARS 对齐——
 *  done 无 transcript 回落到 transcript 时仍可投递（宿主超限丢弃）；
 *  预览超宿主 4000 字上限时由宿主丢弃。最终文本走 msg.transcript 时不受此限。 */
var MAX_TRANSCRIPT_CHARS = 100000;

function start(ctx) {
  var s = ctx.settings;
  var model = s.model ? s.model.trim() : '';
  if (model === '') {
    cb.error();
    return;
  }
  var r = net.websocketConnect(
    'wss://api.openai.com/v1/realtime?model=' + encodeURIComponent(model),
    { 'OpenAI-Beta': 'realtime=v1' }
  );
  if (!r.ok) {
    cb.error();
    return;
  }
  ws = r.ws;
  var cfg = {
    type: 'session.update',
    session: {
      type: 'realtime',
      audio: {
        input: {
          format: { type: 'audio/pcm', rate: 16000 },
          transcription: { model: model }
        }
      }
    }
  };
  if (!ws.send(JSON.stringify(cfg))) {
    cb.error();
    return;
  }
  started = true;
  for (var i = 0; i < pending.length; i++) {
    ws.send(JSON.stringify({ type: 'input_audio_buffer.append', audio: pending[i] }));
  }
  pending = [];
}

function audio(ctx) {
  if (finished || !ws) return;
  if (started) {
    ws.send(JSON.stringify({ type: 'input_audio_buffer.append', audio: ctx.pcmBase64 }));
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
  var type = msg.type || '';
  if (type === 'error') {
    cb.error();
    return;
  }
  // 输入转录事件在厂商侧有两个命名（response.* 与 conversation.item.*），
  // 按后缀匹配而不写死全名：delta 追加预览，done/completed 落最终文本。
  var isDelta = type.length > 6 && type.substring(type.length - 6) === '.delta';
  var isDone = (type.length > 5 && type.substring(type.length - 5) === '.done') ||
    (type.length > 10 && type.substring(type.length - 10) === '.completed');
  if (isDelta) {
    if (typeof msg.delta === 'string') {
      transcript += msg.delta;
      // 单条 utterance 内累积有上限：只留前 MAX_TRANSCRIPT_CHARS，多余 delta 丢弃。
      if (transcript.length > MAX_TRANSCRIPT_CHARS) {
        transcript = transcript.substring(0, MAX_TRANSCRIPT_CHARS);
      }
    }
    if (transcript) cb.partial(transcript);
  } else if (isDone) {
    finished = true;
    var text = msg.transcript ||
      (msg.item && msg.item.transcript) || transcript;
    if (text) cb.final(text);
    // 一条 utterance 结算即清空，不带入下一条。
    transcript = '';
    cb.ended();
  }
}

function stop(ctx) {
  if (ws && !finished) {
    ws.send(JSON.stringify({ type: 'input_audio_buffer.commit' }));
  }
}

function onSocketClosed() {
  if (!finished) cb.error();
}
