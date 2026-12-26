import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// 电脑端播放器：Compose Desktop 界面 + libmpv 播放，数据来自本机的留灯服务
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    sourceSets["main"].kotlin.srcDir("../shared-ui") // 和手机共用的几个界面文件
}

dependencies {
    implementation(project(":shared:flows"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.desktop.material.icons)
    implementation(libs.coroutines.swing)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.jna.platform)
    testImplementation(libs.junit)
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
            // 类归档：第一次运行后退出时由虚拟机自动做好，以后打开更快、更省内存。里面记着 jar 的完整路径，换个位置就不能用，所以不能打包时做好带上
            "-XX:SharedArchiveFile=\$APPDIR/startup.jsa", "-XX:+AutoCreateSharedArchive", "-Xlog:cds=off", "-Xlog:cds+dynamic=off",
            // 界面程序不需要多线程回收器，单线程的占内存更少
            "-XX:+UseSerialGC", "-Xmx512m", "-XX:MinHeapFreeRatio=15", "-XX:MaxHeapFreeRatio=30",
        )
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "RemotePlayerDesktop"
            packageVersion = appVersion
            description = "留灯电脑播放器"
            vendor = "RemotePlayer"
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))
            modules("java.naming", "jdk.unsupported")
            windows { iconFile.set(project.layout.projectDirectory.file("icon.ico")) }
        }
    }
}

// 换成带基础类归档的运行时：有它才能自动做出 startup.jsa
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
