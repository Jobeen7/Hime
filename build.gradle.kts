// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    // lint-checks 模块用 kotlin-jvm：须在此先 apply false 声明版本，否则
    // 子模块解析插件时报“already on the classpath with an unknown version”
    //（kotlin-gradle-plugin 已由 kotlin-compose 带上 classpath）。
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.ksp) apply false
}