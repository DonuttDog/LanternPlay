// 要几块配合的事：设为私密并清干净、首页摆什么、随机播放、打开和放完了记到哪些地方
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(project(":shared:history"))
    api(project(":shared:playing"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coroutines.core)
}

// LayersTest 查两端的源码：它们改了也要重新跑
tasks.test {
    inputs.files(listOf("app/src/main", "desktop/src/main").map { dir -> fileTree(rootDir.resolve(dir)) { include("**/*.kt") } })
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
