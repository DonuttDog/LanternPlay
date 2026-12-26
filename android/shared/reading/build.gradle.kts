// 小说的编码、章节和排版，漫画翻页。画字和界面在两端
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(project(":shared:base"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coroutines.core)
    implementation(libs.jsoup)
    implementation(libs.compose.runtime)
}
