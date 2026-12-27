// 核对带进发布包的库都登记了许可证，登记表是 installer/libraries.txt。:app 和 :desktop 用，跑单元测试时一起查。
// 电脑播放器的规则和 installer/licenses.ps1 一样，那边打包时查的是最后的文件
val table = rootDir.resolve("../installer/libraries.txt")

fun registered(side: String) = table.readLines().map { it.trim().split(Regex(" +")) }.filter { it[0] == side }

val checkLicenses = tasks.register("checkLicenses") {
    group = "verification"
    description = "带进发布包的库都登记了许可证"
    val phone = project.name == "app"
    doLast {
        val (all, unknown) = if (phone) {
            val groups = registered("phone").flatMap { it.drop(2) }
            val all = configurations["releaseRuntimeClasspath"].incoming.resolutionResult.allComponents
                .mapNotNull { it.id as? ModuleComponentIdentifier }
            all to all.filter { m -> groups.none { if (it.endsWith(".*")) "${m.group}.".startsWith(it.dropLast(1)) else m.group == it } }.map { it.displayName }
        } else {
            val own = registered("desktop").filter { it[1] == "own" }.flatMap { it.drop(2) }.map { "$it.jar" }
            val names = registered("desktop").filter { it[1] != "own" }.flatMap { it.drop(2) }
            val all = configurations["runtimeClasspath"].files.map { it.name }
            all to all.filter { jar -> jar !in own && names.none { jar.startsWith("$it-") } }
        }
        check(all.size > 20) { "只找到 ${all.size} 个库，没查对地方" }
        check(unknown.isEmpty()) { "这些库没登记许可证，见 installer/libraries.txt 开头：\n" + unknown.sorted().joinToString("\n") }
    }
}
tasks.withType<Test>().configureEach { dependsOn(checkLicenses) }
