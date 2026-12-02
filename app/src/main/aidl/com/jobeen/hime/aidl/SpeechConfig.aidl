// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.aidl;

// D05 外部语音输入接口：第三方应用调用 Hime 语音识别的会话配置。
// 字段与 来源仓-F 对外接口同形（只取机制，不取名字）：新增字段保持可空
// 并给合理默认，老客户端不升级也能调通。
// vendorId：供应商 id；为空按 Hime 本机离线识别；"mock" 为联通测试
// （不录音、不碰引擎，直接回固定文本）；其它云端 id 暂不支持，
// startSession 时走 onError(501) 诚实拒绝，不静默换引擎。
// sessionTag：调用方自定义标记，只用于排障日志，不回传、不入库。
parcelable SpeechConfig;
