import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}
apply(from = "../check-licenses.gradle.kts")

// 版本号只在仓库根目录的 VERSION 里改（三端共用）；versionCode 由它算出（0.13.1 → 1301），只增不减
// 测更新时 VERSION 还没改，smoke.ps1 用 -Prp.version 编一个更高的版本
val rpVersion = (findProperty("rp.version") as String?) ?: rootDir.resolve("../VERSION").readText().trim()
val rpVersionCode = rpVersion.split('.').map(String::toInt).let { (a, b, c) -> a * 10000 + b * 100 + c }

// 签名信息放在仓库外（GRADLE_USER_HOME/gradle.properties 或环境变量），不进 git
val signingProps = Properties().apply {
    listOf("RP_STORE_FILE", "RP_STORE_PASSWORD", "RP_KEY_ALIAS", "RP_KEY_PASSWORD").forEach { k ->
        (project.findProperty(k) as String?)?.let { setProperty(k, it) }
    }
}

// 打正式包时（release.ps1）没读到签名就停下。平时没有签名信息的人用调试签名也能编
if (project.hasProperty("rp.requireSigning") && signingProps.size < 4) {
    throw GradleException("没读到签名信息（GRADLE_USER_HOME/gradle.properties 里的 RP_STORE_FILE 等四项），见 docs/构建.md")
}

android {
    namespace = "app.remoteplayer"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.remoteplayer"
        minSdk = 26
        targetSdk = 36
        versionCode = rpVersionCode
        versionName = rpVersion
    }

    signingConfigs {
        if (signingProps.getProperty("RP_STORE_FILE") != null) {
            create("release") {
                storeFile = file(signingProps.getProperty("RP_STORE_FILE"))
                storePassword = signingProps.getProperty("RP_STORE_PASSWORD")
                keyAlias = signingProps.getProperty("RP_KEY_ALIAS")
                keyPassword = signingProps.getProperty("RP_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // 正式版只带手机用的 64 位库（少一大半体积）。x86_64 的模拟器测正式版时加 -Prp.abis=arm64-v8a,x86_64
            ndk { abiFilters += ((project.findProperty("rp.abis") as String?) ?: "arm64-v8a").split(',') }
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
    }

    sourceSets["main"].kotlin.directories += "../shared-ui" // 和电脑播放器共用的几个界面文件
    sourceSets["test"].kotlin.directories += "../test-texts"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions.unitTests.isReturnDefaultValues = true // 单元测试里 android.util.Log 什么也不做

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        resources.excludes += "/org/apache/commons/codec/language/**" // commons-compress 带进来的，用不到
        jniLibs.useLegacyPackaging = true // 内置组网的 Go 库很大，压缩后 APK 小一半
    }
}

// 许可证全文放进安装包，「设置 → 开源组件」里能看。NextLib 自己带的那几份在 assets/native-dependencies
abstract class CollectLicenses : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val texts: ConfigurableFileCollection
    @get:Internal abstract val names: MapProperty<String, String>
    @get:OutputDirectory abstract val out: DirectoryProperty
    @TaskAction fun run() {
        val dir = out.get().asFile.resolve("licenses").apply { deleteRecursively(); mkdirs() }
        texts.forEach { it.copyTo(dir.resolve(names.get()[it.name] ?: it.name)) }
    }
}
val collectLicenses = tasks.register<CollectLicenses>("collectLicenses") {
    val root = rootDir.resolve("..")
    texts.from(root.resolve("LICENSE"), root.resolve("THIRD_PARTY_NOTICES.md"), root.resolve("installer/licenses/Apache-2.0.txt"), fileTree("licenses"))
    names.set(mapOf("LICENSE" to "GPL-3.0.txt", "THIRD_PARTY_NOTICES.md" to "第三方声明.txt"))
}
androidComponents.onVariants { it.sources.assets?.addGeneratedSourceDirectory(collectLicenses, CollectLicenses::out) }

// 增量更新的差异包（release.ps1 调用）：
//   gradlew :app:apkPatches -Prp.patchNew=<新 APK> "-Prp.patchOld=<旧 APK>;<旧 APK>" -Prp.patchOut=<目录>
// 每个旧版各出一个直达新版的 RemotePlayer-<新>-from-<旧>.patch
val patchTool = configurations.create("patchTool")
val apkPatches = tasks.register("apkPatches")
(project.findProperty("rp.patchOld") as String?)?.split(';')?.filter(String::isNotBlank)?.forEachIndexed { i, old ->
    val new = file(project.property("rp.patchNew") as String)
    val out = file(project.property("rp.patchOut") as String)
    val from = file(old).nameWithoutExtension.removePrefix("RemotePlayer-")
    val one = tasks.register<JavaExec>("apkPatch$i") {
        classpath = patchTool
        mainClass.set("io.sigpipe.jbsdiff.ui.CLI")
        maxHeapSize = "2g"
        args("diff", file(old).path, new.path, out.resolve("${new.nameWithoutExtension}-from-$from.patch").path)
    }
    apkPatches.configure { dependsOn(one) }
}

dependencies {
    patchTool(libs.jbsdiff)
    patchTool(libs.commons.compress)
    implementation(project(":shared:flows"))
    implementation(project(":i18n"))
    // 内置组网（Tailscale）：由 server/mobile/tsmobile 用 gomobile 打包，见 android/build-tailnet.ps1
    implementation(files("libs/tsmobile.aar"))
    // 版本见 gradle/libs.versions.toml
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.process)
    implementation(libs.navigation.compose)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.ui)
    implementation(libs.media3.datasource.okhttp)
    // FFmpeg 软解扩展（GPL-3.0）：补齐 AC3/DTS/APE/WMA 等格式
    implementation(libs.nextlib.media3ext)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.gif)
    implementation(libs.reorderable)
    implementation(libs.jbsdiff)
    implementation(libs.commons.compress)

    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
}
