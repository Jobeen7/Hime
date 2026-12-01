// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AsrVendorRegistryTest {

    private val allSixPlugins = setOf(
        "builtin.doubao", "builtin.nls", "builtin.tencent",
        "builtin.qwen", "builtin.openai", "builtin.siliconflow",
    )

    @Test fun registryHas21Vendors() {
        assertEquals(21, AsrVendorRegistry.descriptors.size)
        assertEquals(21, AsrVendorRegistry.ordered().size)
        assertEquals(14, AsrVendorRegistry.cloudVendors().size)
        assertEquals(7, AsrVendorRegistry.localVendors().size)
        // id 唯一、order 0..20 连续唯一。
        assertEquals(21, AsrVendorRegistry.descriptors.map { it.id }.toSet().size)
        assertEquals((0..20).toList(), AsrVendorRegistry.ordered().map { it.order })
    }

    @Test fun registryMatchesQ31Split() {
        // Q31：以代码为准，云端 14 + 本地 7（README 称 18 个滞后）。
        assertEquals(
            listOf(
                "siliconflow", "volc", "elevenlabs", "openai", "openrouter",
                "dashscope", "deepseek", "gemini", "mimo", "tencent",
                "soniox", "stepaudio", "zhipu", "cohere",
            ),
            AsrVendorRegistry.cloudVendors().map { it.id },
        )
        assertEquals(
            listOf(
                "sensevoice", "funasr_nano", "qwen3_asr", "parakeet",
                "giga_am", "firered_asr", "x_asr",
            ),
            AsrVendorRegistry.localVendors().map { it.id },
        )
    }

    @Test fun findByIdIsCaseInsensitiveAndAliasAware() {
        assertEquals("volc", AsrVendorRegistry.findById("VOLC")?.id)
        assertEquals("openrouter", AsrVendorRegistry.findById("open_router")?.id)
        assertEquals("mimo", AsrVendorRegistry.findById("mimo_asr")?.id)
        assertEquals("funasr_nano", AsrVendorRegistry.findById("funasr")?.id)
        assertEquals("qwen3_asr", AsrVendorRegistry.findById("qwen_asr")?.id)
        assertEquals("qwen3_asr", AsrVendorRegistry.findById("qwen3asr")?.id)
        assertEquals("parakeet", AsrVendorRegistry.findById("nemo_parakeet")?.id)
        assertEquals("giga_am", AsrVendorRegistry.findById("gigaam")?.id)
        assertEquals("firered_asr", AsrVendorRegistry.findById("telespeech")?.id)
        assertEquals("x_asr", AsrVendorRegistry.findById("x-asr")?.id)
        assertEquals("x_asr", AsrVendorRegistry.findById("paraformer")?.id)
        assertEquals("stepaudio", AsrVendorRegistry.findById("step_audio")?.id)
        assertEquals("stepaudio", AsrVendorRegistry.findById("stepfun")?.id)
        assertNull(AsrVendorRegistry.findById("nope"))
        assertNull(AsrVendorRegistry.findById(null))
    }

    @Test fun fiveConnectedVendorsViaSixPlugins() {
        // 6 个内置插件对应 5 个注册表供应商：nls 与 qwen 同属 dashscope。
        val connected = AsrVendorRegistry.connectedVendorIds(
            installedPluginIds = allSixPlugins,
            secretsMissingPluginIds = emptySet(),
            readyLocalModelIds = emptySet(),
        )
        assertEquals(
            setOf("volc", "dashscope", "tencent", "openai", "siliconflow"),
            connected,
        )
        // dashscope 经任一阿里云插件接通：只装 nls 也算已接。
        assertTrue(
            AsrVendorRegistry.connectedVendorIds(
                installedPluginIds = setOf("builtin.nls"),
                secretsMissingPluginIds = emptySet(),
                readyLocalModelIds = emptySet(),
            ).contains("dashscope"),
        )
        assertTrue(
            AsrVendorRegistry.connectedVendorIds(
                installedPluginIds = setOf("builtin.qwen"),
                secretsMissingPluginIds = emptySet(),
                readyLocalModelIds = emptySet(),
            ).contains("dashscope"),
        )
    }

    @Test fun installedButKeyMissingIsNeedsKeyNotAvailable() {
        val rows = AsrVendorRegistry.vendorRows(
            installedPluginIds = setOf("builtin.openai"),
            secretsMissingPluginIds = setOf("builtin.openai"),
            readyLocalModelIds = emptySet(),
        )
        assertEquals(
            AsrVendorAvailability.NEEDS_KEY,
            rows.single { it.id == "openai" }.availability,
        )
        assertFalse(
            AsrVendorRegistry.connectedVendorIds(
                installedPluginIds = setOf("builtin.openai"),
                secretsMissingPluginIds = setOf("builtin.openai"),
                readyLocalModelIds = emptySet(),
            ).contains("openai"),
        )
        // dashscope 双插件：一端缺密钥、另一端密钥齐全仍算已接。
        assertEquals(
            AsrVendorAvailability.AVAILABLE,
            AsrVendorRegistry.vendorRows(
                installedPluginIds = setOf("builtin.nls", "builtin.qwen"),
                secretsMissingPluginIds = setOf("builtin.nls"),
                readyLocalModelIds = emptySet(),
            ).single { it.id == "dashscope" }.availability,
        )
    }

    @Test fun unconnectedVendorsAreSixteenAndHonest() {
        val unconnected = AsrVendorRegistry.unconnectedRows(
            installedPluginIds = allSixPlugins,
            secretsMissingPluginIds = emptySet(),
            readyLocalModelIds = emptySet(),
        )
        // 21 项 − 已接 5 项（6 插件对应 5 供应商）＝ 16 项未接通。
        assertEquals(16, unconnected.size)
        assertTrue(unconnected.all {
            it.availability == AsrVendorAvailability.NOT_CONNECTED ||
                it.availability == AsrVendorAvailability.MODEL_NOT_DOWNLOADED
        })
        // 未接云端 9 项不写能力，不冒充可用。
        assertTrue(
            AsrVendorRegistry.cloudVendors()
                .filter { it.id !in setOf("volc", "dashscope", "tencent", "openai", "siliconflow") }
                .all { it.capabilities.isEmpty() && it.pluginIds.isEmpty() },
        )
        // 未装任何插件时 14 云端全未接通。
        assertEquals(
            14,
            AsrVendorRegistry.unconnectedRows(
                installedPluginIds = emptySet(),
                secretsMissingPluginIds = emptySet(),
                readyLocalModelIds = emptySet(),
            ).count { it.kind == AsrVendorKind.CLOUD },
        )
    }

    @Test fun localVendorsNeedReadyModel() {
        val rows = AsrVendorRegistry.vendorRows(
            installedPluginIds = emptySet(),
            secretsMissingPluginIds = emptySet(),
            readyLocalModelIds = setOf("sensevoice"),
        )
        assertEquals(
            AsrVendorAvailability.AVAILABLE,
            rows.single { it.id == "sensevoice" }.availability,
        )
        assertEquals(
            AsrVendorAvailability.MODEL_NOT_DOWNLOADED,
            rows.single { it.id == "giga_am" }.availability,
        )
    }

    @Test fun vendorRowsCoverAll21InOrder() {
        val rows = AsrVendorRegistry.vendorRows(emptySet(), emptySet(), emptySet())
        assertEquals(21, rows.size)
        assertEquals((0..20).toList(), rows.map { it.order })
        assertEquals(AsrVendorRegistry.ordered().map { it.id }, rows.map { it.id })
    }

    @Test fun localCatalogHasSevenEntriesNoneDownloadable() {
        assertEquals(7, AsrLocalModelCatalog.all().size)
        assertEquals(
            listOf(
                "sensevoice", "funasr_nano", "qwen3_asr", "parakeet",
                "giga_am", "firered_asr", "x_asr",
            ),
            AsrLocalModelCatalog.all().map { it.vendorId },
        )
        // Q34：下载源均未核对，一律不可下载、不虚构地址。
        assertTrue(AsrLocalModelCatalog.all().all { !it.downloadSourceVerified })
        assertTrue(AsrLocalModelCatalog.all().all { it.downloadUrl == null })
        assertTrue(AsrLocalModelCatalog.all().all { !AsrLocalModelCatalog.isDownloadable(it.modelId) })
        assertTrue(AsrLocalModelCatalog.downloadableModels().isEmpty())
        assertFalse(AsrLocalModelCatalog.isDownloadable("zipformer-streaming"))
        assertNull(AsrLocalModelCatalog.entryFor("nope"))
        assertEquals("giga_am", AsrLocalModelCatalog.entryFor("giga_am")?.modelId)
    }

    @Test fun localCatalogStatusOf() {
        assertEquals(
            AsrVendorAvailability.AVAILABLE,
            AsrLocalModelCatalog.statusOf("sensevoice", setOf("sensevoice")),
        )
        assertEquals(
            AsrVendorAvailability.MODEL_NOT_DOWNLOADED,
            AsrLocalModelCatalog.statusOf("giga_am", emptySet()),
        )
        assertEquals(
            AsrVendorAvailability.MODEL_NOT_DOWNLOADED,
            AsrLocalModelCatalog.statusOf(null, emptySet()),
        )
    }

    @Test fun localCatalogMatchesRegistryLocalIds() {
        assertEquals(
            AsrVendorRegistry.localVendors().map { it.localModelId }.toSet(),
            AsrLocalModelCatalog.all().map { it.modelId }.toSet(),
        )
    }
}
