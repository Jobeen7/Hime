// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.engine.rime.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExternalRimeDirTest {
    @Test fun nameValid() { assertTrue(ExternalRimeDir.isNameValid("user")); assertFalse(ExternalRimeDir.isNameValid("")); assertFalse(ExternalRimeDir.isNameValid("../x")) }
    @Test fun switchBadDirFails() { var cur: String? = "/tmp/a"; assertFalse(ExternalRimeDir.switchTransactional(File("/no/such/dir/xyz123"), { cur }, { cur = it })) }
    @Test fun switchGoodDir() { val d = java.nio.file.Files.createTempDirectory("rime").toFile(); var cur: String? = null; assertTrue(ExternalRimeDir.switchTransactional(d, { cur }, { cur = it })); assertEquals(d.canonicalPath, cur) }
    @Test fun offline() { assertTrue(ExternalRimeDir.offlineDisablesNetwork()) }

    // S27：显性回落判定——已配外部根但不可用时回落内置，未配时不算回落。
    @Test fun fallbackToBuiltin() {
        val unusable = File("/no/such/dir/xyz123")
        assertTrue(ExternalRimeDir.isFallbackToBuiltin(unusable, false))
        assertFalse(ExternalRimeDir.isFallbackToBuiltin(unusable, true))
        assertFalse(ExternalRimeDir.isFallbackToBuiltin(null, false))
        val usable = java.nio.file.Files.createTempDirectory("rime-ok").toFile()
        try {
            assertFalse(ExternalRimeDir.isFallbackToBuiltin(usable, true))
        } finally {
            usable.deleteRecursively()
        }
    }

    // F21 皮肤库根与方案根同进退：外部根可用时为 外部根/skin_library，否则内置。
    @Test fun skinLibraryRootFollowsExternalRoot() {
        val external = java.nio.file.Files.createTempDirectory("rime-ext").toFile()
        try {
            val builtin = File("/tmp/builtin-skins")
            assertEquals(
                File(external, "skin_library"),
                ExternalRimeDir.skinLibraryRootFor(builtin, external),
            )
        } finally {
            external.deleteRecursively()
        }
    }

    @Test fun skinLibraryRootFallsBackWithoutExternalRoot() {
        val builtin = File("/tmp/builtin-skins")
        assertEquals(builtin, ExternalRimeDir.skinLibraryRootFor(builtin, null))
        assertEquals(
            builtin,
            ExternalRimeDir.skinLibraryRootFor(builtin, File("/no/such/dir/xyz123")),
        )
    }
}
