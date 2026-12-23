import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // Turns backup files (JSON) into Kotlin objects and back (Phase 8).
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    // Collects every library's licence at build time for About > Open source licences.
    alias(libs.plugins.aboutlibraries.android)
}

// ---- Version: taken from the git tag (v1.2.3), so the tag and the app always agree. ----
// The build server passes it as -PlyrixVersion=1.2.3; on this PC it comes from the newest
// v* tag. versionCode = major*10000 + minor*100 + patch (1.0.1 -> 10001), always increasing.
val lyrixVersion: String = (providers.gradleProperty("lyrixVersion").orNull
    ?: runCatching {
        providers.exec {
            commandLine("git", "describe", "--tags", "--match", "v[0-9]*", "--abbrev=0")
            isIgnoreExitValue = true
        }.standardOutput.asText.get().trim()
    }.getOrNull()?.takeIf { it.isNotBlank() }
    ?: "1.0.0").removePrefix("v")

val lyrixVersionCode: Int = run {
    val parts = lyrixVersion.split('.').map { it.toIntOrNull() ?: error("Bad version '$lyrixVersion': use 1.2.3") }
    require(parts.size == 3 && parts.all { it in 0..99 } && parts[0] in 1..2000) { "Bad version '$lyrixVersion': use 1.2.3 (each part 0-99)" }
    parts[0] * 10000 + parts[1] * 100 + parts[2]
}

// ---- Release signing: the key lives OUTSIDE the project and never goes into git. ----
// On this PC: C:/Users/<you>/LYRIX-keys/lyrix-signing.properties (or the file named by the
// LYRIX_SIGNING_PROPERTIES environment variable). On GitHub Actions: environment variables
// LYRIX_STORE_FILE, LYRIX_STORE_PASSWORD, LYRIX_KEY_ALIAS, LYRIX_KEY_PASSWORD (from secrets).
val signingValues: Map<String, String> = run {
    val file = (System.getenv("LYRIX_SIGNING_PROPERTIES")
        ?: "${System.getProperty("user.home")}/LYRIX-keys/lyrix-signing.properties").let(::File)
    val fromFile = if (file.isFile) Properties().apply { file.inputStream().use(::load) } else Properties()
    listOf("LYRIX_STORE_FILE", "LYRIX_STORE_PASSWORD", "LYRIX_KEY_ALIAS", "LYRIX_KEY_PASSWORD")
        .mapNotNull { key -> (System.getenv(key) ?: fromFile.getProperty(key))?.let { key to it } }
        .toMap()
}
val hasReleaseKey = signingValues.size == 4 && File(signingValues.getValue("LYRIX_STORE_FILE")).isFile

android {
    namespace = "com.aura.music"
    // Compile against Android 17 "QPR" (API 37.2). The newest Compose libraries require 37.1+.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.aura.music"
        minSdk = 26
        targetSdk = 37
        versionCode = lyrixVersionCode
        versionName = lyrixVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Only LYRIX Dev may fetch test updates from the PC (http://127.0.0.1, forwarded with `adb reverse`); the real app is HTTPS only.
        buildConfigField("boolean", "LOCAL_UPDATE_TESTS", "false")
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = File(signingValues.getValue("LYRIX_STORE_FILE"))
                storePassword = signingValues.getValue("LYRIX_STORE_PASSWORD")
                keyAlias = signingValues.getValue("LYRIX_KEY_ALIAS")
                keyPassword = signingValues.getValue("LYRIX_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8: removes unused code and resources and optimises the rest (rules: proguard-rules.pro).
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without the key the release APK is left unsigned (it can't be installed), never debug-signed.
            if (hasReleaseKey) signingConfig = signingConfigs.getByName("release")
        }
        // "LYRIX Dev": a separate app (com.aura.music.dev) with its own empty data, for testing
        // things like the first-run setup without ever touching the owner's real app.
        create("dev") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".dev"
            buildConfigField("boolean", "LOCAL_UPDATE_TESTS", "true")
            matchingFallbacks += "debug"
        }
    }
    // On-device tests normally run against the debug app; -PtestDev runs them against LYRIX Dev.
    testBuildType = if (project.hasProperty("testDev")) "dev" else "debug"
    compileOptions {
        // Lets newer Java features used by NewPipeExtractor run on older Android versions.
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Files libraries carry that the app never reads (smaller APK). Every licence text is still
    // in the app: About > Open source licences.
    packaging {
        resources {
            excludes += listOf(
                "META-INF/**/LICENSE.txt",
                "META-INF/*.version",
                "META-INF/*.kotlin_module",
                "kotlin/**.kotlin_builtins",
                "DebugProbesKt.bin",
                // The protobuf source description (DataStore only uses the compiled classes).
                "google/protobuf/*.proto",
                // Rhino's error messages in other languages; the English ones stay.
                "org/mozilla/javascript/resources/Messages_*.properties",
            )
        }
    }
    buildFeatures {
        compose = true
        // BuildConfig.VERSION_NAME goes into the User-Agent sent to LRCLIB and Wikipedia.
        buildConfig = true
    }
}

// APK files are named after the product: lyrix-debug.apk, lyrix-release.apk, lyrix-dev.apk.
base {
    archivesName = "lyrix"
}

// The one file to publish: build/dist/lyrix-<version>.apk (+ its SHA-256), made by
// ./gradlew lyrixRelease. The build stops if the release key wasn't found.
val lyrixRelease by tasks.registering(Copy::class) {
    group = "lyrix"
    description = "Builds the signed release APK and names it lyrix-<version>.apk."
    dependsOn("assembleRelease")
    doFirst { check(hasReleaseKey) { "Release key not found: see UPDATING.md > Release signing." } }
    from(layout.buildDirectory.file("outputs/apk/release/lyrix-release.apk"))
    into(layout.buildDirectory.dir("dist"))
    rename { "lyrix-$lyrixVersion.apk" }
    val version = lyrixVersion
    val dist = layout.buildDirectory.dir("dist")
    doLast {
        val apk = dist.get().file("lyrix-$version.apk").asFile
        val sha = MessageDigest.getInstance("SHA-256").digest(apk.readBytes())
            .joinToString("") { "%02x".format(it) }
        File(apk.parentFile, "lyrix-$version.apk.sha256").writeText("$sha  ${apk.name}\n")
        println("LYRIX $version: ${apk.absolutePath} (${apk.length()} bytes) sha256=$sha")
    }
}

// CHANGELOG.md (project root) goes into the app as assets/CHANGELOG.md, for About > What's new
// and the "What's new" sheet after an update. The release workflow reads the same file.
abstract class CopyChangelog : DefaultTask() {
    @get:InputFile
    abstract val source: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        source.get().asFile.copyTo(File(out, "CHANGELOG.md"), overwrite = true)
    }
}

val copyChangelog by tasks.registering(CopyChangelog::class) {
    source.set(rootProject.layout.projectDirectory.file("CHANGELOG.md"))
    outputDir.set(layout.buildDirectory.dir("generated/changelog"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyChangelog, CopyChangelog::outputDir)
    }
}

aboutLibraries {
    collect {
        // Only what ships in the app (not test libraries).
        filterVariants.addAll("release")
    }
    export {
        // Licence texts are bundled in full; names and links only, no build-machine details.
        excludeFields.addAll("generated")
    }
}

room {
    // The database layout of every version is saved here (and kept in git) for safe upgrades.
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)
    "devImplementation"(libs.androidx.compose.ui.tooling)

    // YouTube search + streams, networking, playback, images
    implementation(libs.newpipe.extractor)
    implementation(libs.okhttp)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.palette.ktx)
    implementation(libs.reorderable)
    // Reading LRCLIB lyrics answers (JSON)
    implementation(libs.kotlinx.serialization.json)
    // Small saved settings (slowed + reverb on/off, sliders)
    implementation(libs.datastore.preferences)
    // Background downloads that survive app restarts
    implementation(libs.work.runtime.ktx)
    // Reads the licence list made by the AboutLibraries plugin (our own screen draws it).
    implementation(libs.aboutlibraries.core)

    // Local database (liked songs for now)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)

    testImplementation(libs.junit)

    // On-device UI tests (the player sheet's gestures)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    "devImplementation"(libs.androidx.compose.ui.test.manifest)
}
