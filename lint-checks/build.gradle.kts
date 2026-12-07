// SPDX-License-Identifier: Apache-2.0
// Hime 自定义 lint 规则（随 v0.0.1.7 出；Lee 2026-12-07 18:43 四项防遗漏之第 1 项）。
// 写法对照 googlesamples/android-custom-lint-rules（1,023★）与
// nowinandroid 的 lint 模块（22,176★，NiaIssueRegistry＋Detector＋
// META-INF/services 注册＋LintDetectorTest）：纯 JVM 模块，lint-api
// 只作 compileOnly；app 经 lintChecks 接入。
plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

dependencies {
    compileOnly(libs.lint.api)
    compileOnly(libs.lint.checks.lib)
    // lint-api 不进 test 编译 classpath（compileOnly 不向下传递），测试显式再引一次。
    testImplementation(libs.lint.api)
    testImplementation(libs.lint.tests)
    testImplementation(libs.junit)
}
