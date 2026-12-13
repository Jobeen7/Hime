package com.jobeen.hime.base.ngram

import com.jobeen.hime.R
import com.jobeen.hime.base.net.HttpClientFactory
import com.jobeen.hime.base.net.HttpUtil
import com.jobeen.hime.base.update.DownloadHttpException
import com.jobeen.hime.base.update.DownloadToFile
import com.jobeen.hime.base.update.ResumableAsset
import com.jobeen.hime.base.update.ResumableDownload
import com.jobeen.hime.base.update.ResumeCheckpoint
import com.jobeen.hime.base.util.appContext
import com.jobeen.hime.base.util.mirrorDownloadUrl
import com.jobeen.hime.engine.rime.data.CrossProcessUserDataLock
import com.jobeen.hime.engine.rime.data.DataManager
import com.jobeen.hime.error.DeepErrorMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import timber.log.Timber
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.withLock

@Serializable
data class GramModelManifest(
    val link: String = "",
    val sha256: String = "",
    /** 清单登记的模型大小（字节；P2-1 第二锚。服务端未提供时为 0，仅按 Content-Length 自洽校验） */
    val size: Long = 0L,
)

/**
 * 语法模型最终文件（sharedDataDir 下的 <language>.gram）的跨下载器
 * 安装锁：本下载器与 WanxiangUpdateManager 写的是同一个目标文件，
 * 「rename 安装＋记录写入」临界区必须共用一把锁串行化，否则两路
 * 并发时后到者的记录会对应先到者的文件、更新事务的回滚还会删掉
 * 另一路刚装好的模型。用进程内 ReentrantLock 而非协程 Mutex：
 * WUM 的启动恢复入口是阻塞式普通函数、且全部临界区内都没有挂起
 * 点，普通锁在两种调用上下文里都成立；锁序固定为先 WUM 自己的
 * updateMutex、后本锁，本下载器只持本锁，不存在反序。
 */
internal val gramFileInstallLock = java.util.concurrent.locks.ReentrantLock()

/**
 * 两路大文件下载的进程级共用闸：语法模型单独下载（本文件）与方案
 * 更新（WanxiangUpdateManager，其流程内含约 400 MB 语法模型下载）
 * 写的是同一个目标文件。此前两路各持一把 AtomicBoolean、彼此
 * 不排斥，跨路互斥只靠设置页读 StateFlow 快照判断——快照翻转有
 * 帧级延迟，同帧双击能双双放行、各下一份约 400 MB。闸只有一把：
 * 任一路持有期间另一路入口即被拒（[DownloadResult.BUSY]），互斥
 * 不再依赖界面层时序。
 */
object DownloadGate {
    private val gate = java.util.concurrent.atomic.AtomicBoolean(false)

    /** 抢占下载闸：成功返回 true 并持有至 [release]；已有下载在跑返回 false */
    fun tryAcquire(): Boolean = gate.compareAndSet(false, true)

    fun release() {
        gate.set(false)
    }

    /** 当前是否有任一路下载持有闸（同步读，供界面守门即时判断） */
    val isBusy: Boolean get() = gate.get()
}

/**
 * 词库更新与方案导入事务的交叉互斥闸：更新两路（方案更新、
 * 语法模型单独下载）在入口抢占并持有至整个函数结束；方案导入
 * 事务（[com.jobeen.hime.ui.screen.SchemaSettingsScreen] 的 runImport）
 * 同样在事务入口抢占并持有至事务结束。任一方持有期间另一方
 * 入口即被拒（BUSY/直接返回），从而关掉「导入换位前部署标志
 * 尚未置位」的时间窗：只查 EngineDeployState 关不住导入的
 * 解压/换位阶段——那时部署还没开始，更新却已能把新 dicts
 * 换进随后被导入换位盖回或失败回滚删掉的目标目录。
 * 注意：更新持有本闸期间，换位前的部署复核只读部署状态、
 * 不读本闸（本闸此时正是更新自己持有，读它恒为真）。
 * 切换/管理页部署不持本闸：其部署全程置位 EngineDeployState，
 * 更新入口与换位前复核读部署状态即可覆盖。
 */
object UpdateImportGate {
    // 持有者凭证（非 Boolean）：部署侧的超时/取消/丢弃三路都可能
    // 在等待方之后释放同一把闸，裸 Boolean 的重复释放会在新持有
    // 者刚抢到闸的瞬间把它误清；凭证 CAS 只清自己名下的持有，
    // 他方持有或已释放时误放一律不生效，重复释放同样安全。
    private val holder = java.util.concurrent.atomic.AtomicReference<Any?>()

    /** 抢占交叉闸：成功返回持有凭证（非 null，释放时原样交回），已有对方持有返回 null */
    fun tryAcquire(): Any? {
        val token = Any()
        return if (holder.compareAndSet(null, token)) token else null
    }

    /** 释放交叉闸：凭证与当前持有者一致时才清；凭证为 null 时不做任何事 */
    fun release(token: Any?) {
        if (token != null) holder.compareAndSet(token, null)
    }

    /** 当前是否有更新或导入事务持有交叉闸（同步读，供界面守门即时判断） */
    val isHeld: Boolean get() = holder.get() != null
}

/**
 * 部署进行中是否应挡住词库更新（含超时孤儿仍在后台跑）：
 * 部署作业与更新换位互斥——部署进行中更新换位会撞上部署
 * 的编译读盘，部署失败回滚更会把刚换上的新 dicts 连同目标
 * 目录一起删掉、而偏好仍记新版本。纯函数口径供测试钉住；
 * 无参版读实时状态，供两路下载入口与换位前复核调用。
 */
internal fun deployBlocksUpdate(deployRunning: Boolean, orphanRunning: Boolean): Boolean =
    deployRunning || orphanRunning

internal fun deployBlocksUpdate(): Boolean =
    deployBlocksUpdate(
        com.jobeen.hime.data.manager.EngineDeployState.isRunning(),
        com.jobeen.hime.data.manager.EngineDeployState.isOrphanRunning(),
    )

/**
 * 大文件下载的三态结果：抢闸被拒（已有下载在跑，BUSY）与真正失败
 * （FAILED）严格区分——界面对 BUSY 不得置失败标志（旧实现被拒返回
 * false 被当失败，第一路还在下载、界面却报「下载失败」）。
 */
enum class DownloadResult { SUCCESS, FAILED, BUSY }

/** 一次下载的完成记录（进程级发布）：供页面销毁重进后读回最近一次结果 */
data class DownloadRecord(
    val result: DownloadResult,
    val finishedAtMs: Long,
)

object GramModelDownloader {
    // Grammar models are currently about 400 MB. Keep headroom for upstream
    // growth while refusing unbounded or obviously invalid responses.
    private const val MAX_MODEL_BYTES = 600L * 1024 * 1024
    // 临时文件名必须与 WanxiangUpdateManager 的语法模型下载区分：两者
    // 目标文件同为 sharedDataDir 下的 <language>.gram（如
    // wanxiang-lts-zh-hans.gram），此前共用同一个「目标名 + .part」，
    // 两路下载同时触发时会互相 delete/rename 对方下到一半的文件，
    // 轻则下载失败、重则 rename 校验环节抛未捕获异常崩溃
    private const val PART_SUFFIX = ".gmdl.part"

    // 期望摘要来源：优先上游 RIME-LMDG 的 LTS 发布资产在 GitHub API
    // 中登记的官方 sha256（digest 字段，现查现验、无需发版跟随）；
    // GitHub 查不到时退回清单自带摘要；两者皆无则只走大小/长度
    // 校验放行，不再 fail-closed 拒绝下载（S2）。查询走 base.net
    // 的共享实现（只读 Release 内嵌摘要，见 fetchGithubSha256）。

    // 这些客户端只访问写死的 HTTPS 地址：禁止 https↔http 重定向，
    // 避免全局放开明文后被降级（明文仅供 WebDAV 在用户显式开启后使用）
    private val client = HttpClientFactory.noSslDowngrade()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * 语法模型下载的进程级运行状态、进度与结果：设置页订阅它们决定
     * 按钮与状态文案——页面局部状态随页面销毁丢失，下载由调用方以
     * 应用级作用域启动、页面销毁不中断，重进页面只看局部状态会
     * 误判空闲、重复启动同一下载，进行中的进度与已完成的结果也
     * 无从读回。
     * 状态由跨下载器共用的 [DownloadGate] 驱动：只有抢到闸的调用
     * 才置位/复位，被拒的重复调用（BUSY）不触碰它们，不会把正在
     * 跑的下载假复位、也不会覆盖 [lastResult]。
     */
    private val runningState = kotlinx.coroutines.flow.MutableStateFlow(false)
    val isRunning: kotlinx.coroutines.flow.StateFlow<Boolean> = runningState

    private val progressState = kotlinx.coroutines.flow.MutableStateFlow(0f)

    /** 下载进度 0f..1f（总量未知时为 0f）；非运行期保持初值或上次进度 */
    val progress: kotlinx.coroutines.flow.StateFlow<Float> = progressState

    private val lastResultState =
        kotlinx.coroutines.flow.MutableStateFlow<DownloadRecord?>(null)

    /** 最近一次下载的完成记录（成功/失败与完成时间）；未跑过为 null */
    val lastResult: kotlinx.coroutines.flow.StateFlow<DownloadRecord?> = lastResultState

    private val lastVerifiedState =
        kotlinx.coroutines.flow.MutableStateFlow<Boolean?>(null)

    /**
     * 最近一次成功安装的语法模型是否经过登记摘要校验（P2-2）：
     * true=摘要校验通过；false=两路摘要皆无、只走了大小校验，
     * 界面须如实标“未校验”；null=本进程内尚未经本下载器成功安装过。
     */
    val lastVerified: kotlinx.coroutines.flow.StateFlow<Boolean?> = lastVerifiedState

    /**
     * 下载语法模型。入口第一行抢跨下载器共用的 [DownloadGate]（与
     * 方案更新共用一把，见该类注释），持有到整个函数结束：没有它时
     * 快速双击可同时启动两路下载，两路共用同一个 partial 文件会
     * 互相 delete/覆盖对方下到一半的内容。
     * @return 三态结果：被拒（已有任一路下载在跑）为
     * [DownloadResult.BUSY]，与失败严格区分
     */
    suspend fun download(
        language: String,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): DownloadResult {
        // 路径校验（B-L2）：language 直接拼进目标文件名，未校验时
        // 含 "/" 或 ".." 即可逃出 sharedDataDir 写盘。调用方是应用内
        // 固定语言列表，非法值直接拒单、不触碰任何文件。
        if (!isValidGramLanguage(language)) {
            Timber.w("Invalid ngram model language rejected")
            return DownloadResult.FAILED
        }
        // 交叉守门（先于一切状态置位与文件写入）：部署进行中
        // （含超时孤儿）或导入事务进行中时一律 BUSY，不触碰
        // 运行状态与完成记录——被拒不得表现为失败。锁序固定：
        // 先交叉闸、后 DownloadGate，释放反序；交叉闸被拒时
        // 尚未抢 DownloadGate，无需释放它。
        if (deployBlocksUpdate()) {
            Timber.w("部署进行中，忽略本次语法模型下载调用")
            return DownloadResult.BUSY
        }
        val gateToken = UpdateImportGate.tryAcquire()
        if (gateToken == null) {
            Timber.w("方案导入进行中，忽略本次语法模型下载调用")
            return DownloadResult.BUSY
        }
        // 跨进程文件锁（B-X-1）：与交叉闸同进同出，口径同方案更新入口。
        when (CrossProcessUserDataLock.tryAcquire(DataManager.userDataDir)) {
            CrossProcessUserDataLock.AcquireResult.BUSY -> {
                Timber.w("远端部署持有用户目录锁，忽略本次语法模型下载调用")
                UpdateImportGate.release(gateToken)
                return DownloadResult.BUSY
            }
            CrossProcessUserDataLock.AcquireResult.FAILED -> {
                Timber.w("用户目录锁取锁失败，忽略本次语法模型下载调用")
                UpdateImportGate.release(gateToken)
                return DownloadResult.FAILED
            }
            CrossProcessUserDataLock.AcquireResult.ACQUIRED -> Unit
        }
        try {
            if (!DownloadGate.tryAcquire()) {
                Timber.w("已有大文件下载在进行中，忽略本次语法模型下载调用")
                return DownloadResult.BUSY
            }
            runningState.value = true
            progressState.value = 0f
            try {
                val ok = downloadInternal(language) { downloaded, total ->
                    progressState.value =
                        if (total > 0L) downloaded.toFloat() / total.toFloat() else 0f
                    onProgress(downloaded, total)
                }
                val result = if (ok) DownloadResult.SUCCESS else DownloadResult.FAILED
                lastResultState.value = DownloadRecord(result, System.currentTimeMillis())
                return result
            } finally {
                // 先复位状态再放闸：闸未放时无人能抢入并置位，
                // 不会出现新调用的 true 被本处 false 覆盖
                runningState.value = false
                DownloadGate.release()
            }
        } finally {
            CrossProcessUserDataLock.release()
            UpdateImportGate.release(gateToken)
        }
    }

    private suspend fun downloadInternal(
        language: String,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        val manifest = runCatching {
            GramModelApi.fetchManifest(language)
        }.onFailure {
            Timber.e(it, "Failed to fetch ngram model manifest")
            if (it !is kotlinx.coroutines.CancellationException &&
                it !is HttpUtil.ApiException
            ) {
                HttpUtil.showToast(appContext.getString(R.string.gram_download_failed, DeepErrorMapper.userMessage(appContext, it)))
            }
        }.getOrNull()
            ?: return@withContext false
        val link = manifest.link.trim()
        if (link.isEmpty()) {
            Timber.w("Ngram model manifest has no download link: %s", language)
            return@withContext false
        }
        // 下载链接来自清单服务端：只接受 HTTPS。全局网络配置已放开
        // 明文（供 WebDAV 用户自填地址），不能依赖系统拦截；非 HTTPS
        // 与「无链接」同走 fail-closed 拒绝路径，不新增异常通道。
        if (!link.startsWith("https://")) {
            Timber.w("Ngram model manifest link is not https, refusing download: %s", language)
            return@withContext false
        }

        val target = File(DataManager.sharedDataDir, "$language.gram")
        val partial = File(target.parentFile, target.name + PART_SUFFIX)
        partial.delete()
        // 期望摘要优先 GitHub 登记值（与清单/下载链接不同源，可作
        // 校验锚）；GitHub 查不到时退回清单自带摘要；两者皆无时
        // expectedSha 为空，downloadFile 只走大小/长度校验放行——
        // 不再因拿不到摘要拒绝整个下载（S2：原三层信任锚＋钉死值
        // ＋fail-closed 已拆）
        val expectedSha = pickExpectedSha256(
            manifest.sha256,
            fetchGithubSha256("$language.gram"),
        )
        val manifestSha = normalizeSha256(manifest.sha256)
        if (manifestSha.isNotEmpty() && manifestSha != expectedSha) {
            Timber.w("Ngram manifest sha256 differs from GitHub registry, trusting GitHub")
        }
        // P2-2：两路摘要皆无时只剩大小校验——记可查日志、界面标
        // “未校验”（见 lastVerified）；不恢复 fail-closed 拒绝
        // （S2：钉死值会过期、网络抖动不应升级成装不上），但清
        // 单登记大小须作第二锚传入下载（P2-1）。
        if (expectedSha.isEmpty()) {
            Timber.w("Ngram model has no registered SHA-256, installing with size check only: %s", language)
        }
        if (!downloadFileWithMirror(link, partial, expectedSha, onProgress, expectedSize = manifest.size)) {
            partial.delete()
            return@withContext false
        }

        // 不先删 target 再 rename：.part 与 target 同目录，rename 本身即
        // 原子覆盖，先删会打开「旧模型已删、新模型未就位」的空窗，中途
        // 被杀将无模型可用（与 WanxiangUpdateManager 语法模型落盘同款规避）。
        // rename 在跨下载器安装锁内执行（见 gramFileInstallLock）：与
        // WUM 的语法模型落盘/回滚互斥，避免互相覆盖与记录错位。
        // rename 失败按下载失败处理（记日志、送回续传暂存、返回 false），
        // 不再抛未捕获异常穿透到调用方——旧实现 check() 在任何 try
        // 之外，失败即崩进程且调用方的下载中标志永不复位
        val renamed = gramFileInstallLock.withLock {
            // 换位前复核：下载中途部署启动时，入口守门已拦不住
            // 本次下载；此处是落盘前的最后一道关——部署进行中
            // （含超时孤儿）即放弃安装，半成品由调用方删掉，
            // 现用模型与记录保持旧的自洽状态。检查与 rename 间
            // 无挂起点；本闸（UpdateImportGate）此时由本次下载
            // 自己持有，故此处只读部署状态、不读本闸。
            if (deployBlocksUpdate()) {
                Timber.w("部署进行中，放弃本次语法模型安装")
                false
            } else {
                val ok = partial.renameTo(target)
                // rename 后 fsync 目录，让这次替换在断电后依然成立
                if (ok) syncDirectory(target.parentFile)
                ok
            }
        }
        if (!renamed) {
            Timber.w("Failed to finalize ngram model: %s", target.absolutePath)
            // 改名失败不删半成品：把已下完的 partial 送回续传暂存区并写
            // 已验证检查点，下次直接复用、不重下整份约 400MB；送回失败
            // 才删半成品（旧口径只在送回无路时保留）。
            if (!stashPartialForResume(partial, expectedSha, link, manifest.size)) {
                partial.delete()
            }
            return@withContext false
        }
        val installed = target.isFile && target.length() > 0L
        // P2-2：只在成功安装时记本次是否经过摘要校验，供界面标“未校验”。
        if (installed) lastVerifiedState.value = expectedSha.isNotEmpty()
        installed
    }

    /**
     * 改名失败时把已下完的 [partial] 送回 [ResumableDownload] 的续传暂存区
     * 并写已验证检查点：下次 [downloadFile] 的快路径（已验证＋来源绑定相符，
     * 或期望摘要钉住）直接复用，不重下整包。检查点必须带与下次下载同口径的
     * 来源绑定（[sourceUrl]＋资产名/登记大小/期望摘要）：无期望摘要时自算
     * 摘要只是自洽、不是信任锚，无来源绑定的暂存会被快路径拒绝而重下整包。
     * 送回失败返回 false，调用方再删半成品。
     */
    internal fun stashPartialForResume(
        partial: File,
        expectedSha256: String,
        sourceUrl: String,
        expectedSize: Long = 0L,
    ): Boolean {
        return runCatching {
            val parent = partial.parentFile ?: return false
            val files = ResumableDownload.ResumableFiles(
                parent,
                "${ResumableDownload.stableIdFor(partial)}.resume",
            )
            files.prepare()
            // 暂存区可能留有上轮未下完的 content.part：先清掉再送回整包。
            files.part.delete()
            if (!partial.renameTo(files.part)) {
                partial.copyTo(files.part, overwrite = true)
                partial.delete()
            }
            if (!files.part.isFile || files.part.length() == 0L) return false
            val normalizedSha = expectedSha256.trim().lowercase()
            val sha = normalizedSha.ifEmpty {
                ResumableDownload.digest(files.part, MAX_MODEL_BYTES)
            }
            files.write(
                ResumeCheckpoint(
                    etag = null,
                    total = files.part.length(),
                    verified = true,
                    actualSha256 = sha,
                    // 与 DownloadToFile 的资产口径一致：资产名=目标文件名、
                    // 登记大小非正时按 0、无期望摘要时为 null。
                    sourceKey = ResumableDownload.sourceKeyFor(
                        sourceUrl,
                        ResumableAsset(
                            partial.name,
                            expectedSize.takeIf { it > 0 } ?: 0L,
                            normalizedSha.ifEmpty { null },
                        ),
                    ),
                ),
            )
            true
        }.onFailure {
            Timber.w(it, "Failed to stash ngram model partial for resume")
        }.getOrDefault(false)
    }

    /**
     * 向 GitHub 查 [fileName] 在 LTS 发布中登记的官方 sha256，只读
     * Release 对象内嵌的摘要（共享实现，单次请求）。任何失败（网
     * 络不通、限流、内嵌缺项、结构变化）都返回空串，调用方退回
     * 清单自带摘要，不据此拒绝下载（S2）。
     */
    private suspend fun fetchGithubSha256(fileName: String): String =
        withContext(Dispatchers.IO) {
            com.jobeen.hime.base.net.fetchGithubReleaseEmbeddedDigest(
                client, "amzxyz", "RIME-LMDG", "LTS", fileName,
            )
        }

    /**
     * fsync 目录本体，让其中的 rename 在断电后依然成立（失败只记日志）。
     * 用 Os.open 以只读方式打开目录再 fsync；RandomAccessFile 打开
     * 目录在 Android 上必然失败，不能用它实现。
     */
    private fun syncDirectory(dir: File?) {
        if (dir == null) return
        runCatching {
            val fd = android.system.Os.open(
                dir.absolutePath, android.system.OsConstants.O_RDONLY, 0,
            )
            try {
                android.system.Os.fsync(fd)
            } finally {
                android.system.Os.close(fd)
            }
        }.onFailure { Timber.w(it, "Directory fsync failed: %s", dir) }
    }

    /**
     * 主 URL 失败后试一次国内镜像（E2）：只加 fallback，不改下载
     * 逻辑——单次尝试、大小上限与 SHA 校验都在 [downloadFile] 内
     * 原样走；取消以 CancellationException 穿透，不会走到镜像
     * 尝试；无镜像候选（manifest 链接非 GitHub 形态）时直接返回失败。
     * [client] 仅供单测注入伪造服务端，生产走本对象 [client]。
     */
    internal suspend fun downloadFileWithMirror(
        url: String,
        target: File,
        expectedSha256: String,
        onProgress: (Long, Long) -> Unit,
        client: OkHttpClient = this.client,
        expectedSize: Long = 0L,
    ): Boolean {
        if (downloadFile(url, target, expectedSha256, onProgress, client, expectedSize)) return true
        val mirror = mirrorDownloadUrl(url) ?: return false
        Timber.w("Ngram model download failed on primary URL, retrying via mirror")
        return downloadFile(mirror, target, expectedSha256, onProgress, client, expectedSize)
    }

    /**
     * 下载到 [target]（断点续传 + 完成全量 SHA）：唯一下载实现
     * [DownloadToFile] 的薄封装——强 ETag + 检查点 + Range
     * 续传 + 完成 SHA 全在共享实现内；本函数只做落盘（暂存
     * content.part 改名到目标）与失败提示映射，不再自研全量
     * 重下。失败时暂存区保留供下次续传（调用方只删目标文件，
     * 不动暂存区）；取消以 CancellationException 穿透。
     * 大小上限（600MB）与余量守卫（待下体积＋等体积预留＋32MB
     * 底线）由共享实现承担，与旧实现同口径、只严不松；摘要为
     * 空时只走大小/长度校验放行（旧口径不变）。
     */
    internal suspend fun downloadFile(
        url: String,
        target: File,
        expectedSha256: String,
        onProgress: (Long, Long) -> Unit,
        client: OkHttpClient = this.client,
        expectedSize: Long = 0L,
    ): Boolean {
        val expected = expectedSha256.trim().lowercase()
        if (expected.isNotEmpty() && !expected.matches(Regex("[0-9a-f]{64}"))) {
            Timber.w("Ngram model manifest contains an invalid SHA-256")
            return false
        }
        // P2-1：登记大小作第二锚（与 Content-Length 交叉比对）；
        // 清单未给登记大小时只记日志，不拒下载（S2 口径）。
        if (expectedSize <= 0L) {
            Timber.w("Ngram model download has no registered size, size check skipped: %s", target.name)
        }
        return try {
            val ok = DownloadToFile.download(
                client,
                url,
                target,
                maxBytes = MAX_MODEL_BYTES,
                assetSize = expectedSize.takeIf { it > 0 } ?: 0L,
                expectedSha256 = expected.ifEmpty { null },
                onProgress = onProgress,
            )
            if (!ok) {
                Timber.w("Ngram model download: rename staged download failed")
                return false
            }
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Ngram model download failed")
            // 提示失败不得打断下载结果判定（主机单测亦无 Application 可取提示文案）。
            runCatching {
                val httpCode = (e as? DownloadHttpException)?.code
                if (httpCode != null) {
                    HttpUtil.showToast(appContext.getString(R.string.gram_download_failed_http, httpCode))
                } else if (e.message.orEmpty().contains("checksum mismatch")) {
                    HttpUtil.showToast(appContext.getString(R.string.gram_download_failed_checksum))
                } else if (e.message.orEmpty().contains("Insufficient storage")) {
                    HttpUtil.showToast(appContext.getString(R.string.gram_download_failed, "存储空间不足"))
                } else {
                    HttpUtil.showToast(
                        appContext.getString(
                            R.string.gram_download_failed,
                            DeepErrorMapper.userMessage(appContext, e),
                        ),
                    )
                }
            }
            false
        }
    }


}

private object GramModelApi {
    suspend fun fetchManifest(language: String): GramModelManifest {
        val encoded = java.net.URLEncoder.encode(language, Charsets.UTF_8.name())
        return HttpUtil.get("model/grammar?language=$encoded")
    }
}

/**
 * 语法模型语言名是否可安全拼进目标文件名（B-L2，供单测）：只含
 * 字母数字与 . _ -，不含 ".."、不为 "."／".."、长度有上限。
 * 形如 "wanxiang-lts-zh-hans" 的合法语言名全部通过。
 */
internal fun isValidGramLanguage(language: String): Boolean {
    if (language.isEmpty() || language.length > 64) return false
    if (language == "." || language == ".." || language.contains("..")) return false
    return language.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' }
}

/** 归一化 sha256 文本（可带 "sha256:" 前缀）：合法时返回小写 64 位十六进制，否则空串 */
internal fun normalizeSha256(raw: String?): String {
    val hex = raw?.trim()?.lowercase()?.removePrefix("sha256:") ?: return ""
    return if (hex.matches(Regex("[0-9a-f]{64}"))) hex else ""
}

/**
 * 期望摘要的选取（S2 后口径）：优先 GitHub 登记摘要（独立于清单
 * 服务器，可作校验锚）；GitHub 查不到时退回清单自带摘要；两者
 * 皆无返回空串，调用方只走大小/长度校验放行，不再拒绝下载。
 * 原「钉死摘要兜底＋两者皆无即拒绝」的三层信任锚已拆除：钉死
 * 值必然随上游换包过期，fail-closed 又把网络抖动升级成装不上。
 */
internal fun pickExpectedSha256(
    manifestSha256: String,
    githubSha256: String,
): String =
    normalizeSha256(githubSha256).ifEmpty { normalizeSha256(manifestSha256) }
