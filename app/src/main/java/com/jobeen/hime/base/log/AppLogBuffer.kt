package com.jobeen.hime.base.log

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AppLogEntry(
    val time: String,
    val priority: Int,
    val tag: String,
    val message: String,
    val seq: Long = 0L,
)

/**
 * 日志页的条目缓冲：只收本进程经 Timber 打出的条目（BufferTree）。
 * 崩溃记录不在这里：未捕获异常由 CrashTrap 单点落盘（双捕获并行
 * 已于清点 S9 收敛，避免一次崩溃两份记录、且本缓冲旧支用的
 * Log.getStackTraceString 在某些 cause 下会返回空串）；logcat 子
 * 进程读取器一并拆除（调试期设施，曾把日志页刷满系统帧率警告，
 * debug 调试有 adb logcat 可用）。
 */
object AppLogBuffer {
    private const val MAX_ENTRIES = 1000
    private val lock = Any()
    private val formatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val _entries = MutableStateFlow<List<AppLogEntry>>(emptyList())

    // 无收集者时不逐条复制全表发布，只标脏；有人读 entries 时
    // 先补发一份最新快照，读到的内容与逐条发布时一致。
    private var snapshotDirty = false
    internal var snapshotPublishCount = 0
        private set

    val entries: StateFlow<List<AppLogEntry>>
        get() {
            synchronized(lock) {
                if (snapshotDirty) publishSnapshotLocked()
            }
            return _entries.asStateFlow()
        }

    private fun publishSnapshotLocked() {
        _entries.value = ArrayList(buffer)
        snapshotDirty = false
        snapshotPublishCount++
    }

    /**
     * 条目存储的唯一事实来源：环形缓冲（全部访问都在 [lock] 内）。
     * 原实现每条日志都对整表做 `+ entry` 复制再 takeLast——两次全表
     * 分配；改为 deque 后追加/逐出是 O(1)，发布快照时拷一份给
     * StateFlow（内容不可变；无收集者时只标脏、读时补发，不逐条复制）。
     */
    private val buffer = ArrayDeque<AppLogEntry>()
    private var installed = false
    private var nextSeq = 0L

    /**
     * 自安装以来丢弃的缓冲条目：溢出（满 1000 条时丢最旧）与
     * 相邻去重分开计。只记数字，不写盘、不阻塞调用方；导出时
     * 由 diagnostic.txt 打印（断口即证丢弃）。不清零（clear()
     * 只清缓冲，不抹丢弃历史）。
     */
    private var overflowDropped = 0L
    private var dedupDropped = 0L

    /** 丢弃计数：（溢出， 相邻去重）。 */
    fun droppedCounts(): Pair<Long, Long> = synchronized(lock) {
        overflowDropped to dedupDropped
    }

    fun install(context: android.content.Context, enableLogging: Boolean = true) {
        synchronized(lock) {
            if (installed) return
            installed = true
            if (enableLogging) {
                Timber.plant(BufferTree())
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
            snapshotDirty = false
        }
    }

    private class BufferTree : Timber.Tree() {
        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            val fullMessage = if (t == null) message else "$message\n${Log.getStackTraceString(t)}"
            val entry = AppLogEntry(
                time = synchronized(formatter) { formatter.format(Date()) },
                priority = priority,
                tag = tag ?: "APP",
                message = fullMessage,
            )
            appendEntry(entry)
        }
    }

    /**
     * 入队（internal：单测直接驱动，验证溢出/去重计数与 seq 断口；
     * 生产唯一调用方是 [BufferTree]）。
     */
    internal fun appendEntry(entry: AppLogEntry) {
        synchronized(lock) {
            // 相邻去重与上限裁剪口径与原实现一致，只是载体换成环形缓冲
            if (buffer.lastOrNull()?.let {
                    it.priority == entry.priority && it.tag == entry.tag && it.message == entry.message
                } == true) {
                dedupDropped++
                return
            }
            val sequenced = entry.copy(seq = nextSeq++)
            if (buffer.size >= MAX_ENTRIES) {
                buffer.removeFirst()
                overflowDropped++
            }
            buffer.addLast(sequenced)
            if (_entries.subscriptionCount.value > 0) {
                publishSnapshotLocked()
            } else {
                snapshotDirty = true
            }
        }
    }
}
