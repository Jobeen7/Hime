/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 */
package com.jobeen.hime.skin.icon

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 图标主题二维码导入器（C25，B1.6）。
 *
 * 由参考实现的 IconThemeQrImporter 移植并按 Hime 单码口径改写：
 * Hime 扫码是单次 ScanContract 回调（见主题页既有扫码），没有
 * 多帧分块采集；故本导入器一次只处理一段完整码文，不设分块
 * 收集器。保留参考实现的关键语义：解码与写盘在 IO 线程、取消
 * 时不解码不写盘、保存失败原样抛出且不换另一种解码重试、
 * 非法码文绝不写盘。
 */
class IconThemeQrImporter(
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val saveTheme: (HimeIconTheme) -> Unit,
) {
    sealed interface ScanResult {
        /**
         * M-I4：非法码携带原因（`IconThemeDiagException` 的 template/args；
         * 无原因时 template 为 null，调用方显示笼统无效）。
         */
        data class Invalid(val template: Int? = null, val args: List<Any> = emptyList()) : ScanResult
        data class WrongType(val type: String) : ScanResult
        data class Imported(val theme: HimeIconTheme) : ScanResult
    }

    private val mutex = Mutex()

    /** 相机扫到一段码文：非法 → Invalid（带校验原因）；他类 Hime 码 → WrongType；成功 → Imported。 */
    suspend fun addScan(raw: String?): ScanResult = mutex.withLock {
        withContext(dispatcher) {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return@withContext ScanResult.Invalid()
            if (text.startsWith("IMEKBTHEME:")) {
                return@withContext ScanResult.WrongType("IMEKBTHEME")
            }
            if (text.startsWith("HIME") && text.contains(":") &&
                !text.startsWith(IconThemeQrCodec.PREFIX)
            ) {
                return@withContext ScanResult.WrongType(text.substringBefore(":"))
            }
            // M-I4：解码／校验失败的原因不丢弃——Diag 异常带 template/args
            // 进 Invalid，调用方如实报错（是“码不对”“版本不对”还是“映射非法”）。
            try {
                ScanResult.Imported(decodeAndSave(text))
            } catch (e: CancellationException) {
                throw e
            } catch (e: IconThemeDiagException) {
                ScanResult.Invalid(e.template, e.args)
            } catch (e: Exception) {
                ScanResult.Invalid()
            }
        }
    }

    /** 直接导入一段码文（粘贴码字入口）：失败抛 IllegalArgumentException。 */
    suspend fun importText(raw: String): HimeIconTheme = mutex.withLock {
        withContext(dispatcher) { decodeAndSave(raw) }
    }

    private suspend fun decodeAndSave(raw: String): HimeIconTheme {
        currentCoroutineContext().ensureActive()
        // 先解码信封／裸文档，再校验主题合法性；校验失败不写盘。
        // 失败只抛一次，不换另一种格式重试（参考实现同口径）。
        val theme = IconThemeQrCodec.decode(raw).normalized()
        currentCoroutineContext().ensureActive()
        val error = theme.validate(
            launcherSlugs = com.jobeen.hime.ui.theme.LauncherIcon.SLUGS.toSet(),
            knownMaterialNames = MaterialSymbols.NAMES.keys,
        )
        if (error != null) throw IconThemeDiagException(error.template, error.args)
        saveTheme(theme)
        return theme
    }
}
