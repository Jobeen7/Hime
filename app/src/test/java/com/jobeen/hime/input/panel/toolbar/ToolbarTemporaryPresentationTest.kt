// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.panel.toolbar

import com.jobeen.hime.input.panel.PanelAction
import com.jobeen.hime.skin.model.MenuAction
import com.jobeen.hime.skin.model.ToolbarSlot
import com.jobeen.hime.skin.model.toolbarSlotGeometry
import org.junit.Assert.*
import org.junit.Test

class ToolbarTemporaryPresentationTest {
    private val sourceSlots = listOf(ToolbarSlot.CENTER, ToolbarSlot.CLOSE)

    @Test fun copyPromptRestoresBackSlotAndBackActionDespiteSourcePanelAction() {
        val shown = toolbarPresentation(sourceSlots, MenuAction.PANEL, copyPrompt = true)
        assertEquals(listOf(ToolbarSlot.MENU, ToolbarSlot.CENTER, ToolbarSlot.CLOSE), shown.slots)
        assertEquals(PanelAction.SwitchKeyboard, menuSlotAction(shown.menuAction))
        val geometry = toolbarSlotGeometry(600, 1f, 4f, 4f, 12f, shown.slots)
        assertNotNull(geometry.menuCenter)
        assertEquals(ToolbarHitRegion.MENU, toolbarHitRegionLayout(geometry.menuCenter!!, 600, 1f, 0f, 0f, 12f, shown.slots))
    }

    @Test fun leavingCopyPromptRestoresSourceSlotsAndSourceMenuAction() {
        val source = toolbarPresentation(sourceSlots, MenuAction.PANEL)
        assertEquals(sourceSlots, source.slots)
        assertEquals(PanelAction.ShortcutPanel, menuSlotAction(source.menuAction))
        assertNull(toolbarSlotGeometry(600, 1f, 4f, 4f, 12f, source.slots).menuCenter)
    }

    @Test fun allTemporaryModesAndUserToolbarKeepTheirOwnControls() {
        val modes = listOf(
            toolbarPresentation(sourceSlots, MenuAction.PANEL, userCenterActive = true),
            toolbarPresentation(sourceSlots, MenuAction.PANEL, showArrow = true),
            toolbarPresentation(sourceSlots, MenuAction.PANEL, textEditingMode = true),
            toolbarPresentation(sourceSlots, MenuAction.PANEL, clipMode = true),
        )
        for (shown in modes) {
            assertEquals(listOf(ToolbarSlot.MENU, ToolbarSlot.CENTER, ToolbarSlot.CLOSE), shown.slots)
            assertEquals(PanelAction.SwitchKeyboard, menuSlotAction(shown.menuAction))
        }
    }
}
