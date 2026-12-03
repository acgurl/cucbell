// 根构建脚本：仅声明插件版本，具体应用在 app 模块。
buildscript {
    dependencies {
        // AGP 9.0 内置 KGP 2.2.10；compose BOM 2026.12.00 / serialization 1.13.0
        // 的依赖已用 Kotlin 2.4 编译（metadata 2.4.0），需声明更高 KGP（AGP 官方升级路径）。
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}
