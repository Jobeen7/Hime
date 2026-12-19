package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 双拼布局名中性化守卫（第四轮修复）：上游一个双拼布局的方案名与切换
 * 码含第三方名，Hime 随包改用通用名与新切换码（见
 * tools/wanxiang-builtin/README.md 第七处适配与 patch-upstream-names.py）。
 * 本测试只断言新名与新码在适配源里在位——整替官方包或手工编辑把旧
 * 名带回来时，新名缺失即失败。旧名本身不在测试里拼写，零命中复核以
 * 全仓 grep 为准。
 */
class WanxiangLayoutNamingGuardTest {

    private fun schemaFile(name: String): File {
        val relative = "tools/wanxiang-builtin/$name"
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(6) {
            val current = dir ?: return@repeat
            val candidate = File(current, relative)
            if (candidate.isFile) return candidate
            dir = current.parentFile
        }
        fail("找不到 $relative（user.dir=${System.getProperty("user.dir")}）")
        error("unreachable")
    }

    @Test
    fun liteSchemaHasGenericLayoutNameAndCode() {
        val text = schemaFile("wanxiang_lite.schema.yaml").readText()
        assertTrue("lite 帮助文须用新切换码", text.contains("/tysp"))
        assertTrue("lite 须用通用布局名", text.contains("通用双拼"))
    }

    @Test
    fun englishSchemaHasNoLayoutOptionList() {
        // 上游 18.3.0 起 english 方案不再带布局选项注释（拼写代数改为
        // 内联 derive），通用布局名在 english 源里无载体；守卫改为钉住
        // 内联形态，选项注释若被带回须重新核对命名。
        val text = schemaFile("wanxiang_english.schema.yaml").readText()
        assertTrue("english 拼写代数须为内联 derive", text.contains("derive|^(.{1,3})$|$1/|"))
    }

    @Test
    fun mixedcodeSchemaHasGenericLayoutName() {
        val text = schemaFile("wanxiang_mixedcode.schema.yaml").readText()
        assertTrue("mixedcode 选项注释须用通用布局名", text.contains("通用双拼"))
    }
}
