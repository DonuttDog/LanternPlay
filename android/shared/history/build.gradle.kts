// 看过什么、看到哪、收藏、怎么清除
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(project(":shared:privacy"))
    api(project(":shared:library"))
    api(project(":shared:reading"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coroutines.core)
}
