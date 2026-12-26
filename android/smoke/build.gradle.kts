// 发版测试里手机的部分：单独装一个测试 App，用官方的 UI Automator 从外面操作留灯，所以能测正式版、能跨过升级和进程被杀。
// 由仓库根目录的 smoke.ps1 编译和运行，不进发布。
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "app.remoteplayer.smoke"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "app.remoteplayer.smoke"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { checkReleaseBuilds = false }
}

dependencies {
    implementation(libs.test.uiautomator)
    implementation(libs.test.runner)
    implementation(libs.junit)
}
