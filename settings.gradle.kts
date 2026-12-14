pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
                includeGroup("com.google.android.gms")
                includeGroup("com.google.android.material")
                includeGroup("com.google.firebase")
                includeGroup("org.jetbrains.kotlinx")
                includeGroup("com.google.gms")
            }
        }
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

rootProject.name = "Menu Application"
include(":app", ":shared")
// Android-only builds can still run from their existing offline cache.
if (providers.gradleProperty("composeTargets").orNull == "true") {
    include(":shared-ui")
}
