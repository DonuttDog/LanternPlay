import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// 电脑端播放器：Compose Desktop 界面 + libmpv 播放，数据来自本机的留灯服务
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
}
apply(from = "../check-licenses.gradle.kts")

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    sourceSets["main"].kotlin.srcDir("../shared-ui") // 和手机共用的几个界面文件
    sourceSets["test"].kotlin.srcDir("../test-texts")
}

dependencies {
    implementation(project(":shared:flows"))
    implementation(project(":i18n"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.desktop.material.icons)
    implementation(libs.coroutines.swing)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.jna.platform)
    testImplementation(libs.junit)
}

// TextsTest 查两端的源码和语言文件：它们改了也要重新跑
tasks.test {
    inputs.files(listOf("app/src/main", "shared-ui", "shared", "i18n/src").map { dir -> fileTree(rootDir.resolve(dir)) { include("**/*.kt", "**/*.xml"); exclude("**/build/**") } })
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // TextsTest 也查安装程序和服务的译文：只改了那边也要重跑
    inputs.files(fileTree(rootDir.resolve("../installer")) { include("*.isl", "*.iss") }, fileTree(rootDir.resolve("../server/internal/texts/locales")))
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

/** 播放器版本：安装包版本号，也会写进程序里显示在「设置 → 关于」。只在仓库根目录的 VERSION 里改 */
val appVersion = rootDir.resolve("../VERSION").readText().trim()

compose.desktop {
    application {
        mainClass = "app.remoteplayer.desktop.MainKt"
        jvmArgs += listOf(
            "-Dfile.encoding=UTF-8", "-Dsun.java2d.d3d=false", "-Drp.version=$appVersion",
            // 启动画面：虚拟机一起来就显示，不用对着空屏幕等
            "-splash:\$APPDIR/resources/splash.png",
            // 不带类归档（startup.jsa）：里面记着 jar 的完整路径，换台电脑或换个文件夹就作废；让虚拟机自动做，第一次启动要等十几秒
            // 界面程序不需要多线程回收器，单线程的占内存更少
            "-XX:+UseSerialGC", "-Xmx512m", "-XX:MinHeapFreeRatio=15", "-XX:MaxHeapFreeRatio=30",
        )
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "RemotePlayerDesktop"
            packageVersion = appVersion
            description = "LanternPlay" // 任务管理器里显示，不能随语言变
            vendor = "RemotePlayer"
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))
            modules("java.naming", "jdk.unsupported")
            windows { iconFile.set(project.layout.projectDirectory.file("icon.ico")) }
        }
    }
}

// 换成带基础类归档的运行时：Java 自带的类从里面加载，启动更快
tasks.matching { it.name == "createDistributable" }.configureEach {
    doLast {
        val rt = layout.buildDirectory.dir("compose/binaries/main/app/RemotePlayerDesktop/runtime").get().asFile
        val modules = Regex("MODULES=\"(.*)\"").find(rt.resolve("release").readText())!!.groupValues[1].replace(' ', ',')
        rt.deleteRecursively()
        val jlink = File(System.getProperty("java.home"), "bin/jlink.exe").path
        val p = ProcessBuilder(
            jlink, "--add-modules", modules, "--strip-java-debug-attributes", "--no-header-files", "--no-man-pages",
            "--generate-cds-archive", "--output", rt.path,
        ).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "jlink 失败：$out" }
    }
}
