// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.AreaInsets
import kotlinx.serialization.encodeToString
import com.jobeen.hime.base.util.JsonUtil
import org.junit.Assert.*
import org.junit.Test

class ExternalSkinPanelsTest {
    private fun parse(text: String) = ExternalSkinPanels.parse(
        (ExternalSkinYaml.parseTree(text.trimIndent()) as LayoutImport.MapNode).entries.toMap(), {},
    )

    @Test fun realPanelShapeRetainsTextGeometryColorsAndPreeditStyle() {
        val panel = parse("""
            preeditHeight: 21
            preeditStyle: {foregroundStyle: preeditText, backgroundStyle: surface, insets: {left: 4}}
            preeditText: {fontSize: 16, normalColor: '#112233'}
            surface: {buttonStyleType: geometry, normalColor: '#202020', cornerRadius: 8}
            horizontalCandidates: {type: horizontalCandidates, candidateStyle: candidate}
            candidate: {textColor: '#123456', indexColor: '#654321', commentFontSize: 14, textFontSize: 16, indexFontSize: 12, preferredBackgroundColor: '#00FF00'}
            horizontalCandidatesStyle: {backgroundStyle: surface, insets: {bottom: 1, left: 3, top: 8}}
            verticalCandidatesStyle: {insets: {left: 2}, minRowHeightDp: 40}
        """)!!
        assertEquals(21f, panel.preedit?.heightDp)
        assertEquals(16f, panel.preedit?.fontSizeDp)
        assertEquals(4f, panel.preedit?.paddingDp)
        assertEquals(0xff112233.toInt(), panel.preedit?.textColor)
        assertEquals(AreaInsets(left = 3f, top = 8f, bottom = 1f), panel.horizontal?.insets)
        assertEquals(0xff202020.toInt(), panel.horizontal?.background)
        assertEquals(12f, panel.horizontalText?.indexSize)
        assertEquals(0xff00ff00.toInt(), panel.horizontalText?.preferredBackgroundColor)
        assertEquals(40f, panel.vertical?.minRowHeightDp)
        val style = SkinStyle(externalPanel = panel)
        assertEquals(style, JsonUtil.lenient.decodeFromString<SkinStyle>(JsonUtil.lenient.encodeToString(style)))
    }

    @Test(timeout = 3000) fun absentPanelLeavesDefaultsAndBadNumbersAreNotProjected() {
        assertNull(parse("key: {action: space}"))
        val panel = parse("""
            preeditHeight: 99999
            preeditStyle: {foregroundStyle: text}
            text: {fontSize: .nan}
            horizontalCandidatesStyle: {insets: {left: -10, top: .inf}}
        """)!!
        assertNull(panel.preedit?.heightDp)
        assertNull(panel.preedit?.fontSizeDp)
        assertEquals(AreaInsets(), panel.horizontal?.insets)
    }

    @Test fun realToolbarAndCandidateActionsKeepOrderAndEmptyMiddle() {
        val panel = parse("""
            toolbarLayout:
              - HStack:
                  subviews: [{Cell: menu}, {Cell: paste}, {Cell: copy}, {Cell: dismiss}]
            menu: {action: {floatKeyboardType: panel}}
            paste: {action: {shortcut: '#paste'}}
            copy: {action: {shortcut: '#copy'}}
            dismiss: {action: dismissKeyboard}
            horizontalCandidatesLayout:
              - HStack:
                  subviews: [{Cell: expand}, {Cell: candidates}]
            expand: {action: {shortcut: '#candidatesBarStateToggle'}}
            candidates: {type: horizontalCandidates}
            verticalCandidatesLayout:
              - HStack:
                  subviews: [{Cell: up}, {Cell: down}, {Cell: back}, {Cell: expand}]
            up: {action: {shortcut: '#verticalCandidatesPageUp'}}
            down: {action: {shortcut: '#verticalCandidatesPageDown'}}
            back: {action: backspace}
        """)!!
        assertEquals(listOf("paste", "copy"), panel.toolbarIds)
        assertEquals(listOf(com.jobeen.hime.skin.model.ToolbarSlot.MENU,
            com.jobeen.hime.skin.model.ToolbarSlot.CENTER, com.jobeen.hime.skin.model.ToolbarSlot.CLOSE), panel.toolbarSlots)
        assertEquals(com.jobeen.hime.skin.model.MenuAction.PANEL, panel.toolbarMenuAction)
        assertTrue(panel.expandLeft)
        assertEquals(com.jobeen.hime.skin.model.VerticalBottomRowSpec(true, true, true, true,
            order = listOf(com.jobeen.hime.skin.model.VerticalBottomRowAction.PAGE_UP,
                com.jobeen.hime.skin.model.VerticalBottomRowAction.PAGE_DOWN,
                com.jobeen.hime.skin.model.VerticalBottomRowAction.BACKSPACE,
                com.jobeen.hime.skin.model.VerticalBottomRowAction.RETURN_OR_COLLAPSE)), panel.verticalBottomRow)
        val empty = parse("""
            toolbarLayout:
              - HStack:
                  subviews: [{Cell: menu}, {Cell: dismiss}]
            menu: {action: {shortcut: '#keyboardMenu'}}
            dismiss: {action: dismissKeyboard}
        """)!!
        assertEquals(emptyList<String>(), empty.toolbarIds)
        assertFalse(com.jobeen.hime.skin.model.ToolbarSlot.CENTER in empty.toolbarSlots.orEmpty())
    }

    @Test fun horizontalSymbolsDataSourceByNameResolvesToolbarButtons() {
        val panel = parse("""
            toolbarLayout:
              - HStack: {subviews: [{Cell: menu}, {Cell: slide}, {Cell: dismiss}]}
            menu: {action: {shortcut: '#keyboardMenu'}}
            dismiss: {action: dismissKeyboard}
            slide: {type: horizontalSymbols, dataSource: slideData, maxColumns: 5}
            slideData:
              - {action: {keyboardType: symbolic}, label: sym}
              - {action: {keyboardType: emojis}, label: emo}
              - {action: {shortcut: '#RimeSwitcher'}, label: schema}
              - {action: {shortcut: '#showPasteboardView'}, label: clip}
              - {action: {keyboardType: kaomoji}, label: kao}
              - {action: {shortcut: '#keyboardPerformance'}, label: perf}
        """)!!
        assertEquals(listOf("symbol", "emoji", "schema_settings", "clipboard", "emoji", "performance"), panel.toolbarIds)
    }

    @Test fun keyboardStyleInsetsAndFloatingParamsParse() {
        val panel = parse("""
            keyboardStyle: {backgroundStyle: bg, insets: {left: 12, top: 10, right: 12, bottom: 10}}
            bg: {buttonStyleType: geometry, normalColor: '#FFFFFF'}
            floatTargetScale: {x: 0.8, y: 0.6}
            floatKeyboardAlpha: 0.9
            floatKeyboardLocked: true
        """)!!
        assertEquals(AreaInsets(12f, 10f, 12f, 10f), panel.outerInsets)
        assertEquals(0.8f, panel.floatingScaleX)
        assertEquals(0.6f, panel.floatingScaleY)
        assertEquals(0.9f, panel.floatingAlpha)
        assertEquals(true, panel.floatingLocked)
        assertTrue(SkinStyle(externalPanel = panel).validate().isEmpty())
    }

    @Test fun toolbarDoesNotRunUnknownActionsOrFlattenSeveralRows() {
        assertNull(parse("""
            toolbarLayout:
              - HStack: {subviews: [{Cell: one}]}
              - HStack: {subviews: [{Cell: two}]}
        """))
        val panel = parse("""
            toolbarLayout:
              - HStack: {subviews: [{Cell: unknown}]}
            unknown: {action: {shortcut: '#arbitraryScript'}}
        """)!!
        assertEquals(emptyList<String>(), panel.toolbarIds)
    }

    @Test fun heightAndVerticalLimitsWithoutOtherStylesSurviveAndAreValidated() {
        val panel = parse("""
            preeditHeight: 22
            vertical: {type: verticalCandidates, maxRows: 4, maxColumns: 3}
        """)!!
        assertEquals(22f, panel.preedit?.heightDp)
        assertNull("height-only declaration must retain normal Hime pill padding", panel.preedit?.paddingDp)
        assertEquals(4, panel.verticalMaxRows)
        assertEquals(3, panel.verticalMaxColumns)
        assertTrue(SkinStyle(externalPanel = panel).validate().isEmpty())
        assertTrue(SkinStyle(externalPanel = panel.copy(verticalMaxRows = 10000)).validate().isNotEmpty())
        assertTrue(SkinStyle(externalPanel = panel.copy(preedit = panel.preedit?.copy(paddingDp = Float.NaN))).validate().isNotEmpty())
    }

    @Test fun expandButtonAtLeftSurvivesWithoutColorOrTextOverrides() {
        val panel = parse("""
            horizontalCandidatesLayout:
              - HStack: {subviews: [{Cell: expand}, {Cell: candidates}]}
            expand: {action: {shortcut: '#candidatesBarStateToggle'}}
            candidates: {type: horizontalCandidates}
        """)!!
        assertTrue(panel.expandLeft)
    }

    @Test fun unsupportedRepeatedFixedSlotsDoNotLeakPanelMenuActionIntoDefaultToolbar() {
        val panel = parse("""
            preeditHeight: 22
            toolbarLayout:
              - HStack: {subviews: [{Cell: panel}, {Cell: menu}]}
            panel: {action: {floatKeyboardType: panel}}
            menu: {action: {shortcut: '#keyboardMenu'}}
        """)!!
        assertNull(panel.toolbarIds)
        assertNull(panel.toolbarSlots)
        assertEquals(com.jobeen.hime.skin.model.MenuAction.MENU, panel.toolbarMenuAction)
    }

    @Test fun verticalIndexAndCommentValuesAreReportedAsUnrendered() {
        val issues = mutableListOf<String>()
        val source = ExternalSkinYaml.parseTree("""
            vertical: {type: verticalCandidates, candidateStyle: style}
            style: {textColor: '#123456', indexColor: '#654321', commentFontSize: 14}
        """.trimIndent()) as LayoutImport.MapNode
        val panel = ExternalSkinPanels.parse(source.entries.toMap(), issues::add)!!
        assertEquals(0xff123456.toInt(), panel.verticalText?.textColor)
        assertTrue(issues.any { it.contains("序号/注释样式未生效") && it.contains("indexColor") && it.contains("commentFontSize") })
    }

    @Test fun zeroMinimumRowHeightCannotCollapseTheGridIntoUnboundedRows() {
        val panel = parse("verticalCandidatesStyle: {minRowHeightDp: 0}")!!
        assertNull(panel.vertical?.minRowHeightDp)
        assertTrue(panel.copy(vertical = panel.vertical?.copy(minRowHeightDp = 0f)).validate().isNotEmpty())
    }
}
