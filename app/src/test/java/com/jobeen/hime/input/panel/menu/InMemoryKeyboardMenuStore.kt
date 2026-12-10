// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.panel.menu

/** 内存实现（单测用）：生产代码不得引用，见 SimplifyDeadCodeGuardTest。 */
class InMemoryKeyboardMenuStore(
    initial: List<String>? = null,
) : KeyboardMenuStore {
    private var stored: List<String>? = initial
    override fun load(): List<String> = KeyboardMenuConfigOps.resolve(stored)
    override fun save(ids: List<String>) {
        stored = ids
    }
}
