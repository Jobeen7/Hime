// 回归夹具（G7-G6-P3-C）：https 字面量不得被明文 http 门误拦。
// 本文件在测试资源内，不在门扫描范围，不会反触发 CI 门。
object HttpCleanFixture {
    val url = "https://example.com/x"
}
