// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeFilter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 过滤器：全局黑名单、隐藏路径、others/ 只留 yaml、应用自有文件、exclude glob。 */
class SchemeToolFilterTest {

    @Test
    fun keep_schemeFilesPass() {
        assertTrue(SchemeFilter.keep("wanxiang.schema.yaml"))
        assertTrue(SchemeFilter.keep("lua/helper.lua"))
        assertTrue(SchemeFilter.keep("dicts/base.dict.yaml"))
        assertTrue(SchemeFilter.keep("default.yaml"))
    }

    @Test
    fun keep_blacklistedDirsRejected() {
        assertFalse(SchemeFilter.keep(".github/workflows/ci.yml"))
        assertFalse(SchemeFilter.keep(".git/config"))
        assertFalse(SchemeFilter.keep("build/generated.yaml"))
        assertFalse(SchemeFilter.keep("docs/readme.yaml"))
        assertFalse(SchemeFilter.keep("test/case.yaml"))
        assertFalse(SchemeFilter.keep("sync/state.yaml"))
    }

    @Test
    fun keep_blacklistedFilesRejected() {
        assertFalse(SchemeFilter.keep("cover.png"))
        assertFalse(SchemeFilter.keep("a/b.jpg"))
        assertFalse(SchemeFilter.keep("pack.zip"))
        assertFalse(SchemeFilter.keep("README.md"))
        assertFalse(SchemeFilter.keep("LICENSE"))
        assertFalse(SchemeFilter.keep(".gitignore"))
        assertFalse(SchemeFilter.keep("user.dict.userdb"))
        assertFalse(SchemeFilter.keep("setup.sh"))
    }

    @Test
    fun keep_hiddenPathsRejected() {
        assertFalse(SchemeFilter.keep(".hidden/x.yaml"))
        assertFalse(SchemeFilter.keep("a/.hidden.yaml"))
        assertFalse(SchemeFilter.keep(".hime-scheme.json"))
    }

    @Test
    fun keep_othersOnlyYaml() {
        assertTrue(SchemeFilter.keep("others/extra.yaml"))
        assertFalse(SchemeFilter.keep("others/extra.txt"))
        assertFalse(SchemeFilter.keep("others/extra.lua"))
    }

    @Test
    fun keep_appOwnedFilesRejected() {
        assertFalse(SchemeFilter.keep("default.custom.yaml"))
        assertFalse(SchemeFilter.keep(".hime-history.json"))
        assertFalse(SchemeFilter.keep(".hime-sources.json"))
        assertFalse(SchemeFilter.keep(".staging/x.yaml"))
        assertFalse(SchemeFilter.keep(".backup-20261209-000000/x.yaml"))
    }

    @Test
    fun keep_excludeGlob starIsSingleSegment() {
        val exclude = listOf("lua/*.lua")
        assertFalse(SchemeFilter.keep("lua/a.lua", exclude))
        assertTrue(SchemeFilter.keep("lua/sub/a.lua", exclude))
    }

    @Test
    fun keep_excludeGlob doubleStarCrossesLevels() {
        val exclude = listOf("lua/**")
        assertFalse(SchemeFilter.keep("lua/a.lua", exclude))
        assertFalse(SchemeFilter.keep("lua/sub/deep/a.lua", exclude))
        assertTrue(SchemeFilter.keep("dicts/a.dict.yaml", exclude))
    }

    @Test
    fun keep_excludeGlob noSlashMatchesBasename() {
        val exclude = listOf("*.txt")
        assertFalse(SchemeFilter.keep("a/b/c.txt", exclude))
        assertTrue(SchemeFilter.keep("a/b/c.yaml", exclude))
    }
}
