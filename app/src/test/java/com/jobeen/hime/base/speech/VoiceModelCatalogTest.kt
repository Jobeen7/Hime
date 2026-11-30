// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceModelCatalogTest {
    @Test fun modelsContainStreaming() { assertTrue(VoiceModelCatalog.MODELS.any { it.streaming }); assertEquals("Paraformer 流式", VoiceModelCatalog.modelById("paraformer-streaming")?.label) }
    @Test fun presetNeedsKey() { assertNull(VoiceModelCatalog.resolvePreset("qwen", null)); assertNull(VoiceModelCatalog.resolvePreset("openai", "  ")); assertEquals("通义千问语音", VoiceModelCatalog.resolvePreset("qwen", "k")?.label) }
    @Test fun unknownNull() { assertNull(VoiceModelCatalog.resolvePreset("nope", "k")); assertNull(VoiceModelCatalog.modelById("nope")) }
    @Test fun onlyZipformerDownloadable() { assertTrue(VoiceModelCatalog.isDownloadable("zipformer-streaming")); assertFalse(VoiceModelCatalog.isDownloadable("sensevoice")); assertFalse(VoiceModelCatalog.isDownloadable("paraformer-streaming")); assertFalse(VoiceModelCatalog.isDownloadable("unknown")); assertEquals(listOf("zipformer-streaming"), VoiceModelCatalog.downloadableModels().map { it.id }) }
    @Test fun shaMatchesCaseInsensitive() { assertTrue(VoiceModelCatalog.shaMatches("A".repeat(64), "a".repeat(64))) }
    @Test fun presetForPluginMapsBuiltins() {
        assertEquals("qwen", VoiceModelCatalog.presetForPlugin("builtin.qwen")?.id)
        assertEquals("doubao", VoiceModelCatalog.presetForPlugin("builtin.doubao")?.id)
        assertEquals("openai", VoiceModelCatalog.presetForPlugin("builtin.openai")?.id)
        assertEquals("siliconflow", VoiceModelCatalog.presetForPlugin("builtin.siliconflow")?.id)
        assertNull(VoiceModelCatalog.presetForPlugin("builtin.nls"))
        assertNull(VoiceModelCatalog.presetForPlugin("builtin.tencent"))
        assertNull(VoiceModelCatalog.presetForPlugin("nope"))
    }
    @Test fun presetsUseRealEndpoints() {
        assertEquals("wss://dashscope.aliyuncs.com/api-ws/v1/inference", VoiceModelCatalog.PRESETS.single { it.id == "qwen" }.endpointTemplate)
        assertEquals("wss://openspeech.bytedance.com/api/v3/sauc/bigmodel_async", VoiceModelCatalog.PRESETS.single { it.id == "doubao" }.endpointTemplate)
        assertEquals("wss://api.openai.com/v1/realtime", VoiceModelCatalog.PRESETS.single { it.id == "openai" }.endpointTemplate)
        assertEquals("https://api.siliconflow.cn/v1/audio/transcriptions", VoiceModelCatalog.PRESETS.single { it.id == "siliconflow" }.endpointTemplate)
        assertFalse(VoiceModelCatalog.PRESETS.any { it.endpointTemplate.contains("example.invalid") })
    }
}
