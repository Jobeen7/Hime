// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon;

import android.os.Bundle;
import com.jobeen.hime.addon.IHimeAddonPanelHost;

/**
 * 一个扩展会话，绑定到一个键盘会话。与 IHimeAddonService 一样只可追加：
 * 下列方法保持此顺序，新方法排最后，新数据以 Bundle 可选键承载。
 */
interface IHimeAddonSession {
    /** 该扩展当前提供的文本工具；每个工具一个 AddonToolDescriptor bundle。 */
    List<Bundle> tools();

    /**
     * 运行一个文本工具。requestId 是宿主发出的运行标识，在承载结果的
     * 回调里原样回显；request 在 "text" 键下带输入。结果经
     * IHimeAddonHost.onToolResults / onToolFailed 回传。
     */
    void runTextTool(String requestId, String toolId, in Bundle request);

    /** 取消一次运行；之后该扩展不得再为该 requestId 上报结果。 */
    void cancelRun(String requestId);

    /** 启动扩展自己的语音输入流程；结果以 onVoiceText / onVoiceState 回传。 */
    void startVoice(String requestId, in Bundle options);

    /** 停止语音流程并让它收尾；最后一条 onVoiceText 带 isFinal = true。 */
    void stopVoice();

    /**
     * 在键盘窗口内展示扩展自己的面板。context 带宿主窗口 token、显示器、
     * 可用尺寸与编辑器呈现信息；panelHost 是面板可用的少量编辑器操作。
     * 扩展经 IHimeAddonPanelHost.onSurfaceReady 上报它的 surface。
     */
    void openPanel(String requestId, in Bundle context, IHimeAddonPanelHost panelHost);

    /** 面板打开期间可用尺寸、边衬、编辑器类型或颜色变了。 */
    void updatePanelContext(in Bundle context);

    /** 宿主隐藏面板（键盘关闭、编辑器切换、用户离开）。 */
    void closePanel();

    /** 键盘会话结束；丢弃会话级状态。 */
    void close();
}
