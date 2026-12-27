// 界面上的文字：src/commonMain/moko-resources 里一种语言一个文件夹，base 是英文（没翻的都显示它），zh 是简体中文。
// 编译时按语言文件生成 MR.strings.xxx，手机和电脑播放器用 tr() 取。怎么加文字、加语言见 docs/翻译.md。
// android/shared 不能用它：那里只编一份给两端，而生成的类两端各有一份，编译和单元测试都能过，到手机上才崩。
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.moko.resources)
}

kotlin {
    jvm { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    android {
        namespace = "app.remoteplayer.i18n"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 26
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    sourceSets.commonMain.dependencies {
        // 这两样只有电脑播放器会带上，共 19 MB：batik 是画 SVG 图片用的，我们只取文字；
        // icu4j 只用来挑单复数，Lang.jvm.kt 里自己挑了
        api(libs.moko.resources.get().toString()) {
            exclude(group = "org.apache.xmlgraphics")
            exclude(group = "com.ibm.icu")
        }
        implementation(libs.compose.runtime)
    }
}

multiplatformResources { resourcesPackage.set("app.remoteplayer.i18n") }
