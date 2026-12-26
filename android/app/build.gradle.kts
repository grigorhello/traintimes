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

// "Also when the app is closed" (TT-318, D179): location all the time, which Google Play reviews before a release may
// carry it. Debug builds always have it; release builds only with traintimes.appClosedRide=true (gradle.properties),
// set once Google approves the declaration. Without it the switch is hidden and the permission is not in the manifest.
val appClosedRide = providers.gradleProperty("traintimes.appClosedRide").map(String::toBoolean).getOrElse(false)
val appClosedManifest = "src/appClosed/AndroidManifest.xml"

// Google Play (TT-308): Play App Signing keeps the app's signing key; release bundles are signed with the upload key,
// read from the environment (the Android release workflow decodes the ANDROID_UPLOAD_* secrets; on a Mac, export the
// same four variables). Without them a release build is unsigned. The version code is the workflow's run number.
val uploadKeystore: String? = providers.environmentVariable("TT_UPLOAD_KEYSTORE").orNull
val playVersionCode: Int = providers.environmentVariable("TT_VERSION_CODE").orNull?.toInt() ?: 1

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
        versionCode = playVersionCode
        versionName = "1.0"
        // Firebase (TT-306, D169): read from google-services.json when it is in the repo, else empty and push stays off.
        firebaseConfig().forEach { (name, value) -> buildConfigField("String", name, "\"$value\"") }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    signingConfigs {
        if (uploadKeystore != null) {
            create("upload") {
                storeFile = file(uploadKeystore)
                storePassword = providers.environmentVariable("TT_UPLOAD_STORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("TT_UPLOAD_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("TT_UPLOAD_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        // Analytics send from release builds only, as on the iPhone (D92): the iPhone's public PostHog token, one project
        // for both apps, told apart by `platform` (TT-302). Debug builds, previews and tests send nothing.
        debug {
            buildConfigField("String", "POSTHOG_TOKEN", "\"\"")
            buildConfigField("boolean", "APP_CLOSED_RIDE", "true")
        }
        release {
            if (uploadKeystore != null) signingConfig = signingConfigs.getByName("upload")
            buildConfigField("String", "POSTHOG_TOKEN", "\"${postHogToken()}\"")
            buildConfigField("boolean", "APP_CLOSED_RIDE", appClosedRide.toString())
        }
    }

    sourceSets {
        getByName("debug").manifest.srcFile(appClosedManifest)
        if (appClosedRide) getByName("release").manifest.srcFile(appClosedManifest)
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

/**
 * The Firebase project's values from `google-services.json` (Firebase's config file for this app, which holds no secret;
 * Firebase's docs say it may be committed), for starting Firebase by hand (D169). Empty strings while it is missing.
 */
fun firebaseConfig(): Map<String, String> {
    val names = listOf("FIREBASE_APP_ID", "FIREBASE_API_KEY", "FIREBASE_PROJECT_ID", "FIREBASE_SENDER_ID")
    val empty = names.associateWith { "" }
    val file = layout.projectDirectory.file("google-services.json").asFile
    if (!file.exists()) return empty
    @Suppress("UNCHECKED_CAST")
    val json = groovy.json.JsonSlurper().parse(file) as Map<String, Any?>
    val project = json["project_info"] as? Map<String, Any?> ?: return empty
    @Suppress("UNCHECKED_CAST")
    val client = (json["client"] as? List<Map<String, Any?>>).orEmpty().firstOrNull { entry ->
        val info = entry["client_info"] as? Map<String, Any?>
        (info?.get("android_client_info") as? Map<String, Any?>)?.get("package_name") == "ca.traintimes.app"
    } ?: return empty
    @Suppress("UNCHECKED_CAST")
    val apiKey = (client["api_key"] as? List<Map<String, Any?>>)?.firstOrNull()?.get("current_key")
    return mapOf(
        "FIREBASE_APP_ID" to ((client["client_info"] as Map<String, Any?>)["mobilesdk_app_id"] ?: ""),
        "FIREBASE_API_KEY" to (apiKey ?: ""),
        "FIREBASE_PROJECT_ID" to (project["project_id"] ?: ""),
        "FIREBASE_SENDER_ID" to (project["project_number"] ?: ""),
    ).mapValues { it.value.toString() }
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
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.posthog.android)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.glance.appwidget)
    implementation(libs.play.review)
    implementation(libs.play.services.location)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
