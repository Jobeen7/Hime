// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import android.content.Context
import android.util.Log
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 外语学习词库存储（E04）：随包内置英文 CC-CEDICT 词库（`.bge`）的
 * 首次安装 + 只读 mmap 加载 + 查询。
 *
 * 机制取自源实现（只学机制，不复制数据）：
 * - 内置包首次使用时从 assets 拷一份到私有目录，之后不再管；
 * - 用标记文件而不是“文件是否存在”来判定：用户主动删掉内置包时
 *   不该被偷偷补回来；
 * - 安装时先写 `.part`、校验能打开且 magic 正确，再改名落盘。
 *
 * 与源实现不同：Hime 没有下载器（不移植 GlossaryDownloader /
 * GlossaryMirror）。英语包随包内置，不需要下载；日语包的下载源与
 * 许可证未核对（Q35），在核对出可合规分发的许可证之前不提供下载
 * 入口、不加载、不出现。
 *
 * 只接受英语包（`lang == GlossaryPack.LANG_EN`）：非英语包一律跳过，
 * 不冒充可用。查询失败（未加载／包损坏）返回空表，绝不拖垮输入进程。
 */
object GlossaryStore {
    private const val TAG = "glossary"

    /** 词库目录名（filesDir 下）。 */
    const val DIR_NAME = "glossary"

    /** 内置英文词库的资产名（见 `app/src/main/assets/glossary/`）。 */
    const val BUNDLED_EN = "glossary-en-cedict-1.0.bge"

    /** 内置英文词库的 assets 路径。 */
    const val BUNDLED_ASSET_PATH = "glossary/$BUNDLED_EN"

    private const val MARKER_NAME = ".bundled-en"

    @Volatile
    private var pack: GlossaryPack? = null

    @Volatile
    private var loaded = false
    private val lock = Any()

    /** 预加载是否已在跑／已跑过（失败时复位，允许下次触发重试）。 */
    private val preloadStarted = AtomicBoolean(false)

    /** 词库目录（首次访问自动创建）。 */
    fun dataDir(filesDir: File): File =
        File(filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    fun liveFile(dir: File): File = File(dir, BUNDLED_EN)

    /** 是否至少装了一个可用的英语包。 */
    fun ready(): Boolean = loaded && pack != null

    fun entryCount(): Int = pack?.entryCount ?: 0

    /** 查一个词的全部义项；未就绪返回空表。 */
    fun lookupIfReady(word: String): List<GlossaryPack.Sense> {
        val p = pack ?: return emptyList()
        return try {
            p.lookup(word) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    sealed class Status {
        object NotInstalled : Status()
        data class Ready(val entries: Int) : Status()
        data class Corrupt(val reason: String) : Status()
    }

    /**
     * 探查内置包状态：读 live 文件头（只读，不改已加载的实例）。
     * 未安装／不是英语包／打不开，分别报 NotInstalled／Corrupt。
     */
    fun status(filesDir: File): Status {
        pack?.let { return Status.Ready(it.entryCount) }
        val live = liveFile(dataDir(filesDir))
        if (!live.isFile) return Status.NotInstalled
        val probe = GlossaryPack.open(live) ?: return Status.Corrupt("不是有效的 .bge 词库包")
        return try {
            if (probe.lang != GlossaryPack.LANG_EN) {
                Status.Corrupt("不是英语词库包")
            } else {
                Status.Ready(probe.entryCount)
            }
        } catch (e: Exception) {
            Status.Corrupt(e.message ?: e.javaClass.simpleName)
        } finally {
            probe.close()
        }
    }

    /**
     * 内置英文词库安装（纯文件逻辑，可单测）：首次从 assets 拷一份到
     * 私有目录。成功返回 null，否则返回失败原因（给设置页显示）。
     *
     * @param openAsset 资产打开器（生产传 `assets::open`，单测传假实现）。
     */
    fun installBundled(
        openAsset: (String) -> InputStream?,
        dir: File,
    ): String? {
        val marker = File(dir, MARKER_NAME)
        if (marker.isFile) return null
        val target = liveFile(dir)
        if (target.exists()) {
            runCatching { marker.writeText("1") }
            return null
        }
        return runCatching {
            val tmp = File(dir, "$BUNDLED_EN.part")
            val input = openAsset(BUNDLED_ASSET_PATH)
                ?: return "内置词库缺失"
            input.use { src ->
                tmp.outputStream().use { out -> src.copyTo(out) }
            }
            val probe = GlossaryPack.open(tmp)
            if (probe == null || probe.lang != GlossaryPack.LANG_EN) {
                tmp.delete()
                return "内置词库损坏"
            }
            probe.close()
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return "无法写入 $BUNDLED_EN"
            }
            marker.writeText("1")
            Log.i(TAG, "installed bundled pack: $BUNDLED_EN")
            null
        }.getOrElse {
            it.message ?: it.javaClass.simpleName
        }
    }

    /**
     * 后台预加载（最多跑一次，失败可重试）：装内置包 + 打开英语包。
     * 不阻塞调用线程；加载完成前查询一律返回空表，下一次候选帧到达
     * 时学习条自然出现。调用方（设置页开关、学习条更新）只管触发。
     */
    fun preloadAsync(context: Context) {
        if (!preloadStarted.compareAndSet(false, true)) return
        val app = context.applicationContext
        Thread({
            try {
                val dir = dataDir(app.filesDir)
                val err = installBundled({ name -> runCatching { app.assets.open(name) }.getOrNull() }, dir)
                if (err != null) {
                    Log.w(TAG, "install bundled pack failed: $err")
                    preloadStarted.set(false)
                    return@Thread
                }
                synchronized(lock) {
                    if (!loaded) {
                        val p = GlossaryPack.open(liveFile(dir))
                        if (p == null || p.lang != GlossaryPack.LANG_EN) {
                            Log.w(TAG, "bundled pack is broken or not English, skipped")
                            preloadStarted.set(false)
                            return@Thread
                        }
                        pack = p
                        loaded = true
                        Log.i(TAG, "loaded pack: entries=${p.entryCount}")
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "preload failed: ${e.message}")
                preloadStarted.set(false)
            }
        }, "glossary-preload").apply { isDaemon = true }.start()
    }

    /** 仅供单测：复位进程内加载态。 */
    fun resetForTest() {
        synchronized(lock) {
            pack = null
            loaded = false
        }
        preloadStarted.set(false)
    }
}
