// 文件和文件夹是什么、安全存盘、时间和大小的写法、拼音、手势计算。谁都能用
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.tinypinyin)
}
