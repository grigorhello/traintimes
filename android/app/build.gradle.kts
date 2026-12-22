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
    }

    testOptions {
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

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.serialization.json)
}
