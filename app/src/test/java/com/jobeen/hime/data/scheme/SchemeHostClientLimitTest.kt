// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import java.io.File
import java.nio.file.Files
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G4-M2：下载与 API 响应均有体积上限。拦截器伪造服务端（不联网），
 * 上限经构造参数注入小值验证行为；生产默认值 64MiB（下载，与词典
 * 同档）/16MiB（tree/releases JSON）。
 */
class SchemeHostClientLimitTest {

    private fun clientReturning(body: ByteArray) = OkHttpClient.Builder()
        .addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/octet-stream".toMediaType()))
                .build()
        }.build()

    @Test
    fun `download over limit throws and removes part file`() {
        val dir = Files.createTempDirectory("scheme-host-limit").toFile()
        try {
            val dest = File(dir, "a.dict.yaml")
            val client = SchemeHostClient(
                clientReturning(ByteArray(2048)),
                maxDownloadBytes = 1024,
            )
            val e = assertThrows(SchemeHostClient.SchemeHostException::class.java) {
                client.downloadRawToFile("owner/repo", "main", "a.dict.yaml", dest)
            }
            assertTrue(e.message!!.contains("过大"))
            assertFalse(File(dir, "a.dict.yaml.part").exists())
            assertFalse(dest.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `download within limit writes file`() {
        val dir = Files.createTempDirectory("scheme-host-limit").toFile()
        try {
            val dest = File(dir, "a.yaml")
            val payload = "x".repeat(512).toByteArray()
            val client = SchemeHostClient(
                clientReturning(payload),
                maxDownloadBytes = 1024,
            )
            client.downloadRawToFile("owner/repo", "main", "a.yaml", dest)
            assertEquals(512L, dest.length())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `api response over limit throws`() {
        val client = SchemeHostClient(
            clientReturning(ByteArray(2048) { ' '.code.toByte() }),
            maxResponseBytes = 1024,
        )
        val e = assertThrows(SchemeHostClient.SchemeHostException::class.java) {
            client.fetchTree("owner/repo", "main", "")
        }
        assertTrue(e.message!!.contains("过大"))
    }

    @Test
    fun `default limits align with dict file cap`() {
        assertEquals(64L * 1024 * 1024, SchemeHostClient.MAX_DOWNLOAD_BYTES)
        assertEquals(16L * 1024 * 1024, SchemeHostClient.MAX_RESPONSE_BYTES)
    }
}
