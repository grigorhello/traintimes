import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.paparazzi)
}

// The repo root: the iPhone's colours, tokens, fixtures and sample feeds are the Android app's too (TT-298).
val repo: Directory = rootProject.layout.projectDirectory.dir("..")
val iPhoneFiles = listOf(
    "Resources/Colors.xcassets",
    "Shared/DesignTokens.swift",
    "design/handoff/Fixtures.json",
    "Tests/UnitTests/Core/GTFS/go-gtfs-sample.zip",
    "Tests/UnitTests/Core/Realtime",
)

android {
    namespace = "ca.traintimes.app"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "ca.traintimes.app"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        // Analytics send from release builds only, as on the iPhone (D92): the iPhone's public PostHog token, one project
        // for both apps, told apart by `platform` (TT-302). Debug builds, previews and tests send nothing.
        debug { buildConfigField("String", "POSTHOG_TOKEN", "\"\"") }
        release { buildConfigField("String", "POSTHOG_TOKEN", "\"${postHogToken()}\"") }
    }

    testOptions {
        // The Robolectric test that walks the first launch (TT-302) reads the app's strings and theme.
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            // Tests read the iPhone's files where they are (TT-298), through HandoffFiles.
            test.systemProperty("traintimes.repo", repo.asFile.absolutePath)
            test.inputs.files(iPhoneFiles.map(repo::file)).withPathSensitivity(PathSensitivity.RELATIVE)
        }
    }
}

// The iPhone's fixtures and sample feeds as assets of debug builds (TT-298), so previews and screenshot tests read
// them as the iPhone's previews do (D20): assets/handoff/Fixtures.json, go-gtfs-sample.zip and the realtime *.pb.
// Release builds never carry them.
val handoffAssets = tasks.register<HandoffAssets>("handoffAssets") {
    files.from(repo.file("design/handoff/Fixtures.json"), repo.file("Tests/UnitTests/Core/GTFS/go-gtfs-sample.zip"))
    files.from(repo.dir("Tests/UnitTests/Core/Realtime").asFileTree.matching { include("*.pb") })
}

androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(handoffAssets, HandoffAssets::outputDir)
    }
}

/** `POSTHOG_PROJECT_TOKEN` from the iPhone's Config/App.xcconfig, so both apps send to the one project (D92). */
fun postHogToken(): String = repo.file("Config/App.xcconfig").asFile.readLines()
    .firstOrNull { it.trim().startsWith("POSTHOG_PROJECT_TOKEN") }
    ?.substringAfter("=")?.trim().orEmpty()

abstract class HandoffAssets : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val files: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun copy() {
        fileSystem.sync {
            from(files)
            into(outputDir.dir("handoff"))
        }
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors = true
    }
}

dependencies {
    implementation(project(":kmp"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.posthog.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
