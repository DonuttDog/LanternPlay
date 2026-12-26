// 有哪些内容、怎么排序、哪些是一个系列、新加了什么
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(project(":shared:base"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coroutines.core)
}
