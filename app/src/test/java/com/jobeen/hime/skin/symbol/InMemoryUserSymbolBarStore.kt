// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.symbol

/** 内存实现（默认即 16 默认符号，与偏好实现首 load 一致；单测用，故只在 test 源集）。 */
class InMemoryUserSymbolBarStore(
    initial: UserSymbolBarConfig = UserSymbolBarOps.defaultConfig(),
) : UserSymbolBarStore {
    private var stored = initial
    override fun load(): UserSymbolBarConfig = stored
    override fun save(config: UserSymbolBarConfig) {
        stored = config
    }
}
