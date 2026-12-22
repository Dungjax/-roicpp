pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        maven(url = "https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven(url = "https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
    }
}

rootProject.name = "RoiCpp"

include(":app")
include(":core:common")
include(":core:ui")
include(":core:data")
include(":core:native-pty")
include(":feature:toolchain")
include(":feature:workspace")
include(":feature:editor")
include(":feature:build")
include(":feature:terminal")
include(":feature:lsp")
include(":feature:testrunner")
include(":feature:debugger")
