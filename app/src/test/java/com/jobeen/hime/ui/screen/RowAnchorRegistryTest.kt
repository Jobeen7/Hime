package com.jobeen.hime.ui.screen

import org.junit.Assert.assertEquals
import org.junit.Test

/** P3-8：同名标题行定位到第一行（最靠上的一行，最小 Y）。 */
class RowAnchorRegistryTest {

    @Test
    fun `duplicate title keeps first row`() {
        val registry = RowAnchorRegistry()
        // 同页两行同标题：先登记第一行（Y=100），后登记第二行（Y=500）。
        registry.record("重名行", 100f)
        registry.record("重名行", 500f)
        assertEquals(100f, registry.offsets["重名行"]!!, 0.001f)
    }

    @Test
    fun `duplicate title keeps first row regardless of registration order`() {
        val registry = RowAnchorRegistry()
        // 登记顺序不保证等于行顺序：后登记的若是更靠上的行，仍取它。
        registry.record("重名行", 500f)
        registry.record("重名行", 100f)
        assertEquals(100f, registry.offsets["重名行"]!!, 0.001f)
    }

    @Test
    fun `same row re-layout still follows scroll`() {
        val registry = RowAnchorRegistry()
        // 同一行滚动后重登记：Y 变小仍更新，不被“首次登记优先”冻住。
        registry.record("单行", 100f)
        registry.record("单行", 60f)
        assertEquals(60f, registry.offsets["单行"]!!, 0.001f)
    }

    @Test
    fun `distinct titles are independent`() {
        val registry = RowAnchorRegistry()
        registry.record("第一行", 100f)
        registry.record("第二行", 500f)
        assertEquals(100f, registry.offsets["第一行"]!!, 0.001f)
        assertEquals(500f, registry.offsets["第二行"]!!, 0.001f)
    }
}
