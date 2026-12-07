// 回归夹具（G7-G6-P3-C）：混合大小写 scheme 字面量须被明文 http 门拦住。
// 本文件在测试资源内，不在门扫描范围，不会反触发 CI 门。
object HttpMixedcaseFixture {
    val url = "Http://192.168.1.10/x"
}
