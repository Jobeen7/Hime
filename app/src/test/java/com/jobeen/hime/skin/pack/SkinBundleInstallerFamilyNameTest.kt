// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import org.junit.Assert.*
import org.junit.Test

class SkinBundleInstallerFamilyNameTest {
    @Test fun collisionRenameKeepsBothTrailingVariantMarkersInOneFamily() {
        val names = listOf("Rose Light", "Rose Dark")
        val prefix = SkinBundleInstaller.allocateThemeNamePrefix(names, setOf("Rose Light"), setOf("rose"))
        assertEquals("（导入）", prefix)
        assertEquals(familyIdFor(prefix + names[0]), familyIdFor(prefix + names[1]))
        assertNotEquals("rose", familyIdFor(prefix + names[0]))
    }

    @Test fun allocatorChecksNormalizedFamilyCollisionsEvenWhenFullNamesDiffer() {
        val names = listOf("Rose Dawn", "Rose Ember")
        val takenFamilies = setOf("rose", familyIdFor("（导入）Rose Light"))
        val prefix = SkinBundleInstaller.allocateThemeNamePrefix(names, emptySet(), takenFamilies)
        assertEquals("（导入 2）", prefix)
        assertEquals(1, names.map { familyIdFor(prefix + it) }.distinct().size)
        assertTrue(names.none { familyIdFor(prefix + it) in takenFamilies })
    }

    @Test fun newOrSameNameDualModeFamiliesDoNotNeedAnExtraMarker() {
        assertEquals("", SkinBundleInstaller.allocateThemeNamePrefix(listOf("Portable", "Portable"), emptySet(), emptySet()))
        val prefix = SkinBundleInstaller.allocateThemeNamePrefix(listOf("Portable", "Portable"), setOf("Portable", "（导入）Portable"), emptySet())
        assertEquals("（导入 2）", prefix)
    }
}
