// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import java.util.Arrays
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/**
 * CPU 基准测试（C15）：固定负载跑一遍记耗时，供“自动”档位做
 * 算力判断（[PerformanceTiers.cpuTier]）。
 *
 * 负载：400 轮“填 4096 个伪随机数 → 排序 → 求和”（xorshift 生成、
 * 确定性种子，同一版本跑出的耗时可比）；单线程跑一遍、双线程
 * 并行各跑一遍取墙钟。400 轮在本机约 140～230 ms；手机上
 * 高端约 100～200 ms、低端可到 800 ms 以上（分档线见
 * [PerformanceTiers.cpuThresholds]，初版待真机复核）。
 * 只在用户打开性能页／点“重测”时跑，后台线程，不在热路径。
 */
object CpuBenchmark {
    /** 负载版本：负载或分档线变了就加一，旧实测按未测算。 */
    const val VERSION = 1

    /** 单次负载的轮数。 */
    const val ROUNDS = 400

    private const val ARRAY_SIZE = 4096

    /** 跑一遍负载，返回纳秒（>0；只给单测用小轮数，生产用 [ROUNDS]）。 */
    fun runWorkload(rounds: Int): Long {
        require(rounds > 0)
        val start = System.nanoTime()
        repeat(rounds) { round ->
            val data = IntArray(ARRAY_SIZE)
            var x = 0x12345678L + round
            for (i in data.indices) {
                x = x xor (x shl 13)
                x = x xor (x ushr 7)
                x = x xor (x shl 17)
                data[i] = x.toInt()
            }
            Arrays.sort(data)
            var sum = 0L
            for (v in data) sum += v
            // 求和结果不用，但不能让编译器把整段算掉：条件恒假，永不触发。
            if (sum == Long.MIN_VALUE) throw IllegalStateException("unreachable")
        }
        return (System.nanoTime() - start).coerceAtLeast(1L)
    }

    /** 单线程跑一遍（纳秒）。 */
    fun runSingle(): Long = runWorkload(ROUNDS)

    /** 双线程并行各跑一遍，返回墙钟纳秒。 */
    fun runDual(): Long {
        val latch = CountDownLatch(2)
        val start = System.nanoTime()
        repeat(2) {
            thread(name = "cpu-bench") {
                try {
                    runWorkload(ROUNDS)
                } finally {
                    latch.countDown()
                }
            }
        }
        latch.await()
        return (System.nanoTime() - start).coerceAtLeast(1L)
    }

    /** 跑完整次实测：先单线程、后双线程（约 0.3～1 秒）。 */
    fun run(): CpuMeasurement = CpuMeasurement(singleNs = runSingle(), dualNs = runDual(), version = VERSION)
}
