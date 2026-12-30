import java.security.MessageDigest
import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.baselineprofile)
}

/** Lumen Lab's repository, when it's checked out next to this one (see sourceSets below). */
val lab: File = rootProject.file("../lumen-lab")
// -PnoLab leaves it out, to try a debug or profile build with only what a release has.
val hasLab = lab.resolve("src/java").isDirectory && !providers.gradleProperty("noLab").isPresent

/**
 * The release key stays outside the repository. Release builds are signed only when its password
 * is given, e.g. LUMEN_KEY_PASSWORD from the macOS Keychain; otherwise they come out unsigned.
 */
val releaseKeyPassword: String? = providers.environmentVariable("LUMEN_KEY_PASSWORD").orNull
val releaseKeyStore: File = providers.environmentVariable("LUMEN_KEYSTORE").orNull?.let(::File)
    ?: File(System.getProperty("user.home"), ".lumen-signing/lumen-release.jks")

/**
 * RAW photos (src/main/cpp: LibRaw as libraw.so, and Lumen's wrapper liblumen_raw.so). Where
 * there's no NDK (the Linux ARM build server), they're taken ready-made: `-Plumen.nativeLibs=<folder>`
 * holding `<abi>/libraw.so`, `<abi>/liblumen_raw.so` and `SOURCE_HASH`, as tools/native/package-native.sh
 * writes them on a machine with the NDK. The hash is of src/main/cpp, so a build whose native
 * sources have changed since stops instead of shipping the old libraries.
 */
val prebuiltNative: File? = providers.gradleProperty("lumen.nativeLibs").orNull?.let(::File)
if (prebuiltNative != null) {
    val sources = file("src/main/cpp")
    val sha = { bytes: ByteArray -> MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } }
    // The same lines `shasum -a 256` prints for the sorted files, hashed again (see the script).
    val listing = sources.walkTopDown().filter { it.isFile }
        .map { "./" + it.relativeTo(sources).invariantSeparatorsPath to it }
        .sortedBy { it.first }
        .joinToString("") { (path, source) -> "${sha(source.readBytes())}  $path\n" }
    val built = prebuiltNative.resolve("SOURCE_HASH").takeIf { it.isFile }?.readText()?.trim()
    if (built != sha(listing.toByteArray())) {
        throw GradleException(
            "The ready-made RAW libraries in $prebuiltNative are missing or were built from other sources than app/src/main/cpp. " +
                "Run tools/native/package-native.sh on a machine with the NDK and copy its output there.",
        )
    }
}

android {
    namespace = "com.subhashh.lumen"
    compileSdk = 37

    if (prebuiltNative == null) {
        ndkVersion = "30.0.16248370"
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = "4.1.2"
            }
        }
    } else {
        sourceSets.getByName("main").jniLibs.directories.add(prebuiltNative.path)
    }

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        applicationId = "com.subhashh.lumen"
        // Android 11: All files access (hidden folders) and MediaStore trash.
        minSdk = 30
        targetSdk = 37
        versionCode = 17
        versionName = "0.6.0"
        if (prebuiltNative == null) {
            externalNativeBuild {
                cmake {
                    // The ABIs Lumen ships; elsewhere RAW falls back to Android's own decoder.
                    abiFilters += listOf("arm64-v8a", "x86_64")
                    arguments += listOf("-DANDROID_STL=c++_static", "-DANDROID_PLATFORM=android-30")
                }
            }
        }
    }

    signingConfigs {
        if (releaseKeyPassword != null) {
            create("release") {
                storeFile = releaseKeyStore
                storePassword = releaseKeyPassword
                keyAlias = "lumen"
                keyPassword = releaseKeyPassword
            }
        }
    }

    // Release APKs per processor. Only for release tasks, so debug and profile builds stay a
    // single APK. No 32-bit ARM APK, and so no universal one either: the only 32-bit Android 11+
    // phones are low-memory ones well below what Lumen is built for (see DeviceClass), 4% of
    // downloads. x86_64 stays for Waydroid and Chromebooks.
    splits {
        abi {
            isEnable = gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }

    // 32-bit x86 Android 11+ devices don't exist in practice; its libraries only bloated the
    // universal APK (~50 MB).
    packaging {
        jniLibs { excludes += "lib/x86/**" }
    }

    buildTypes {
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".debug"
            // With the Lab: arm64 only, or its native runtimes add ~150 MB.
            if (hasLab) ndk { abiFilters += "arm64-v8a" }
        }
        // Release-optimized (R8, not debuggable) but debug-signed, for judging smoothness on the
        // phone: Compose debug builds run several times slower. Same app id as debug, so it
        // installs over it and keeps granted permissions.
        create("profile") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
            matchingFallbacks += listOf("release")
            if (hasLab) {
                proguardFiles(lab.resolve("lab-rules.pro"))
                ndk { abiFilters += "arm64-v8a" }
            }
        }
        // Profile without R8: not debuggable (debug builds run Compose several times slower), same
        // app id and baseline profile, so it feels like profile on the phone, but builds in well
        // under a minute instead of five (R8 is most of a profile build). For day-to-day checks;
        // smoothness measurements and the tester still use profile.
        create("dev") {
            initWith(getByName("profile"))
            isMinifyEnabled = false
            isShrinkResources = false
            matchingFallbacks += listOf("profile", "release")
        }
    }

    // Lumen Lab (model head-to-heads and speed tests) lives in its own repository. Checked out
    // next to this one as ../lumen-lab, it's built into debug and profile builds; never release.
    if (hasLab) {
        sourceSets {
            getByName("debug").kotlin.directories.add(lab.resolve("src/java").path)
            getByName("profile").kotlin.directories.add(lab.resolve("src/java").path)
            getByName("dev").kotlin.directories.add(lab.resolve("src/java").path)
            getByName("debug").manifest.srcFile(lab.resolve("manifests/debug/AndroidManifest.xml"))
            getByName("profile").manifest.srcFile(lab.resolve("manifests/profile/AndroidManifest.xml"))
            getByName("dev").manifest.srcFile(lab.resolve("manifests/profile/AndroidManifest.xml"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Local tests run on Robolectric where they need Android (Uri, preferences, SQLite, strings).
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric reaches into the JDK's file descriptor internals, which newer JDKs lock away.
        unitTests.all { it.jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED", "--add-opens=java.base/java.io=ALL-UNNAMED") }
    }

    buildFeatures {
        compose = true
    }

    // Per-app language (Android 13+, Settings → Apps → Lumen → Language): the list of languages is
    // generated from the translated res/values-xx folders; res/resources.properties says the
    // default strings are English.
    androidResources {
        generateLocaleConfig = true
    }
}

// Robolectric's Android 16 runtime needs Java 21+, while builds run on whatever JAVA_HOME is
// (JDK 17 on the owner's Mac). Unit tests alone run on JDK 27, found among installed JDKs.
tasks.withType<Test>().configureEach {
    javaLauncher.set(
        project.extensions.getByType<JavaToolchainService>().launcherFor {
            languageVersion.set(JavaLanguageVersion.of(27))
        },
    )
}

// Dev builds skip the release lint check (two of their three minutes on the build server); the
// profile, release and test builds still run it.
tasks.matching { it.name.startsWith("lintVital") && it.name.contains("Dev") }.configureEach { enabled = false }

// Lumen drives Lumen AI's engine directly (its own search screen, settings, Lab), not just the
// simple LumenAi calls.
kotlin {
    compilerOptions {
        optIn.add("com.subhashh.lumen.ai.LumenAiEngine")
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(rootProject.layout.projectDirectory.file("app/compose-stability.conf"))
}

// Generated by `./gradlew :app:generateBaselineProfile` with the phone connected. Merged into
// src/main so every variant (release and profile) ships it.
baselineProfile {
    mergeIntoMain = true
}

// Native libraries are unpacked onto the phone: Qualcomm's NPU runtime is loaded from the app's
// library folder, not from inside the APK. Only the Lab compiles models on the phone; everything
// else uses models compiled ahead of time (lumen-npu-build), so the 85 MB compiler stays out, and
// so do the Snapdragon 888's (v68) and older DSPs' libraries, which those models can't run on.
/**
 * rclone for Lumen Backup's servers (WebDAV, S3, SFTP, SMB): `app/rclone` (Go, rclone as a
 * dependency, only those backends) built per ABI with the NDK's clang into `librclone.so`. Needs
 * Go ([goBinary]); without it, builds other than release go on without rclone (Rclone.available
 * is false and Backup offers only folders).
 */
abstract class BuildRclone @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val source: DirectoryProperty
    @get:Internal abstract val sdk: DirectoryProperty
    @get:Input abstract val required: Property<Boolean>
    @get:OutputDirectory abstract val outDir: DirectoryProperty

    private fun goBinary(): String? {
        val home = System.getProperty("user.home")
        val onPath = System.getenv("PATH").orEmpty().split(File.pathSeparator).map { "$it/go" }
        // An older Go fetches the version go.mod asks for by itself (GOTOOLCHAIN=auto).
        return (listOfNotNull(System.getenv("LUMEN_GO"), "$home/rclone-build/go/bin/go", "/opt/homebrew/bin/go", "/usr/local/go/bin/go") + onPath)
            .firstOrNull { File(it).canExecute() }
    }

    @TaskAction
    fun build() {
        val out = outDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        val go = goBinary()
        val ndk = sdk.get().asFile.resolve("ndk").listFiles().orEmpty()
            .filter { it.resolve("toolchains/llvm/prebuilt").isDirectory }.maxByOrNull { it.name }
        val bin = ndk?.resolve("toolchains/llvm/prebuilt")?.listFiles()?.firstOrNull()?.resolve("bin")
        if (go == null || bin == null) {
            val why = if (go == null) "Go isn't installed" else "no NDK in ${sdk.get().asFile}"
            if (required.get()) throw GradleException("rclone can't be built: $why")
            logger.warn("Lumen: building without rclone ($why); Backup will offer folders only.")
            return
        }
        for ((abi, target) in mapOf("arm64-v8a" to ("arm64" to "aarch64-linux-android30"), "x86_64" to ("amd64" to "x86_64-linux-android30"))) {
            exec.exec {
                workingDir = source.get().asFile
                environment("CGO_ENABLED", "1")
                environment("GOOS", "android")
                environment("GOARCH", target.first)
                environment("CC", bin.resolve("${target.second}-clang").path)
                environment("GOFLAGS", "-trimpath -mod=readonly")
                commandLine(go, "build", "-buildmode=c-shared", "-ldflags=-s -w -buildid= -extldflags=-Wl,-z,max-page-size=16384",
                    "-o", out.resolve("$abi/librclone.so").path, ".")
            }
            out.resolve("$abi/librclone.h").delete()
        }
    }
}

val buildRclone = tasks.register<BuildRclone>("buildRclone") {
    source.set(layout.projectDirectory.dir("rclone"))
    sdk.set(androidComponents.sdkComponents.sdkDirectory)
    required.set(gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) })
    outDir.set(layout.buildDirectory.dir("rclone/jniLibs"))
}

androidComponents {
    onVariants { variant ->
        variant.packaging.jniLibs.useLegacyPackaging.set(true)
        variant.sources.jniLibs?.addGeneratedSourceDirectory(buildRclone, BuildRclone::outDir)
        val lab = hasLab && variant.buildType in listOf("debug", "profile", "dev")
        if (!lab) {
            variant.packaging.jniLibs.excludes.addAll(
                "**/libQnnHtpPrepare.so", "**/libQnnHtpV68*.so", "**/libQnnDsp*.so", "**/libQnnGpu.so",
            )
        }
    }
}

dependencies {
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    // Android's org.json is a stub in local tests; the real one stands in.
    testImplementation(libs.org.json)
    testImplementation(libs.robolectric)
    // Draws Lumen's components in each style off the phone (StyleRenderTest).
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))
    implementation(libs.androidx.core.ktx)
    // Argon2id for the Hidden vault's recovery file (MIT-style Bouncy Castle licence).
    implementation(libs.bouncycastle.prov)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.print)
    // Model downloads on Android 11–13 (14+ uses a user-initiated job instead).
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    // Material colour schemes from a chosen colour (MaterialKolor, MIT).
    implementation(libs.material.kolor)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    implementation(libs.coil.svg)
    implementation(libs.coil.gif)
    implementation(libs.avif.coder.coil)
    // JPEG XL, which no Android version decodes itself (bundled libjxl).
    implementation(libs.jxl.coder.coil)

    // Zoomable, subsampled photos — saket/telephoto, Apache 2.0.
    implementation(libs.telephoto.zoomable.image.coil3)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui.compose)
    // Exports from the video editor: trim, mute and turn, re-encoding only when it has to.
    implementation(libs.media3.transformer)

    // Liquid glass — Kyant0/backdrop, Apache 2.0.
    implementation(libs.backdrop)
    implementation(libs.maplibre.android)

    // Smart Search, text, faces and subtitles: Lumen AI (Maven Central, or ../lumen-ai: see settings.gradle.kts).
    implementation(libs.lumen.ai)
    // The editor's Sky mask runs on LiteRT itself (already in the APK through Lumen AI).
    implementation(libs.litert) { exclude(group = "com.google.android.play") }
    // Keep the GPU accelerator that Lumen AI loads on the same LiteRT version as the core.
    implementation(libs.litert.gpu) { exclude(group = "com.google.android.play") }
    // The Lab drives LiteRT directly for its head-to-heads.
    if (hasLab) {
        debugImplementation(libs.litert) { exclude(group = "com.google.android.play") }
        "profileImplementation"(libs.litert) { exclude(group = "com.google.android.play") }
        "devImplementation"(libs.litert) { exclude(group = "com.google.android.play") }
    }
    // Lumen Lab only (EmbeddingGemma 2); not in release.
    if (hasLab) {
        debugImplementation(libs.litertlm.android)
        "profileImplementation"(libs.litertlm.android)
        "devImplementation"(libs.litertlm.android)
    }
    // Qualcomm's NPU: LiteRT's dispatch library and Qualcomm's QAIRT runtime (proprietary; a
    // build for F-Droid will need a flavour without them). Lumen AI uses it on supported chips.
    implementation(libs.litert.npu.qualcomm) { exclude(group = "com.google.android.play") }
    implementation(libs.qnn.runtime)

}
