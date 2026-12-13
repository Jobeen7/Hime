// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import android.content.Context
import android.net.Uri
import com.jobeen.hime.skin.diag.DiagLog
import java.io.File

/**
 * 诗词提示词包管理（E03 文曲星）。
 *
 * 内置包随 APK 发布（`assets/poetry/`，9 个，见 [BUILTIN_IDS]），
 * 首次启动或版本变化时拷到私有目录 `filesDir/poetry/`；用户导入的
 * 包经设置页文件选择器拷进同一目录（导入前先打开校验：非本格式、
 * 超限或文件名不合法一律拒绝，不落盘）。查询时按启用顺序合并去重。
 *
 * 热路径只读内存映射：包在首次查询前懒加载，之后按文件戳判断是否
 * 重载；加载失败（无包／损坏）返回空表，调用方按“无诗词候选”处理，
 * 绝不抛到输入热路径。目录扫描只在加载时发生，热路径仅一次
 * volatile 读。
 *
 * 文件名一律 ASCII：中文文件名在 Gradle 增量哈希时会被 mojibake
 * 化、使 APK 打包失败；显示名走包内标题字段，不走文件名。
 */
object PoetryStore {

    /** 内置包在 assets 里的目录。 */
    private const val ASSET_DIR = "poetry"

    /** 私有目录名（用户不可见，内置拷出与导入共用）。 */
    private const val PRIVATE_DIR = "poetry"

    private const val MARKER = ".builtin-version"

    /** 内置包集合有变化时手动加一，让老安装能重拷。 */
    private const val PACKS_STAMP = "2"

    /**
     * 9 个内置词包 id（文件名去掉 `.bwx`，与 `assets/poetry/` 一一对应）：
     * 楚辞／对联对子／名句全集／明诗／清朝诗／宋词／俗语／
     * 唐诗／增广贤文。
     */
    val BUILTIN_IDS = listOf(
        "chuci", "duilian", "mingju", "mingshi1000",
        "qingshi1000", "songci1000", "suyu", "tangshi1000", "zengguangxianwen",
    )

    /** 一条跨包命中：包 id + 包标题（候选 comment 展示用）+ 类型 + 正文。 */
    data class Hit(val packId: String, val packTitle: String, val type: Int, val text: String)

    private val packs = ArrayList<PoetryPack>()

    /** 同时载入的包数上限（内置 9 + 用户导入余量）。 */
    const val MAX_PACKS = 32

    @Volatile
    private var loaded = false

    /** 已载入的包标题（按载入顺序，与 [packIds] 一一对应）。 */
    fun packTitles(): List<String> = synchronized(this) { packs.map { it.title } }

    /** 已载入的包 id（按载入顺序）。 */
    fun packIds(): List<String> = synchronized(this) { packs.map { it.name } }

    /** 已载入的包总数（设置页状态展示用）。 */
    fun packCount(): Int = synchronized(this) { packs.size }

    fun isLoaded(): Boolean = loaded

    fun builtinDir(filesDir: File): File = File(filesDir, PRIVATE_DIR)

    /** 内置包是否有随本版 APK 更新；有则重新拷出。 */
    fun syncBuiltin(context: Context) {
        val target = builtinDir(context.filesDir)
        if (!target.exists() && !target.mkdirs()) return
        val version = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName ?: "dev"
        }.getOrDefault("dev")
        val stamp = "$version/$PACKS_STAMP/${BUILTIN_IDS.size}"
        val marker = File(target, MARKER)
        if (marker.isFile && marker.readText().trim() == stamp) return
        // 已下架的内置包：删掉老安装拷出的残留（只删这一个文件，用户
        // 导入的包不动），否则 reloadFromDir 扫目录时会把它重新载入。
        runCatching { File(target, "maozedong${PoetryPack.SUFFIX}").delete() }
        for (id in BUILTIN_IDS) {
            val name = "$id${PoetryPack.SUFFIX}"
            runCatching {
                context.assets.open("$ASSET_DIR/$name").use { input ->
                    File(target, name).outputStream().use { output -> input.copyTo(output) }
                }
            }.onFailure {
                DiagLog.w("poetry", "builtin_copy_failed", mapOf("pack" to id))
            }
        }
        runCatching { marker.writeText(stamp) }
    }

    /**
     * 扫描并载入目录下全部 `.bwx` 包；已在内存里的先关掉。
     * 纯文件操作（除 [onPacksLoaded] 回调外不碰 Android）：单测可直接
     * 用临时目录跑。调用方在 [onPacksLoaded] 里种启用集等偏好。
     */
    fun reloadFromDir(
        dir: File,
        onPacksLoaded: (packIds: List<String>, titles: List<String>) -> Unit = { _, _ -> },
    ) {
        synchronized(this) {
            packs.forEach { runCatching { it.close() } }
            packs.clear()
            val files = runCatching {
                dir.listFiles { file -> file.isFile && file.name.endsWith(PoetryPack.SUFFIX) }
            }.getOrNull() ?: emptyArray()
            for (file in files.sortedBy { it.name }.take(MAX_PACKS)) {
                PoetryPack.open(file)?.let { packs.add(it) }
            }
            loaded = true
            onPacksLoaded(packs.map { it.name }, packs.map { it.title })
            DiagLog.d("poetry", "loaded", mapOf("packs" to packs.size))
        }
    }

    /** 扫描并载入所有包（内置拷出 + 目录扫描 + 启用集播种）。 */
    fun reload(context: Context) {
        syncBuiltin(context)
        reloadFromDir(builtinDir(context.filesDir)) { ids, titles ->
            PoetryPrefs.ensureEnabledSeeded(context, ids, titles)
        }
    }

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            reload(context)
        }
    }

    /**
     * 查一个键，返回合并后的命中（同一条正文只留一次，保持包的先后顺序）。
     * 只看启用的包；调用方传 `enabled`（生产走 [PoetryPrefs.isPackEnabled]）。
     */
    fun query(key: String, enabled: (String) -> Boolean = { true }): List<Hit> {
        if (key.isEmpty()) return emptyList()
        val out = ArrayList<Hit>()
        val seen = HashSet<String>()
        // 锁内只取快照，查询不持锁（重载 IO 也不挡候选路径）。
        val snapshot = synchronized(this) { packs.toList() }
        run {
            for (pack in snapshot) {
                if (!enabled(pack.name)) continue
                for (hit in runCatching { pack.lookup(key) }.getOrDefault(emptyList())) {
                    if (!seen.add(hit.text)) continue
                    out.add(Hit(pack.name, pack.title, hit.type, hit.text))
                }
            }
        }
        return out
    }

    /** 失效缓存（导入／删除成功后由设置页调用；单测复位也用它）。 */
    @Synchronized
    fun invalidate() {
        packs.forEach { runCatching { it.close() } }
        packs.clear()
        loaded = false
    }

    // ---- 导入 ----

    sealed interface ImportResult {
        /** 已导入并启用：id 为包 id（文件名去掉 `.bwx`）。 */
        data class Imported(val id: String) : ImportResult

        /** 不是本格式词包（打不开／键表为空）。 */
        object InvalidPack : ImportResult

        /** 复制失败（读不到选择的文件／写不进私有目录）。 */
        object Failed : ImportResult
    }

    /**
     * 导入文件名清洗：只留 ASCII 安全字符（字母／数字／`_-.`），去路径
     * 分隔符与空白；必须以 `.bwx` 结尾；清洗后空串或只剩后缀返回 null。
     * 显示名一律走包内标题，不走文件名。
     */
    /** 流式拷贝上限：超过 [PoetryPack.MAX_PACK_BYTES] 立即停，不先填满存储。 */
    internal fun copyCapped(input: java.io.InputStream, output: java.io.OutputStream): Boolean {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) return total > 0
            total += n
            if (total > PoetryPack.MAX_PACK_BYTES) return false
            output.write(buf, 0, n)
        }
    }

    fun sanitizeImportName(displayName: String?): String? {
        if (displayName.isNullOrBlank()) return null
        val base = displayName.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = base.filter { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' }
        if (!cleaned.endsWith(PoetryPack.SUFFIX)) return null
        val stem = cleaned.removeSuffix(PoetryPack.SUFFIX)
        if (stem.isEmpty() || stem.any { it.code > 0x7F }) return null
        return cleaned
    }

    /** 打开校验：本格式且至少含一个键。 */
    fun validatePack(file: File): Boolean {
        val pack = PoetryPack.open(file) ?: return false
        pack.close()
        return pack.keyCount > 0
    }

    /**
     * 从文件选择器导入词包：先拷到临时文件、打开校验通过后再落盘到
     * 私有目录（同名覆盖），新包直接启用并重载。失败不落盘、不改启用集。
     */
    fun importPack(context: Context, uri: Uri, displayName: String?): ImportResult {
        val name = sanitizeImportName(displayName)
            ?: "import-${System.currentTimeMillis()}${PoetryPack.SUFFIX}"
        // 内置包 id 不许导入覆盖冒充（同名文件会被当内置包启用）。
        if (name.removeSuffix(PoetryPack.SUFFIX) in BUILTIN_IDS) return ImportResult.InvalidPack
        val dir = builtinDir(context.filesDir)
        if (!dir.exists() && !dir.mkdirs()) return ImportResult.Failed
        val target = File(dir, name)
        val tmp = File(dir, ".$name.tmp")
        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { output -> copyCapped(input, output) }
            } == true && tmp.length() in 1..PoetryPack.MAX_PACK_BYTES
        }.getOrDefault(false)
        if (!copied) {
            runCatching { tmp.delete() }
            return ImportResult.Failed
        }
        if (!validatePack(tmp)) {
            runCatching { tmp.delete() }
            return ImportResult.InvalidPack
        }
        val moved = runCatching { tmp.copyTo(target, overwrite = true); tmp.delete(); true }
            .getOrDefault(false)
        if (!moved) {
            runCatching { tmp.delete() }
            return ImportResult.Failed
        }
        val id = name.removeSuffix(PoetryPack.SUFFIX)
        PoetryPrefs.setPackEnabled(context, id, true)
        reload(context)
        return ImportResult.Imported(id)
    }
}
