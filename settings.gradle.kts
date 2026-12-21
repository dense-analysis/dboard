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
        exclusiveContent {
            forRepository { maven { url = uri("https://code.futo.org/api/packages/keyboard/maven") } }
            filter { includeModule("org.futo.ml", "swipe-library") }
        }
    }
}
rootProject.name = "DBoard"
include(":fixture")
