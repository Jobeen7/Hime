// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * 父页＋分段子页的返回栈（2026-12-12 装机报修复）。
 *
 * 旧写法只存一个 section，返回一律 section=null 落回父页列表：
 * 从主页页签直达「RIME 部署」时，返回不回主页、落到没来过的
 * 「输入方案」父页列表。七个父页宿主同病。
 *
 * 口径与关于页 initialSection、外观页直达分类一致：直达分段
 * 返回即离开本页；父页列表点进分段返回回父页列表；嵌套子页
 * （RIME→助手、智能学习→已学词）逐级退。
 *
 * 栈元素 null＝父页列表。直达入栈只有分段本身（栈底无父页），
 * 父页进入则栈底是 null，back() 据此区分「离开本页」与
 * 「回父页列表」。
 */
class SectionBackStack private constructor(private val stack: MutableList<String?>) {

    constructor(initialSection: String?) : this(
        if (initialSection != null) mutableListOf(initialSection) else mutableListOf(null),
    )

    /** 当前分段键；null＝父页列表。 */
    val current: String? get() = stack.last()

    /** 从当前页点进子分段。 */
    fun open(section: String) {
        stack.add(section)
    }

    /**
     * 返回一层。返回 true＝已在栈底，调用方应离开本页（finish）；
     * false＝已退到上一层（父页列表或上一分段）。
     */
    fun back(): Boolean {
        if (stack.size == 1) return true
        stack.removeAt(stack.lastIndex)
        return false
    }

    fun save(): String = stack.joinToString(SEPARATOR) { it ?: "" }

    companion object {
        private const val SEPARATOR = "\u0001"

        fun restore(saved: String): SectionBackStack =
            SectionBackStack(
                saved.split(SEPARATOR)
                    .map { it.ifEmpty { null } }
                    .toMutableList(),
            )
    }
}

/** Compose 状态壳：栈变化触发重组，进程恢复后栈原样回来。 */
class SectionNavState internal constructor(initialSection: String?) {
    private var saved by mutableStateOf(SectionBackStack(initialSection).save())

    val current: String? get() = SectionBackStack.restore(saved).current

    fun open(section: String) {
        val nav = SectionBackStack.restore(saved)
        nav.open(section)
        saved = nav.save()
    }

    /** 返回一层；栈底时调 [onFinish] 离开本页。 */
    fun back(onFinish: () -> Unit) {
        val nav = SectionBackStack.restore(saved)
        if (nav.back()) {
            onFinish()
        } else {
            saved = nav.save()
        }
    }

    internal fun save(): String = saved

    internal fun restoreFrom(value: String) {
        saved = value
    }
}

/**
 * 父页宿主统一接线：系统返回键与顶栏返回共用同一栈。
 * 子页 onBack 传 `{ nav.back { finish() } }`，父页行 onClick
 * 传 `{ nav.open("section") }`，when 分支读 [SectionNavState.current]。
 */
@Composable
fun rememberSectionNav(initialSection: String?, onFinish: () -> Unit): SectionNavState {
    val nav = rememberSaveable(
        saver = Saver<SectionNavState, String>(
            save = { it.save() },
            restore = { saved ->
                SectionNavState(null).apply { restoreFrom(saved) }
            },
        ),
    ) {
        SectionNavState(initialSection)
    }
    BackHandler(enabled = nav.current != null) { nav.back(onFinish) }
    return nav
}
