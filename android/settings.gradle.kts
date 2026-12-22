// The Android app's Gradle build (TT-297, D161). Open this folder (android/) in Android Studio.
pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "TrainTimes"

include(":app")

// The shared Kotlin module sits beside the iPhone app at the repo root as kmp/, not shared/: on a Mac's
// case-insensitive disk shared/ and the iPhone's Shared/ would be one folder (D161).
include(":kmp")
project(":kmp").projectDir = file("../kmp")
