// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 模糊音分组派生与补丁文本。 */
class FuzzyGroupsTest {

    @Test fun groupedVariants() {
        assertTrue(FuzzySound.variantsFor("zhi", setOf("z_zh")).contains("zi"))
        assertTrue(FuzzySound.variantsFor("zi", setOf("z_zh")).contains("zhi"))
        assertTrue(FuzzySound.variantsFor("fan", setOf("an_ang")).contains("fang"))
        assertTrue(FuzzySound.variantsFor("fang", setOf("an_ang")).contains("fan"))
        assertTrue(FuzzySound.variantsFor("xin", setOf("in_ing")).contains("xing"))
    }

    @Test fun disabledGroupNoVariant() {
        assertTrue(FuzzySound.variantsFor("zhi", setOf("c_ch")).isEmpty())
        assertTrue(FuzzySound.variantsFor("hello", FuzzySound.GROUP_IDS.toSet()).none { it == "hello" })
    }

    @Test fun normalizeStillIdentity() {
        assertEquals("zhuang", FuzzySound.normalize("Zhuang"))
        assertTrue(FuzzySound.candidatesFor("zhuang").contains("zuang"))
        assertFalse(FuzzySound.candidatesFor("").isNotEmpty())
    }

    @Test fun patchBlockUsesFuzz() {
        val lines = FuzzyPatch.algebraLines(setOf("z_zh"))
        assertEquals(2, lines.size)
        assertTrue(lines.all { it.startsWith("fuzz/") })
        val block = FuzzyPatch.block(setOf("z_zh"))
        assertTrue(block.contains("\"speller/algebra\":"))
        assertTrue(block.contains(FuzzyPatch.BEGIN))
    }

    @Test fun patchInsertAndRemove() {
        val existing = "patch:\n  schema_list:\n    - schema: wanxiang\n"
        val patched = FuzzyPatch.applyToCustomYaml(existing, setOf("z_zh"))
        assertTrue(patched.contains("schema_list:"))
        assertTrue(patched.contains("\"speller/algebra\":"))
        // 空组清块不删 schema_list
        val cleared = FuzzyPatch.applyToCustomYaml(patched, emptySet())
        assertFalse(cleared.contains("speller/algebra"))
        assertTrue(cleared.contains("schema_list:"))
        // 无 patch 段新建
        val fresh = FuzzyPatch.applyToCustomYaml(null, setOf("z_zh"))
        assertTrue(fresh.startsWith("patch:"))
        assertTrue(fresh.contains("\"speller/algebra\":"))
    }
}
