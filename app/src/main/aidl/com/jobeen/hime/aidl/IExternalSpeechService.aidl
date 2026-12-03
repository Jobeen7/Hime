// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.aidl;

import com.jobeen.hime.aidl.ISpeechCallback;
import com.jobeen.hime.aidl.SpeechConfig;

// D05 外部语音输入接口：第三方应用调用 Hime 语音识别。
// 方向与 C09 相反——C09 是输入法对外提供扩展 API，D05 是第三方
// 应用调用 Hime 的语音识别。
//
// 绑定：显式 ComponentName（包 com.jobeen.hime +
// 类 .base.speech.external.ExternalSpeechService），或 action
// com.jobeen.hime.action.EXTERNAL_SPEECH 隐式绑定。
// 门控：Hime 设置页「允许外部应用调用语音识别」默认关闭，关闭时
// startSession 回 onError(-1, 403) 且返回 -3；另须 Hime 已获
// RECORD_AUDIO 授权，否则回 onError(-1, 401) 且返回 -4。
// 并发：同一时间只跑一个外部会话，已有会话在录时 startSession
// 返回 -2（不排队、不抢占）；isAnyRecording 可先探。
// 会话 id：正整数（从 1 递增）；负数返回值是错误码：
//   -2 会话忙、-3 功能未开启或引擎准备失败、-4 无录音权限、
//   -5 不支持的供应商 / PCM 格式错误。
// 归属：会话 id 只归建会话的调用方（按 Binder 调用 uid 校验），
// 非建会话方调 stop/cancel/writePcm/finish/isRecording 一律
// 静默忽略（与未知会话 id 同等处理），猜到 id 也动不了别人的会话。
// PCM 推流：startPcmSession 建会话后调用方自己推 16kHz 单声道
// PCM16LE（writePcm），finishPcm 结束并等 FINAL；其它采样率/
// 声道首块即 onError(400) 终结会话，不静默重采样。
// 隐私：识别文本只经本次传入的 ISpeechCallback 回给调用方，
// 服务端不广播、不落盘、不记日志；调用方进程死亡时会话自动取消。
interface IExternalSpeechService {
    /** 开始录音识别会话；返回会话 id，负数见上。 */
    int startSession(in SpeechConfig config, in ISpeechCallback callback);
    /** 停止录音并等最终结果（FINAL/DONE 后会话自动释放）。 */
    void stopSession(int sessionId);
    /** 取消会话（不出 FINAL，直接释放）。 */
    void cancelSession(int sessionId);
    /** 指定会话是否在录音。 */
    boolean isRecording(int sessionId);
    /** 任一外部会话是否在录音。 */
    boolean isAnyRecording();
    /** Hime 版本名（联通探针用，不启动会话）。 */
    String getVersion();
    /** 开始 PCM 推流识别会话；返回会话 id，负数同 startSession。 */
    int startPcmSession(in SpeechConfig config, in ISpeechCallback callback);
    /** 推一块 PCM（16kHz 单声道 PCM16LE）。 */
    void writePcm(int sessionId, in byte[] pcm, int sampleRate, int channels);
    /** 推流结束，等最终结果（同 stopSession 的收尾语义）。 */
    void finishPcm(int sessionId);
}
