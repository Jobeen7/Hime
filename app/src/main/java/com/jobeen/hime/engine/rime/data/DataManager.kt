package com.jobeen.hime.engine.rime.data

import com.jobeen.hime.base.util.appContext
import com.jobeen.hime.data.UserFiles
import com.jobeen.hime.data.manager.SchemeDirs
import java.io.File

object DataManager {
    val sharedDataDir = File(appContext.getExternalFilesDir(null), UserFiles.SHARED_DIR_NAME).also { it.mkdirs() }

    /**
     * 方案目录根：原 user/，现为各方案目录的父目录（多目录模型，
     * Lee 2026-10-25 定）。存量平铺内容首次读取时迁进初始目录。
     * F21：已配置外部根且仍可用时用外部根（[ExternalRimeDirStore]），
     * 否则回落内置根；共享数据（shared/）不受外部根影响。
     */
    val schemeDirsRoot: File
        get() {
            val builtin = File(appContext.getExternalFilesDir(null), UserFiles.SCHEME_DIRS_ROOT_NAME)
            return ExternalRimeDirStore.effectiveRootFile(appContext, builtin).also { it.mkdirs() }
        }

    /**
     * F21：外部根切换后复位迁移守卫——新根首访重跑 [SchemeDirs.ensureMigrated]
     *（迁移幂等：已迁过的根直接返回；新根的平铺存量按同一规则迁进初始目录）。
     */
    fun onExternalRootChanged() {
        userDataDirMigrated = false
    }

    /**
     * F21：皮肤库根与方案根同进退——内置模式为 extFiles/skin_library；
     * 外部根可用时为 外部根/skin_library（[ExternalRimeDir.skinLibraryRootFor]），
     * 切换后皮肤与词库/方案同从新目录读取；外部根不可用时两处一起回落内置。
     * 皮肤库是方案根的孩子，方案根枚举须把它排除（见 [SchemeDirs]）。
     */
    val skinLibraryRoot: File
        get() {
            val extFiles = appContext.getExternalFilesDir(null) ?: appContext.filesDir
            val builtinSkin = File(extFiles, UserFiles.SKIN_LIBRARY_DIR_NAME)
            val configured = ExternalRimeDirStore.configuredRootFile(appContext)
            // S27：皮肤库根与方案根同进退，回落同样显性记账（每进程一次），不静默。
            if (ExternalRimeDir.isFallbackToBuiltin(
                    configured,
                    configured?.let { ExternalRimeDir.isUsableRoot(it) } ?: false,
                )
            ) {
                ExternalRimeDirStore.noteFallbackOnce()
            }
            return ExternalRimeDir.skinLibraryRootFor(
                builtinSkin,
                configured,
            ).also { it.mkdirs() }
        }

    /**
     * 引擎 user 目录 = 根 / 当前目录名。迁移初始化只跑一次（once-guard）：
     * 首次调用跑 [SchemeDirs.ensureMigrated]，成功置位后后续调用只做
     * 标志位检查；迁移未成功（未置位）时下次调用重试，不把失败永久缓存。
     * 注意守卫范围只含迁移初始化：当前目录名每调用仍现读偏好（目录
     * 切换改偏好后必须立即生效，缓存解析结果会冻住切换），目标目录
     * 的 mkdirs 每调用仍跑（目录被删时重建空目录、引擎回落内置 Lite）。
     */
    @Volatile
    private var userDataDirMigrated = false

    val userDataDir: File
        get() {
            val root = schemeDirsRoot
            if (!userDataDirMigrated) {
                synchronized(this) {
                    if (!userDataDirMigrated) {
                        SchemeDirs.ensureMigrated(root)
                        if (SchemeDirs.isMigrated()) userDataDirMigrated = true
                    }
                }
            }
            return File(root, SchemeDirs.currentDirName()).also { it.mkdirs() }
        }
    val prebuiltDataDir = File(sharedDataDir, UserFiles.BUILD_DIR_NAME)
    val stagingDir get() = File(userDataDir, UserFiles.BUILD_DIR_NAME)

}
