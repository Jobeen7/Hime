// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon;

import android.os.Bundle;
import com.jobeen.hime.addon.IHimeAddonHost;
import com.jobeen.hime.addon.IHimeAddonSession;

/**
 * 扩展 App 发布的唯一服务，供 Hime 绑定。
 *
 * Hime 以 {@code com.jobeen.hime.addon.SERVICE} 动作查询包管理器发现扩展，
 * 再绑定到该服务；不下载、不安装、不加载扩展的代码。扩展服务对外导出，
 * 必须校验调用方确为 Hime 输入法本身（AddonCallerPolicy 实现该校验）。
 *
 * 兼容性：本接口只可追加。方法永不删除、改名、重排；新行为以新方法和
 * Bundle 载荷里的新可选键承载；双方先在 {@link #negotiate} 里议定协议
 * 版本再做任何事。每个载荷都是 Bundle，加键永不需改 Binder 接口。
 */
interface IHimeAddonService {
    /**
     * 版本协商与能力握手。宿主发 AddonHostInfo bundle，扩展以
     * AddonHandshake bundle 应答；无共同版本时 protocolVersion 为 0，
     * 宿主把该扩展标为不兼容且不运行它。
     */
    Bundle negotiate(in Bundle hostInfo);

    /**
     * 打开一个键盘会话。hostInfo 与协商时所发的 AddonHostInfo 相同；
     * 宿主回调经给定的 binder 回传。调用方不是输入法或会话无法创建
     * 时返回 null。
     */
    IHimeAddonSession openSession(in Bundle hostInfo, IHimeAddonHost host);

    /** 宿主正在离开：释放会话；此后进程可能被回收。 */
    void disconnect();
}
