// Built-in cloud voice plugin: SiliconFlow OpenAI-compatible audio
// transcription (POST /v1/audio/transcriptions, Whisper). Auth goes
// through the host auth-header bridge (Authorization: Bearer <api_key>);
// the script only names the field, never sees the key.
//
// This API is file-based, not streaming: PCM is buffered during the
// session and sent as one multipart upload on stop. The host rejects
// request bodies over 1MB, so buffered PCM is capped (about 16s of
// 16kHz 16-bit mono); beyond the cap the session errors immediately
// instead of truncating silently. Partial results do not exist here:
// only the final text is delivered.

register({
  id: 'builtin.siliconflow',
  version: '1.0',
  hosts: ['api.siliconflow.cn'],
  features: [{ type: 'voice.asr', sampleRate: 16000 }],
  settings: [
    { key: 'api_key', type: 'secret', label: 'SiliconFlow API Key' },
    { key: 'model', type: 'text', label: '模型名', defaultValue: '' }
  ],
  auth: [{ header: 'Authorization', field: 'api_key', prefix: 'Bearer ' }]
});

// PCM cap: the multipart body must stay under the host 1MB request cap.
var MAX_PCM_BYTES = 512 * 1024;

var pcmBytes = [];
var pcmTotal = 0;
var booted = false;
var finished = false;

var B64 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
var B64REV = {};
for (var bi = 0; bi < B64.length; bi++) B64REV[B64.charAt(bi)] = bi;

function randHex(n) {
  var out = '';
  var chars = '0123456789abcdef';
  for (var i = 0; i < n; i++) {
    out += chars.charAt(Math.floor(Math.random() * 16));
  }
  return out;
}

// base64 -> byte array (standard alphabet, padding tolerated).
function b64DecodeBytes(s) {
  var out = [];
  var i = 0;
  while (i < s.length) {
    while (i < s.length && s.charAt(i) === '\n') i++;
    if (i >= s.length) break;
    var c0 = B64REV[s.charAt(i++)];
    while (i < s.length && s.charAt(i) === '\n') i++;
    if (i >= s.length) break;
    var c1 = B64REV[s.charAt(i++)];
    var ch2 = i < s.length ? s.charAt(i) : '=';
    var c2 = ch2 === '=' ? 0 : B64REV[ch2];
    var ch3 = i + 1 < s.length ? s.charAt(i + 1) : '=';
    var c3 = ch3 === '=' ? 0 : B64REV[ch3];
    out.push(((c0 << 2) | (c1 >> 4)) & 255);
    if (ch2 !== '=') out.push(((c1 << 4) | (c2 >> 2)) & 255);
    if (ch3 !== '=') out.push(((c2 << 6) | c3) & 255);
    i += 2;
  }
  return out;
}

function b64EncodeBytes(bytes) {
  var out = '';
  for (var i = 0; i < bytes.length; i += 3) {
    var b0 = bytes[i];
    var b1 = i + 1 < bytes.length ? bytes[i + 1] : 0;
    var b2 = i + 2 < bytes.length ? bytes[i + 2] : 0;
    out += B64.charAt(b0 >> 2);
    out += B64.charAt(((b0 & 3) << 4) | (b1 >> 4));
    out += i + 1 < bytes.length ? B64.charAt(((b1 & 15) << 2) | (b2 >> 6)) : '=';
    out += i + 2 < bytes.length ? B64.charAt(b2 & 63) : '=';
  }
  return out;
}

function utf8Encode(str) {
  var out = [];
  for (var i = 0; i < str.length; i++) {
    var c = str.charCodeAt(i);
    if (c < 128) {
      out.push(c);
    } else if (c < 2048) {
      out.push(192 | (c >> 6), 128 | (c & 63));
    } else if (c >= 55296 && c <= 56319 && i + 1 < str.length) {
      var d = str.charCodeAt(i + 1);
      if (d >= 56320 && d <= 57343) {
        var cp = 65536 + ((c - 55296) << 10) + (d - 56320);
        out.push(240 | (cp >> 18), 128 | ((cp >> 12) & 63), 128 | ((cp >> 6) & 63), 128 | (cp & 63));
        i++;
      } else {
        out.push(239, 191, 189);
      }
    } else {
      out.push(224 | (c >> 12), 128 | ((c >> 6) & 63), 128 | (c & 63));
    }
  }
  return out;
}

function utf8Decode(bytes) {
  var out = '';
  var i = 0;
  while (i < bytes.length) {
    var b0 = bytes[i++];
    if (b0 < 128) {
      out += String.fromCharCode(b0);
    } else if ((b0 & 224) === 192 && i < bytes.length) {
      out += String.fromCharCode(((b0 & 31) << 6) | (bytes[i++] & 63));
    } else if ((b0 & 240) === 224 && i + 1 < bytes.length) {
      out += String.fromCharCode(((b0 & 15) << 12) | ((bytes[i++] & 63) << 6) | (bytes[i++] & 63));
    } else if ((b0 & 248) === 240 && i + 2 < bytes.length) {
      var cp = ((b0 & 7) << 18) | ((bytes[i++] & 63) << 12) | ((bytes[i++] & 63) << 6) | (bytes[i++] & 63);
      cp -= 65536;
      out += String.fromCharCode(55296 + (cp >> 10), 56320 + (cp & 1023));
    } else {
      out += '�';
    }
  }
  return out;
}

// 44 字节 WAV 头（16kHz/16bit/单声道），转写接口按 filename 判断格式，
// 裸 PCM 须包头才能被接受。
function wavHeader(pcmLen) {
  var out = [];
  function putAscii(str) {
    for (var i = 0; i < str.length; i++) out.push(str.charCodeAt(i));
  }
  function putU32(v) {
    out.push(v & 255, (v >> 8) & 255, (v >> 16) & 255, (v >> 24) & 255);
  }
  function putU16(v) {
    out.push(v & 255, (v >> 8) & 255);
  }
  putAscii('RIFF');
  putU32(36 + pcmLen);
  putAscii('WAVE');
  putAscii('fmt ');
  putU32(16);
  putU16(1);
  putU16(1);
  putU32(16000);
  putU32(32000);
  putU16(2);
  putU16(16);
  putAscii('data');
  putU32(pcmLen);
  return out;
}

function start(ctx) {
  var model = ctx.settings.model ? ctx.settings.model.trim() : '';
  if (model === '') {
    cb.error();
    return;
  }
  booted = true;
}

function audio(ctx) {
  if (finished || !booted) return;
  if (pcmTotal > MAX_PCM_BYTES) {
    finished = true;
    cb.error();
    return;
  }
  // base64 解码改由宿主做（net.b64ToBytes）：脚本侧逐字节解码在 Rhino 下
  // 超 50ms 事件预算，100ms 一块（3200 字节）实测约 196ms，首块即停用
  // 插件；与豆包组帧轮同款做法（宿主一次算完，脚本只做拼接）。
  var bytes = net.b64ToBytes(ctx.pcmBase64);
  if (!bytes) {
    finished = true;
    cb.error();
    return;
  }
  pcmBytes = pcmBytes.concat(bytes);
  pcmTotal += bytes.length;
}

function stop(ctx) {
  if (finished) return;
  var model = ctx.settings.model ? ctx.settings.model.trim() : '';
  if (model === '' || pcmBytes.length === 0) {
    cb.error();
    return;
  }
  var boundary = '----hime' + randHex(16);
  var head = '--' + boundary + '\r\n' +
    'Content-Disposition: form-data; name="model"\r\n\r\n' + model + '\r\n' +
    '--' + boundary + '\r\n' +
    'Content-Disposition: form-data; name="file"; filename="audio.wav"\r\n' +
    'Content-Type: audio/wav\r\n\r\n';
  var tail = '\r\n--' + boundary + '--\r\n';
  var body = utf8Encode(head).concat(wavHeader(pcmBytes.length)).concat(pcmBytes).concat(utf8Encode(tail));
  var r = net.httpPost(
    'https://api.siliconflow.cn/v1/audio/transcriptions',
    {},
    b64EncodeBytes(body),
    'multipart/form-data; boundary=' + boundary
  );
  if (!r.ok || !r.bodyBase64) {
    cb.error();
    return;
  }
  var json = null;
  try {
    json = JSON.parse(utf8Decode(b64DecodeBytes(r.bodyBase64)));
  } catch (e) {
    json = null;
  }
  if (!json || typeof json.text !== 'string') {
    cb.error();
    return;
  }
  finished = true;
  if (json.text) cb.final(json.text);
  cb.ended();
}

function onSocketClosed() {
  if (!finished) cb.error();
}
