// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

import android.view.SurfaceControlViewHost

/**
 * 一个已安装 APK 实现什么才能成为 Hime 扩展。服务基类
 * （[HimeAddonService]）负责 Binder 管道、版本协商与调用方校验；
 * 扩展只需实现本接口与它的会话。
 *
 * 每个方法都在扩展自己进程的 Binder 线程上跑。碰 UI 的实现先 post
 * 到自己的主线程；这里什么都不能久堵，因为键盘进程在调用的另一端等着。
 */
public interface HimeAddon {
    /** 扩展的稳定标识，在已安装扩展中唯一。 */
    public val addonId: String

    /** 用户可见名，显示在 Hime 的扩展列表里。 */
    public val addonName: String

    /** 本扩展能说的协议版本。宿主与扩展用最高的共同版本。 */
    public val supportedProtocolVersions: IntRange

    /** 为协商到的版本声明工具、能力与可选设置页。 */
    public fun handshake(host: AddonHost): AddonHandshake

    /** 打开与一个键盘会话对应的会话级状态；此刻无法服务时返回 null。 */
    public fun openSession(host: AddonHost): HimeAddonSession?

    /** 键盘离开或进程将被回收。释放会话。 */
    public fun onDisconnect(): Unit
}

/** 一个扩展会话，对应一个键盘会话。 */
public interface HimeAddonSession {
    /** 本会话提供的工具。宿主在握手里也收到同一份。 */
    public fun tools(): List<AddonToolDescriptor>

    /** 运行一个文本工具。对 [requestId] 恰好上报一次结果或一次失败。 */
    public fun runTextTool(
        requestId: String,
        tool: AddonToolDescriptor,
        text: String,
    ): Unit

    /** 取消一次运行。此后不得再为 [requestId] 回调。 */
    public fun cancelRun(requestId: String): Unit

    /** 启动扩展自己的语音流程；宿主展示状态、把终稿文本上屏。 */
    public fun startVoice(requestId: String): Unit

    /** 结束语音流程；扩展以 isFinal = true 上报最后一条文本。 */
    public fun stopVoice(): Unit

    /**
     * 在键盘窗口里画扩展的面板。上下文带创建 SurfaceControlViewHost
     * 用的窗口 token；surface 经 [AddonPanelHost.onSurfaceReady] 回传。
     * 面板完全拥有自己的视图层级。
     */
    public fun openPanel(
        requestId: String,
        context: AddonPanelContext,
        panelHost: AddonPanelHost,
    ): Unit

    /** 可用空间、边衬、编辑器类型或颜色变了。 */
    public fun updatePanelContext(context: AddonPanelContext): Unit

    /** 宿主隐藏面板；释放视图层级与 SurfaceControlViewHost。 */
    public fun closePanel(): Unit

    /** 键盘会话结束。 */
    public fun close(): Unit
}

/** 宿主身份与扩展在一个会话里可调用的回调。 */
public interface AddonHost {
    public val hostInfo: AddonHostInfo

    public val protocolVersion: Int

    public fun onToolResults(
        requestId: String,
        results: List<String>,
    ): Unit

    public fun onToolFailed(
        requestId: String,
        failure: AddonFailure,
    ): Unit

    public fun onVoiceText(
        text: String,
        isFinal: Boolean,
    ): Unit

    public fun onVoiceState(state: AddonVoiceState): Unit

    /** 值得让用户看到的非致命问题。 */
    public fun onWarning(message: String): Unit
}

/**
 * 扩展面板可用的编辑器操作。由宿主实现；扩展面板永远只看到这个对象。
 * 宿主保证失败时关门：被拒的编辑以 [AddonWriteResult] 应答而不是抛异常，
 * 密码框读文本得到的是被拒原因。
 *
 * 不暴露的东西：候选词、按键事件、剪贴板历史、学习数据、宿主应用包名、
 * 输入方案切换——这些不在接口里，面板从结构上就拿不到。
 */
public interface AddonPanelHost {
    /** 交出面板 surface，附扩展布局完成时的尺寸。 */
    public fun onSurfaceReady(
        surface: SurfaceControlViewHost.SurfacePackage,
        widthPx: Int,
        heightPx: Int,
    ): Unit

    /** 先删光标前内容（要求时），再插入文本，作为一次编辑。 */
    public fun insertText(write: AddonTextWrite): AddonWriteResult

    /** 读选区或光标前文本，受查询 maxUnits 限制。 */
    public fun readText(query: AddonTextQuery): AddonTextResult

    /** 当前面板上下文；即使尚未收到更新也有效。 */
    public fun panelContext(): AddonPanelContext

    /** 要求一个不同的可用尺寸；返回宿主实际给的尺寸。 */
    public fun requestPanelSize(
        widthPx: Int,
        heightPx: Int,
    ): AddonPanelContext

    /** 从扩展一侧关闭面板；用户回到键盘。 */
    public fun closePanel(): Unit
}
