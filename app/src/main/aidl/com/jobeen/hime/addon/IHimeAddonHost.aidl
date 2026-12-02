// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon;

import android.os.Bundle;

/**
 * 扩展到宿主的回调。全部 oneway：扩展永不得阻塞在正绘制键盘的宿主上，
 * 宿主死了也不得把扩展拖垮。
 */
oneway interface IHimeAddonHost {
    /** 一次文本工具运行的结果，宿主把它显示在预览里。 */
    void onToolResults(String requestId, in List<String> results);

    /** 一次运行失败；失败 bundle 带 AddonFailure 码与消息。 */
    void onToolFailed(String requestId, in Bundle failure);

    /** 一条语音转写，中间结果（isFinal = false）或终稿。 */
    void onVoiceText(String text, boolean isFinal);

    /** 扩展的语音流程换了状态；state 是 AddonVoiceState 的 wire 名。 */
    void onVoiceState(String state);

    /** 用户可能想看到的非致命问题（例如某工具不在此设备上）。 */
    void onWarning(String message);
}
