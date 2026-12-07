package com.jobeen.hime.base.marisa

/**
 * JNI 入口只留 native 侧已实现的 5 个（create／destroy／mmap／
 * empty／predictiveSearchBytes，见 libmarisa_jni/marisa_jni.cc）——
 * 其余 18 个声明调了不存在的 native 方法（UnsatisfiedLinkError），
 * 包装方法又无人调用，已随声明一并删掉。
 */
private object MarisaJNI {
    init {
        System.loadLibrary("marisa_jni")
    }

    external fun create(): Long
    external fun destroy(ptr: Long)
    external fun mmap(ptr: Long, filename: String)
    external fun predictiveSearchBytes(ptr: Long, query: ByteArray, limit: Int): Array<ByteArray>?
    external fun empty(ptr: Long): Boolean
}

/**
 * 预测用 trie 接缝（G4-P3-1）：[Prediction] 只依赖本接口，单测可注入
 * 内存假 trie 断言 limit 接线；生产走 [MarisaTrie]。limit 无默认值——
 * 调用方必须显式传上限，不留 limit=0 无界调用的缺口。
 */
interface PredictionTrie {
    fun create()
    fun mmap(filename: String)
    fun destroy()
    fun isEmpty(): Boolean
    val empty: Boolean
    fun predictiveSearchBytes(query: ByteArray, limit: Int): List<ByteArray>
}

class MarisaTrie : PredictionTrie {

    private var nativePtr: Long = 0

    /**
     * native 指针锁（B-L3）：create／destroy 与全部 native 调用共用
     * 同一把锁——此前 create／destroy 只以 nativePtr != 0L 检查后
     * 赋值、无任何同步，并发 destroy 可两次释放同一指针；其余方法
     * 在 require 与 native 调用之间同样可能撞上 destroy。用同一把
     * 锁罩住“取指针＋调 native”，destroy 期间任何调用都在锁外等，
     * 等到锁时指针已是 0、require 拦下，不再调已释放的指针。
     */
    private val ptrLock = Any()

    override fun isEmpty(): Boolean = synchronized(ptrLock) { nativePtr == 0L }

    override fun create() {
        synchronized(ptrLock) {
            if (nativePtr == 0L) {
                nativePtr = MarisaJNI.create()
            }
        }
    }

    override fun destroy() {
        synchronized(ptrLock) {
            if (nativePtr != 0L) {
                MarisaJNI.destroy(nativePtr)
                nativePtr = 0
            }
        }
    }

    /** 锁内取指针并调 native：指针非 0 才调，destroy 无法插进中间。 */
    private inline fun <T> withPtr(block: (Long) -> T): T = synchronized(ptrLock) {
        val ptr = nativePtr
        require(ptr != 0L) { "Trie not created" }
        block(ptr)
    }

    override fun mmap(filename: String) {
        withPtr { MarisaJNI.mmap(it, filename) }
    }

    override fun predictiveSearchBytes(query: ByteArray, limit: Int): List<ByteArray> {
        return withPtr { MarisaJNI.predictiveSearchBytes(it, query, limit) }?.toList() ?: emptyList()
    }

    override val empty: Boolean
        get() = withPtr { MarisaJNI.empty(it) }

    protected fun finalize() {
        destroy()
    }

    /**
     * 解析 native 返回的 [key, id, key, id, …] 数组（internal 供单测）。
     * 不再假设数组形态合法（B-L3）：长度须为偶数、偶位须为 String、
     * 奇位须为可解析为 Int 的 String，否则抛 IllegalArgumentException，
     * 不走到 ArrayIndexOutOfBounds／ClassCast／NumberFormat 的
     * 原生崩溃形态。
     */
    internal fun parseSearchResults(arr: Array<Any>?): List<MatchResult> {
        if (arr == null) return emptyList()
        require(arr.size % 2 == 0) {
            "Marisa search result has odd length: ${arr.size}"
        }
        val results = ArrayList<MatchResult>(arr.size / 2)
        var i = 0
        while (i < arr.size) {
            val key = arr[i] as? String
                ?: throw IllegalArgumentException("Marisa search result [$i] is not a String")
            val idText = arr[i + 1] as? String
                ?: throw IllegalArgumentException("Marisa search result [${i + 1}] is not a String")
            val id = idText.toIntOrNull()
                ?: throw IllegalArgumentException("Marisa search result id is not an integer: $idText")
            results.add(MatchResult(key, id))
            i += 2
        }
        return results
    }

    data class MatchResult(val key: String, val id: Int)
}
