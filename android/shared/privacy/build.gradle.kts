// 什么算私密、现在能不能显示、能不能记。只回答，不存盘
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(project(":shared:base"))
}

// PrivateUseTest 查两端的源码：它们改了也要重新跑
tasks.test {
    inputs.files(listOf("app/src/main", "desktop/src/main", "shared-ui").map { dir -> fileTree(rootDir.resolve(dir)) { include("**/*.kt") } })
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
