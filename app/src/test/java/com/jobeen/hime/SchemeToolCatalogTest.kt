// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeCatalog
import com.jobeen.hime.data.scheme.SchemeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 内置清单：解析、未知字段容忍、exclude 生效、Release 型识别、git 源构造。 */
class SchemeToolCatalogTest {

    private val json = """
        {
          "entries": [
            {"id":"rime-ice","name":"Ice","host":"github","repo":"owner/rime-ice","branch":"main","type":"git","root":"","exclude":["docs/**"],"synthesizeDefault":false,"schemaList":[],"release":null,"estSize":48,"note":""},
            {"id":"rime-wanxiang","name":"Wanxiang","host":"github","repo":"owner/rime-wanxiang","branch":"main","type":"release","root":"","exclude":[],"synthesizeDefault":false,"schemaList":[],"release":"always","estSize":0,"note":"","unknownFutureField":123},
            {"id":"rime-wubi86","name":"Wubi86","host":"github","repo":"owner/rime-wubi86","branch":"master","type":"git","root":"","exclude":[],"synthesizeDefault":true,"schemaList":["wubi86"],"release":null,"estSize":3,"note":""}
          ]
        }
    """.trimIndent()

    @Test
    fun parse_threeEntriesUnknownFieldTolerated() {
        val entries = SchemeCatalog.parse(json)
        assertEquals(listOf("rime-ice", "rime-wanxiang", "rime-wubi86"), entries.map { it.id })
    }

    @Test
    fun entry_isReleaseAndGitSource() {
        val entries = SchemeCatalog.parse(json)
        assertTrue(entries[1].isRelease())
        assertFalse(entries[0].isRelease())
        val git = entries[0].gitSource()
        assertEquals(SchemeSource.GitRepo("github", "owner/rime-ice", "main", ""), git)
        assertEquals("rime-ice", entries[0].packageDir())
    }

    @Test
    fun entry_filter_appliesExclude() {
        val entry = SchemeCatalog.parse(json)[0]
        val keep = entry.filter()
        assertFalse(keep("docs/readme.yaml"))
        assertTrue(keep("a.schema.yaml"))
    }

    @Test
    fun entry_synthesizeDefaultAndSchemaList() {
        val wubi = SchemeCatalog.parse(json)[2]
        assertTrue(wubi.synthesizeDefault)
        assertEquals(listOf("wubi86"), wubi.schemaList)
    }

    @Test
    fun parse_malformedJson_emptyList() {
        assertTrue(SchemeCatalog.parse("{broken").isEmpty())
        assertTrue(SchemeCatalog.parse("").isEmpty())
    }
}
