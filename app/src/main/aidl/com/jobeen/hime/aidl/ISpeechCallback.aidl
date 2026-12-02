// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.aidl;

// D05 外部语音输入接口：识别结果回调（调用方实现）。
// 全部 oneway：服务端发完即走，不等调用方处理，慢/死的调用方
// 拖不垮服务端会话。回调可能先于 startSession 返回到达（mock
// 会话在服务主线程下一转即发），调用方须按 sessionId 关联，
// 不要按调用返回顺序假设先后。
// 隐私：回调只发给本次 startSession 传进来的 binder，不广播、
// 不落盘；服务端日志只记 sessionId 与长度，绝不记识别文本。
oneway interface ISpeechCallback {
    /** 会话状态变化：state 见 ExternalSpeechContract.SessionState。 */
    void onState(int sessionId, int state, String message);
    /** 流式中间结果（可多次，内容会被后续结果覆盖）。 */
    void onPartial(int sessionId, String text);
    /** 最终结果（每会话至多一次，随后跟 onState(IDLE, "final")）。 */
    void onFinal(int sessionId, String text);
    /** 失败终结（每会话至多一次；code 见 ExternalSpeechContract.ErrorCode）。 */
    void onError(int sessionId, int code, String message);
    /** 录音电平 0..1（约 10Hz，节流后发出）。 */
    void onAmplitude(int sessionId, float amplitude);
}
