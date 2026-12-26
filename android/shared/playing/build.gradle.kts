// 播放队列和播放决定：下一个、上一个放什么，撤销回到哪，坏了几个就停
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(project(":shared:base"))
    implementation(libs.kotlinx.serialization.json)
}
