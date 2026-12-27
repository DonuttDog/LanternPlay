// 手机和电脑共用的代码，按「谁负责回答哪个问题」分成几块，不碰安卓和窗口。
// 谁能用谁写在各块的 build.gradle.kts 里，没写的用了就编译不过；标成 internal 的，出了这一块就看不见。
subprojects {
    plugins.withId("org.jetbrains.kotlin.jvm") {
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }
        extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> {
            compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
            sourceSets.named("test") { kotlin.srcDir(rootDir.resolve("test-texts")) } // 核对文字时用的中文
        }
        dependencies.add("testImplementation", rootProject.extensions.getByType<VersionCatalogsExtension>().named("libs").findLibrary("junit").get())
    }
}

// 测试里会读语言文件：它改了也要重新跑
subprojects {
    tasks.withType<Test>().configureEach { inputs.dir(rootDir.resolve("i18n/src/commonMain/moko-resources/zh")).withPathSensitivity(PathSensitivity.RELATIVE) }
}

/** 一次跑完所有共用模块的测试 */
tasks.register("test") { dependsOn(subprojects.map { "${it.path}:test" }) }
