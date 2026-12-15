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
        // libadb-android and spake2-android (Shell Link) are published on JitPack only.
        maven("https://jitpack.io") {
            content { includeGroupByRegex("""com\.github\.MuntashirAkon.*""") }
        }
    }
}

rootProject.name = "CoolTool"
include(":app", ":core:access", ":core:metrics", ":core:engine", ":sensors:android", ":ui:panel", ":feature:overlay")
include(":data:preferences")
include(":ui:fonts", ":ui:designsystem")
include(":feature:shelllink", ":feature:access")
include(":testing:documents")
