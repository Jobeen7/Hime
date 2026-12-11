package com.jobeen.hime.data

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.keyboard.theme.KeyboardTheme
import com.jobeen.hime.data.keyboard.theme.KeyboardThemePresets
import com.jobeen.hime.data.theme.ReadableTheme
import com.jobeen.hime.skin.store.AtomicFiles
import java.io.File
import com.jobeen.hime.base.util.appScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import timber.log.Timber

object ThemeStore {
    private const val THEMES_FILE = "themes.json"
    const val MAX_CUSTOM_THEMES = 20

    /**
     * M-I9 随机主题撤销：单槽备份（落盘 `random-backup.json`，下次随机覆盖，
     * 不进历史栈）。`theme` 是应用随机前的完整配色快照；`skinId`／
     * `packFamilyId` 记当时的生效形态（导入皮肤／包家族／内置主题三选一），
     * 恢复时按皮肤 → 包家族 → 主题 id 顺序重激活，形态已删时回落到
     * `theme` 配色本身。
     */
    @Serializable
    data class RandomBackup(
        val theme: ReadableTheme,
        val skinId: String? = null,
        val packFamilyId: String? = null,
    )

    private const val RANDOM_BACKUP_FILE = "random-backup.json"

    /** 写单槽备份（原子写；失败返回 false，调用方提示重试）。 */
    fun saveRandomBackup(dir: File, backup: RandomBackup): Boolean =
        runCatching {
            AtomicFiles.write(
                File(dir, RANDOM_BACKUP_FILE),
                readableJson.encodeToString(backup).toByteArray(Charsets.UTF_8),
            )
            true
        }.getOrDefault(false)

    /** 读单槽备份；缺失／损坏返回 null（恢复行置灰）。 */
    fun loadRandomBackup(dir: File): RandomBackup? {
        val file = File(dir, RANDOM_BACKUP_FILE)
        if (!file.isFile) return null
        return runCatching {
            readableJson.decodeFromString<RandomBackup>(file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    // themes.json 使用可读的关键字（长 key）与 #AARRGGBB 十六进制颜色，美化排版。
    // 只认这一种现行格式：两代旧格式（长 key+Int 颜色、紧凑短 key）的
    // 三级 fallback 兼容已于清点 S23 拆除——themes.json 只由本 App 自
    // 写，旧格式文件按解析失败处理（保留上一个可用状态，不落盘覆盖）。
    private val readableJson = JsonUtil.lenientPretty

    fun refresh() {
        val file = File(App.themesDir, THEMES_FILE)
        if (!file.isFile) {
            KeyboardThemePresets.setCustomThemes(emptyList())
            return
        }
        val themes = runCatching { file.readText() }.getOrNull()?.let { text ->
            runCatching {
                readableJson.decodeFromString<List<ReadableTheme>>(text)
                    .map { it.toKeyboardTheme() }
            }.getOrNull()
        }
        if (themes == null) {
            // 解析失败（文件损坏/格式不符/读失败）：保留上一个可用状态，
            // 内存不清空、磁盘不覆盖，等下一次 refresh 或保存自然收敛；
            // 旧实现落到 emptyList 会把内存态清零、与磁盘内容不一致
            Timber.w("ThemeStore: failed to parse %s; keeping previous custom themes", THEMES_FILE)
            return
        }
        KeyboardThemePresets.setCustomThemes(
            themes.take(MAX_CUSTOM_THEMES).map { it }
        )
    }

    /**
     * 直接导入主题。
     * 相同 id 的主题会被原位替换；槽位未满（含已有同 id 替换）时返回 true。
     */
    fun import(theme: KeyboardTheme): Boolean {
        val current = KeyboardThemePresets.customThemes.toMutableList()
        val existingIndex = current.indexOfFirst { it.id == theme.id }
        when {
            existingIndex >= 0 -> current[existingIndex] = theme
            current.size < MAX_CUSTOM_THEMES -> current.add(theme)
            else -> return false
        }
        applyCustomThemes(current)
        return true
    }

    /** 覆盖指定槽位的用户主题。 */
    fun overwrite(index: Int, theme: KeyboardTheme) {
        val current = KeyboardThemePresets.customThemes.toMutableList()
        if (index in current.indices) {
            current[index] = theme
        } else {
            current.add(theme)
        }
        applyCustomThemes(current)
    }

    /**
     * 批量删除的失败汇总（§3.2-8）：删成的 id 与请求里找不到的 id
     * 分开列，调用方（确认对话框后的删除动作）按此向用户汇总
     * “删了 N 个、M 个失败”，失败不抛错、不中断其余删除。
     */
    data class BatchDeleteResult(
        val deletedIds: List<String>,
        val notFoundIds: List<String>,
    )

    /**
     * 纯函数：对给定的自定义主题列表算一次批量删除的结果。不触
     * Presets/App，可在主机 JVM 单测里验证（见 ThemeStoreDeleteTest）。
     * 只删列表里的自定义主题：内置／风景／主题包主题从不在
     * customThemes 里，请求删它们只进 [BatchDeleteResult.notFoundIds]。
     * 请求去重后按请求顺序删，剩余列表保持原顺序。
     */
    fun computeBatchDelete(
        current: List<KeyboardTheme>,
        ids: Collection<String>,
    ): Pair<List<KeyboardTheme>, BatchDeleteResult> {
        val requested = ids.distinct()
        val requestedSet = requested.toSet()
        val remaining = current.filter { it.id !in requestedSet }
        val currentIds = current.map { it.id }.toSet()
        val deletedIds = requested.filter { it in currentIds }
        val deletedSet = deletedIds.toSet()
        val notFoundIds = requested.filter { it !in deletedSet }
        return remaining to BatchDeleteResult(deletedIds, notFoundIds)
    }

    /**
     * 逐个删：删一个自定义主题。返回 false 表示该 id 不在自定义
     * 主题里（无事发生）；内置主题结构上删不到（见 computeBatchDelete）。
     * 破坏性操作：调用方删除前必须先弹确认 UI，本函数自身不弹 UI。
     * 落盘复用既有 [applyCustomThemes] 通道（原子写＋FIFO 单线程）。
     * 若删的是当前生效主题，[KeyboardTheme.byId] 会回落到默认主题，
     * 不崩；调用方应在确认前先提示“正在使用的主题将被换回默认”。
     */
    fun delete(id: String): Boolean {
        val (remaining, result) = computeBatchDelete(
            KeyboardThemePresets.customThemes, listOf(id),
        )
        if (result.deletedIds.isEmpty()) return false
        applyCustomThemes(remaining)
        return true
    }

    /**
     * 多选删除：一次删多个自定义主题，返回失败汇总。空请求不写盘。
     * 其余口径同 [delete]（确认 UI 由调用方负责、落盘复用既有通道、
     * 生效主题被删时回落默认主题）。
     */
    fun deleteAll(ids: Collection<String>): BatchDeleteResult {
        val (remaining, result) = computeBatchDelete(
            KeyboardThemePresets.customThemes, ids,
        )
        if (result.deletedIds.isEmpty()) return result
        applyCustomThemes(remaining)
        return result
    }

    /** 落盘串行：写 tmp 与 rename 在同一把锁内整体执行，防并发写交错 */
    private val writeMutex = Mutex()

    /**
     * 落盘单线程通道（D-M9）：保存是用户节奏的低频操作，但两次快速
     * 保存仍须按调用顺序落盘。旧实现在 Dispatchers.IO 多线程池上
     * launch，只靠 writeMutex 串行临界区——launch 的执行顺序本身
     * 不保证，后保存的协程可先跑、旧快照后写覆盖新主题。单线程
     * 通道保证 FIFO：先 launch 的先写完。
     */
    private val writeDispatcher = Dispatchers.IO.limitedParallelism(1)

    private fun applyCustomThemes(themes: List<KeyboardTheme>) {
        KeyboardThemePresets.setCustomThemes(themes.take(MAX_CUSTOM_THEMES))
        val snapshot = themes.map { ReadableTheme.from(it) }
        // 文件写放 IO 线程，避免阻塞主线程
        appScope.launch(writeDispatcher) {
            val file = File(App.themesDir, THEMES_FILE)
            try {
                // 原子写：锁内先写临时文件再 rename，进程在写一半时被杀
                // 不会留下截断的 themes.json（writeText 直写会丢全部自
                // 定义主题）；原「写入序号＋比序号作废旧快照」装置已于
                // 清点 S23 一并拆除——保存是用户节奏的低频操作，锁串行
                // 后完成顺序即调用顺序，不存在旧覆盖新的窗口
                writeMutex.withLock {
                    val tmp = File(App.themesDir, "$THEMES_FILE.tmp")
                    tmp.writeText(readableJson.encodeToString(snapshot))
                    check(tmp.renameTo(file)) { "rename themes file failed" }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 落盘失败不得静默吞掉（D-M9）：旧实现 runCatching 全吞，
                // 内存以为新主题已保存、磁盘仍是旧主题，下次启动悄悄
                // 回到旧主题。大声记日志，并把内存从磁盘重读回来——
                // 磁盘仍是旧内容，内存与磁盘重新一致。
                Timber.e(e, "ThemeStore: failed to persist custom themes")
                refresh()
            }
        }
    }
}