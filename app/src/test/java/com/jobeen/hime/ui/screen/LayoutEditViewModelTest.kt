// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import com.jobeen.hime.R
import com.jobeen.hime.skin.compat.LayoutModelJson
import com.jobeen.hime.skin.layout.LayoutEditorDraft
import com.jobeen.hime.skin.layout.LayoutModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G3-P2-1 回归：布局编辑草稿的加载门（LayoutEditViewModel）。
 * 旋转后组合重建会重跑 LaunchedEffect(layoutId)，门保证同 layoutId
 * 只加载一次、草稿不被重载覆盖；切到另一布局时门放行、重新加载。
 */
class LayoutEditViewModelTest {

    private fun draft() = LayoutEditorDraft(
        LayoutModel(layoutId = "l1", name = "t", rows = emptyList()),
    )

    private val issues = listOf(
        LayoutModelJson.LayoutDecodeIssue(R.string.layout_issue_height_percent, listOf(250.0)),
    )

    @Test fun isLoaded_falseBeforeAnyLoad() {
        val vm = LayoutEditViewModel()
        assertFalse(vm.isLoaded("l1"))
    }

    @Test fun setLoaded_thenIsLoadedSameIdOnly() {
        val vm = LayoutEditViewModel()
        vm.setLoaded("l1", draft(), issues, listOf("a" to "A"))
        assertTrue(vm.isLoaded("l1"))
        assertFalse(vm.isLoaded("l2"))
    }

    @Test fun draftAndIssuesRetainedAfterSetLoaded() {
        val vm = LayoutEditViewModel()
        val d = draft()
        vm.setLoaded("l1", d, issues, listOf("a" to "A"))
        assertEquals(d, vm.draftState.value)
        assertEquals(issues, vm.loadIssuesState.value)
        assertEquals(listOf("a" to "A"), vm.customLayoutsState.value)
    }

    @Test fun setLoaded_otherId_replacesDraft() {
        val vm = LayoutEditViewModel()
        vm.setLoaded("l1", draft(), issues, emptyList())
        val d2 = LayoutEditorDraft(LayoutModel(layoutId = "l2", name = "u", rows = emptyList()))
        vm.setLoaded("l2", d2, emptyList(), emptyList())
        assertEquals(d2, vm.draftState.value)
        assertTrue(vm.isLoaded("l2"))
        assertFalse(vm.isLoaded("l1"))
    }
}
