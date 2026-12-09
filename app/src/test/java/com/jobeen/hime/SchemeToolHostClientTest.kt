// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeHostClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** GitHub 拉取客户端：URL 构造、tree/release/probe 响应解析（不联网）。 */
class SchemeToolHostClientTest {

    @Test
    fun treeUrl_encodesRepoAndBranch() {
        assertEquals(
            "https://api.github.com/repos/owner/repo/git/trees/main?recursive=1",
            SchemeHostClient.treeUrl("owner/repo", "main"),
        )
    }

    @Test
    fun rawUrl_encodesPathSegments() {
        assertEquals(
            "https://raw.githubusercontent.com/owner/repo/main/lua/my%20file.lua",
            SchemeHostClient.rawUrl("owner/repo", "main", "lua/my file.lua"),
        )
    }

    @Test
    fun releasesUrl_pageSizeThirty() {
        assertEquals(
            "https://api.github.com/repos/owner/repo/releases?per_page=30",
            SchemeHostClient.releasesUrl("owner/repo"),
        )
    }

    @Test
    fun parseTree_stripsRootPrefixKeepsBlobs() {
        val json = """
            {"truncated":false,"tree":[
              {"path":"rime-ice/a.schema.yaml","type":"blob","size":10,"sha":"s1"},
              {"path":"rime-ice/lua","type":"tree","sha":"s2"},
              {"path":"other/x.yaml","type":"blob","size":5,"sha":"s3"},
              {"path":"rime-ice/default.yaml","type":"blob","size":7,"sha":"s4"}
            ]}
        """.trimIndent()
        val entries = SchemeHostClient.parseTree(json, "rime-ice")
        assertEquals(listOf("a.schema.yaml", "default.yaml"), entries.map { it.path })
        assertEquals(10L, entries.single { it.path == "a.schema.yaml" }.size)
    }

    @Test
    fun parseTree_truncatedThrows() {
        val json = """{"truncated":true,"tree":[]}"""
        try {
            SchemeHostClient.parseTree(json, "")
            throw AssertionError("expected SchemeHostException")
        } catch (e: SchemeHostClient.SchemeHostException) {
            assertTrue(e.message!!.contains("截断"))
        }
    }

    @Test
    fun parseReleases_onlyZipAssets() {
        val json = """
            [{"tag_name":"v1","assets":[
              {"name":"pkg.zip","browser_download_url":"https://example.invalid/pkg.zip","size":100},
              {"name":"notes.txt","browser_download_url":"https://example.invalid/n.txt","size":10}
            ]}]
        """.trimIndent()
        val releases = SchemeHostClient.parseReleases(json)
        assertEquals(1, releases.size)
        assertEquals("v1", releases.single().tag)
        assertEquals(listOf("pkg.zip"), releases.single().assets.map { it.name })
    }

    @Test
    fun parseProbe_findsSchemeRootsWithSchemaIds() {
        val json = """
            {"truncated":false,"tree":[
              {"path":"a.schema.yaml","type":"blob","size":10,"sha":"s1"},
              {"path":"default.yaml","type":"blob","size":7,"sha":"s2"},
              {"path":"sub/b.schema.yaml","type":"blob","size":9,"sha":"s3"},
              {"path":"README.md","type":"blob","size":3,"sha":"s4"}
            ]}
        """.trimIndent()
        val candidates = SchemeHostClient.parseProbe(json)
        assertEquals(listOf("", "sub"), candidates.map { it.root })
        assertTrue(candidates.single { it.root == "" }.hasDefaultYaml)
        assertEquals(false, candidates.single { it.root == "sub" }.hasDefaultYaml)
    }
}
