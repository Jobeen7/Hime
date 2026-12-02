// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon;

import android.os.Bundle;
import android.view.SurfaceControlViewHost.SurfacePackage;

/**
 * 扩展面板可用的编辑器操作。这是面板能拿到的全部接口：它能插入文本、
 * 向前删除、关闭自己、在用户要求时读选区或光标前文本。候选词、按键事件、
 * 剪贴板历史、学习数据、宿主应用包名与输入方案切换一律不暴露。
 * 同步调用在键盘进程的 Binder 线程上跑，实现必须线程安全且快速。
 */
interface IHimeAddonPanelHost {
    /**
     * 把扩展的 surface 交给宿主，宿主把它放进键盘窗口并给出实测尺寸。
     * 扩展须保持自己的 SurfaceControlViewHost 存活到面板关闭。
     */
    void onSurfaceReady(in SurfacePackage surface, int widthPx, int heightPx);

    /** 插入文本和/或删除光标前内容，作为一次编辑。request：write.text、write.deleteBefore。 */
    Bundle insertText(in Bundle request);

    /** 读选区或光标前文本：query.mode、query.maxUnits。 */
    Bundle readText(in Bundle query);

    /** 当前面板上下文（编辑器类型、颜色、尺寸、边衬）。 */
    Bundle panelContext();

    /** 请宿主给面板一个不同的可用尺寸；返回实际应用的上下文。 */
    Bundle requestPanelSize(int widthPx, int heightPx);

    /** 扩展关闭自己的面板；宿主应随之隐藏它。 */
    void closePanel();
}
