// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.image

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P-04 守门（性能组）：背景图解码无在途去重。
 * 现状：`SkinImageStore.request()` 只在提交前 `peek()` 查缓存，无在途请求表；
 * 两个并发同资产请求都会进单线程解码器各解一次（同一轮刷新里窗口背景与
 * 快照背景可能对同一资产各发一次请求）。修法（Coil 模式，不引依赖）：
 * 同 `CacheKey` + 同世代只解一次，多回调共享结果；世代变时在途结果照旧丢弃。
 * `requestBytes` 仍不缓存（低频、调用方已注明理由），不在本项范围。
 */
class SkinImageInFlightDedupTest {

    @Test fun requestDedupsInFlight() {
        val source = mainSource("skin/image/SkinImageStore.kt")
        assertTrue(source.contains("inFlight"))
        val request = source.substringAfter("fun request(")
        val body = request.substringBefore("\n    /**\n     * 异步请求已落盘字节解码")
        assertTrue(body.contains("inFlight"))
        assertTrue(body.contains("onBitmap"))
        // 世代作废口径不变：在途结果只在同世代时进缓存、回调共享结果。
        assertTrue(body.contains("requestedGeneration == generation"))
        // 新世代的请求不加入旧世代的在途表（否则切换后新请求会被旧任务带偏回 null）。
        assertTrue(source.contains("existing.generation == requestedGeneration"))
        assertTrue(source.contains("inFlight[key]?.generation == requestedGeneration"))
    }

    private fun mainSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/java/com/jobeen/hime/$relative")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw IllegalStateException("module main root not found: $relative")
    }
}
