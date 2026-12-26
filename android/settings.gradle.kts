pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "RemotePlayer"
include(":app", ":desktop", ":smoke")
// 两端共用的：上面的可以用下面的，反过来不行
include(":shared:flows", ":shared:history", ":shared:playing", ":shared:reading", ":shared:library", ":shared:privacy", ":shared:base")
