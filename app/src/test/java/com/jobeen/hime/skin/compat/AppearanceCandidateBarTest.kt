// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.model.ExternalPanelStyle
import com.jobeen.hime.skin.store.SkinCatalog
import com.jobeen.hime.skin.store.SkinImporter
import com.jobeen.hime.skin.store.SkinSnapshotFactory
import java.nio.file.Files
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class AppearanceCandidateBarTest {
    private fun appearance(candidate: String) = """{
        "formatVersion":2,"id":"candidate-test","name":"Candidate fixture",
        "skin":{"formatVersion":2,"id":"candidate-test","name":"Candidate fixture","variants":{}},
        "candidateBar":$candidate
    }"""
    private fun bar(fields: String = "") = """{"formatVersion":2,"id":"candidate-test","name":"Candidate fixture"$fields}"""

    @Test fun realAppearanceFixtureProjectsItsCandidateLayout() {
        val bytes = javaClass.classLoader!!.getResourceAsStream("appearance-paper.json")!!.readBytes()
        val decoded = AppearanceJsonReader.decode(bytes.toString(Charsets.UTF_8))!!
        val panel = decoded.style!!.externalPanel!!
        assertEquals(40f, panel.collapsedHeightDp!!, 0f)
        assertEquals(7f, panel.horizontal!!.pillPadDp!!, 0f)
        assertEquals(5f, panel.horizontal.pillGapDp!!, 0f)
        assertEquals(false, panel.horizontalFillsAvailableWidth)
        assertEquals(true, panel.compositionVisible)
        assertEquals("adaptive", panel.expandedMode)
        assertEquals(0f, panel.expandedRowSpacingDp!!, 0f)
    }

    @Test fun hiddenCompositionAndFixedGridSurviveSerializedPanel() {
        val text = appearance(bar(""",
            "compositionRow":{"visible":"hidden"},
            "collapsed":{"height":56,"cellPaddingX":24,"cellSpacing":16,"fillsAvailableWidth":true},
            "expanded":{"mode":"grid","columns":4,"rowSpacing":6,"columnSpacing":8,"fullRowTextLength":10},
            "controls":{"showsExpand":false,"pagePosition":"leading"}
        """))
        val decoded = AppearanceJsonReader.decodeRgbaAppearance(text)!!
        val panel = decoded.style!!.externalPanel!!
        assertEquals(false, panel.compositionVisible)
        assertEquals(false, panel.showsExpand)
        assertEquals("grid", panel.expandedMode)
        assertEquals(4, panel.expandedColumns)
        assertEquals(6f, panel.expandedRowSpacingDp!!, 0f)
        assertTrue(panel.validate().isEmpty())
        val stored = Json.encodeToString(ExternalPanelStyle.serializer(), panel)
        assertEquals(panel, Json.decodeFromString(ExternalPanelStyle.serializer(), stored))
        assertTrue(decoded.issues.any { it.code == "candidate_page_position_unmapped" })
    }

    @Test fun missingCandidateBarKeepsHimeDefaultButPresentBarUsesSourceDefaults() {
        val present = AppearanceJsonReader.decodeRgbaAppearance(appearance(bar()))!!.style!!.externalPanel!!
        assertEquals(44f, present.collapsedHeightDp!!, 0f)
        assertEquals(true, present.showsExpand)
        assertEquals(true, present.horizontalFillsAvailableWidth)
        val decodedPresent = AppearanceJsonReader.decodeRgbaAppearance(appearance(bar()))!!
        assertFalse(decodedPresent.issues.any {
            it.code == "candidate_page_position_unmapped"
        })
        val absent = """{"id":"candidate-test","name":"Candidate fixture","skin":{"id":"candidate-test","name":"Candidate fixture"}}"""
        val missing = AppearanceJsonReader.decode(absent)!!
        assertNull(missing.style!!.externalPanel)
        assertTrue(missing.issues.any { it.code == "candidate_bar_missing" })
    }

    @Test fun malformedOrOversizedCandidateGeometryIsRejectedInsteadOfClampedAtImport() {
        val fields = listOf(
            ""","collapsed":{"height":2000}""",
            ""","collapsed":{"height":35}""",
            ""","collapsed":{"height":"44"}""",
            ""","collapsed":{"cellPaddingX":25}""",
            ""","collapsed":{"cellSpacing":-1}""",
            ""","collapsed":{"fillsAvailableWidth":"false"}""",
            ""","expanded":{"columns":5}""",
            ""","expanded":{"columns":1.5}""",
            ""","expanded":{"mode":"unknown"}""",
            ""","expanded":{"rowSpacing":17}""",
            ""","expanded":{"fullRowTextLength":0}""",
            ""","compositionRow":{"visible":"always"}""",
            ""","controls":{"showsExpand":1}""",
            ""","controls":{"pagePosition":"middle"}""",
            ""","collapsed":{"unknown":1}""",
        )
        fields.forEach { assertNull(it, AppearanceJsonReader.decodeRgbaAppearance(appearance(bar(it)))) }
        assertNull(AppearanceJsonReader.decodeRgbaAppearance(appearance(bar().replace("\"formatVersion\":2", "\"formatVersion\":3"))))
        assertNull(AppearanceJsonReader.decodeRgbaAppearance(appearance(bar().replace("\"id\":\"candidate-test\"", "\"id\":\"other\""))))
    }

    @Test fun idleRawReportsTheFallbackWithoutClaimingAnIdleDataSource() {
        val decoded = AppearanceJsonReader.decodeRgbaAppearance(appearance(bar(""","compositionRow":{"visible":"composingWithIdleRaw"}""")))!!
        assertEquals(true, decoded.style!!.externalPanel!!.compositionVisible)
        val issue = decoded.issues.single { it.code == "candidate_idle_raw_unavailable" }
        assertTrue(issue.detail.contains("仅在组字时"))
    }

    @Test fun candidateStyleSurvivesImportLayoutPairingAndCatalogReload() {
        val root = Files.createTempDirectory("外观-candidate").toFile()
        try {
            val bytes = appearance(bar(""","collapsed":{"height":36},"expanded":{"mode":"grid","columns":3},"controls":{"showsExpand":false}""")).toByteArray()
            val first = SkinImporter.import(root, bytes, "candidate.rgbaAppearanceskin.json", "candidate-test")
            assertEquals("candidate-test", first.skinId)
            val layout = javaClass.classLoader!!.getResourceAsStream("layout-qwerty26.json")!!.readBytes()
            val paired = SkinImporter.import(root, layout, "layout.json", "candidate-test")
            assertNotNull(paired.snapshot)
            val expected = paired.snapshot!!.style.externalPanel
            SkinSnapshotFactory.invalidateAll()
            SkinCatalog.invalidate(root)
            val restored = SkinSnapshotFactory.peek("candidate-test")!!.style.externalPanel!!
            assertEquals(expected, restored)
            assertEquals(36f, restored.collapsedHeightDp!!, 0f)
            assertEquals(3, restored.expandedColumns)
            assertEquals(false, restored.showsExpand)
        } finally { root.deleteRecursively() }
    }
}
