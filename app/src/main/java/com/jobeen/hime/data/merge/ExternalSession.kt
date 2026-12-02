// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

/**
 * 外部引擎会话状态机（纯函数）：握手校验、重试退避、消息序号。
 * Socket/进程由 Android 侧承载，本模块只管状态，不在输入法热路径建连。
 * HELLO 握手线格式（纯函数，无网络）：
 * - 客户端 HELLO：`HELLO version=1 auth=<token|空>`
 * - 服务端应答：`OK version=<int> capabilities=<csv>`（成功）或 `ERR <原因>`（失败/非法）。
 * 鉴权令牌仅随 HELLO 发出，不落日志；缺省（空）表示内网无鉴权端点。
 * 接线口径（#112 已接通生产路径）：已配置端点时 KeyActionListener 经
 * runExternalAsync 异步传入 Target 真建连（握手 + 鉴权，失败回退原文）；
 * 未配置端点时只走编解码回显，不建连；external_rime_ipc 保持 PREVIEW，
 * 待真机对真实外部引擎验证后视情况升级。
 */
object ExternalSession {
    enum class Phase { IDLE, HANDSHAKE, READY, FAILED }
    data class Session(val phase: Phase = Phase.IDLE, val attempts: Int = 0, val seq: Int = 0, val version: Int = 0)
    fun start(s: Session): Session = s.copy(phase = Phase.HANDSHAKE, attempts = s.attempts + 1, seq = 0)
    fun handshakeOk(s: Session, hs: ExternalEngine.Handshake): Session =
        if (hs.version > 0 && hs.capabilities.isNotEmpty()) s.copy(phase = Phase.READY, version = hs.version) else s.copy(phase = Phase.FAILED)

    /** 构造客户端 HELLO 握手线文本；token 为空表示无鉴权。 */
    fun buildClientHello(authToken: String?): String =
        "HELLO version=1 auth=" + (authToken?.trim() ?: "")

    /**
     * 解析服务端 HELLO 应答；`OK version=X capabilities=a,b` 返回 Handshake，
     * `ERR ...`/畸形版本/空能力返回 null（调用方应回退、不得发 payload）。
     */
    fun parseServerHello(response: String?): ExternalEngine.Handshake? {
        val text = response?.trim() ?: return null
        if (text.isEmpty()) return null
        if (text.startsWith("ERR")) return null
        if (!text.startsWith("OK")) return null
        val body = text.removePrefix("OK").trim()
        // 期望：version=<int> capabilities=<csv>
        // 简单按空格拆取 version 与 capabilities，避免 regex 全表
        val parts = body.split(' ', ignoreCase = false).map { it.trim() }.filter { it.isNotEmpty() }
        var version = -1
        var caps: List<String> = emptyList()
        for (part in parts) {
            if (part.startsWith("version=")) {
                version = part.removePrefix("version=").trim().toIntOrNull() ?: -1
            } else if (part.startsWith("capabilities=")) {
                val raw = part.removePrefix("capabilities=").trim()
                caps = if (raw.isEmpty()) emptyList() else raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            }
        }
        if (version <= 0 || caps.isEmpty()) return null
        return ExternalEngine.Handshake(version, caps)
    }

    /** 由服务端 HELLO 应答驱动状态机：null 应答一律 FAILED。 */
    fun readyAfterHandshake(s: Session, serverHello: String?): Session {
        val hs = parseServerHello(serverHello)
        return if (hs != null) handshakeOk(s, hs) else s.copy(phase = Phase.FAILED)
    }

    /** 重试退避：1500ms * attempts，超 MAX_RETRY 转失败。 */
    fun backoffMs(s: Session): Long = (ExternalEngine.CONNECT_TIMEOUT_MS * (s.attempts + 1)).coerceAtLeast(0)
    fun canRetry(s: Session): Boolean = s.attempts < ExternalEngine.MAX_RETRY && s.phase != Phase.READY
    fun nextSeq(s: Session): Session = s.copy(seq = s.seq + 1)
    fun encodeChecked(s: Session, text: String): ByteArray =
        if (s.phase == Phase.READY) ExternalEngine.encode(text) else ByteArray(0)
    fun maxPayload(): Int = ExternalEngine.MAX_BYTES
}
