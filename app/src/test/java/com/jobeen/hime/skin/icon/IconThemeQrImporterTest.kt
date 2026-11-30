/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 来源仓-D/E for Android Contributors
 */
package com.jobeen.hime.skin.icon

import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * C25 二维码导入器测试：由参考实现的 IconThemeQrImporterTest
 * 移植并按 Hime 单码口径改写（无分块收集器；单段码文一次导入）。
 * 保留的语义：工作线程保存、非法不写盘、他类码不写盘、裸旧文档
 * 可导入、信封损坏不写盘、保存失败原样抛出且只写一次、取消不写盘。
 */
class IconThemeQrImporterTest {

    private val theme = HimeIconTheme(
        name = "二维码测试",
        launcherIcon = "feng_tile_cyan",
        icons = mapOf("toolbar.undo" to "search"),
    )

    private fun code(theme: HimeIconTheme = this.theme) = IconThemeQrCodec.encode(theme)

    @Test fun importTextDecodesAndSavesOnWorkerThenReturnsToCaller() = runBlocking {
        val caller = Thread.currentThread()
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { worker ->
            var saved: HimeIconTheme? = null
            val importer = IconThemeQrImporter(worker) {
                assertNotSame(caller, Thread.currentThread())
                saved = it
            }
            assertEquals(theme, importer.importText(code()))
            assertEquals(theme, saved)
            assertSame(caller, Thread.currentThread())
        }
    }

    @Test fun cameraScanImportsAndSaves() = runBlocking {
        val saved = mutableListOf<HimeIconTheme>()
        val importer = IconThemeQrImporter(saveTheme = { saved += it })
        val result = importer.addScan(code())
        assertEquals(IconThemeQrImporter.ScanResult.Imported(theme), result)
        assertEquals(listOf(theme), saved)
    }

    @Test fun wrongTransferTypeDoesNotWrite() = runBlocking {
        val saved = mutableListOf<HimeIconTheme>()
        val importer = IconThemeQrImporter(saveTheme = { saved += it })
        assertEquals(
            IconThemeQrImporter.ScanResult.WrongType("IMEKBTHEME"),
            importer.addScan("IMEKBTHEME:{}"),
        )
        assertTrue(saved.isEmpty())
        assertEquals(
            IconThemeQrImporter.ScanResult.Imported(theme),
            importer.addScan(code()),
        )
        assertEquals(listOf(theme), saved)
    }

    @Test fun invalidScanDoesNotWrite() = runBlocking {
        val importer = IconThemeQrImporter(saveTheme = { fail("Invalid scan must not write") })
        assertEquals(IconThemeQrImporter.ScanResult.Invalid, importer.addScan("not a QR code"))
        assertEquals(IconThemeQrImporter.ScanResult.Invalid, importer.addScan(""))
        assertEquals(IconThemeQrImporter.ScanResult.Invalid, importer.addScan(null))
    }

    @Test fun invalidThemeContentDoesNotWrite() = runBlocking {
        // 槽位未知：校验拒绝，绝不写盘。
        val bad = theme.copy(icons = mapOf("keys.nope" to "mic"))
        val importer = IconThemeQrImporter(saveTheme = { fail("Invalid theme must not write") })
        assertEquals(IconThemeQrImporter.ScanResult.Invalid, importer.addScan(code(bad)))
    }

    @Test fun legacyRawThemeDocumentStillImports() = runBlocking {
        var saved: HimeIconTheme? = null
        val importer = IconThemeQrImporter(saveTheme = { saved = it })
        assertEquals(theme, importer.importText(Json.encodeToString(theme)))
        assertEquals(theme, saved)
    }

    @Test fun malformedEnvelopeNeverWrites() = runBlocking {
        val importer = IconThemeQrImporter(saveTheme = { fail("Invalid envelope must not write") })
        for (raw in listOf("{}", "{\"schema\":\"future\",\"name\":\"legacy-looking\"}")) {
            assertTrue(runCatching { importer.importText(raw) }.isFailure)
        }
    }

    @Test fun saveFailureIsPropagatedWithoutRetryingAnotherDecoder() = runBlocking {
        var writes = 0
        val expected = java.io.IOException("disk full")
        val importer = IconThemeQrImporter(saveTheme = { writes++; throw expected })
        val failure = runCatching { importer.importText(code()) }.exceptionOrNull()
        assertTrue(failure is java.io.IOException)
        assertEquals(expected.message, failure?.message)
        assertEquals(1, writes)
    }

    @Test fun cancellationBeforeWorkerStartsDoesNotDecodeOrSave() = runBlocking {
        val pending = ArrayDeque<Runnable>()
        val worker = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                pending.addLast(block)
            }
        }
        val importer = IconThemeQrImporter(worker) { fail("Cancelled import must not write") }
        val load = async(start = CoroutineStart.UNDISPATCHED) { importer.importText(code()) }
        load.cancel()
        while (pending.isNotEmpty()) pending.removeFirst().run()
        load.join()
        assertTrue(load.isCancelled)
    }
}
