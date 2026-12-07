package com.jobeen.hime.base.marisa

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G4-P3-1：marisa 前缀检索须带显式上限，不走 limit=0 无界物化。
 * JVM 单测跑不到 native（无 predict.marisa、无 Android .so），此处锁
 * 定 Kotlin 侧可验证的不变量：上限为显式正数、且 ≥10× TOP_K（截断
 * 只发生在远超最终取数之后，不伤 topK 质量）。native“返回条数 ≤
 * limit”的截断语义按 marisa_jni.cc 代码核实（limit > 0 即 break），
 * 真实扇出与耗时待真机／CI 实测。
 */
class PredictionTest {

    @Test
    fun searchLimit_isExplicitPositiveBound() {
        assertTrue(Prediction.SEARCH_LIMIT > 0)
    }

    @Test
    fun searchLimit_keepsMarginOverTopK() {
        assertTrue(Prediction.SEARCH_LIMIT >= 10 * Prediction.TOP_K)
    }
}
