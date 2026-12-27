// 版本见 gradle/libs.versions.toml
plugins {
    alias(libs.plugins.android.application) apply false
    // 这三个要在 kotlin-jvm 前面：文字模块同时编给手机和电脑
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.moko.resources) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
