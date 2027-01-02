import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.stream.Collectors
import groovy.json.JsonSlurper
import java.util.Properties
import java.security.MessageDigest

buildscript {
    repositories { mavenCentral() }
    dependencies { classpath("org.tukaani:xz:1.10") }
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val localSigningPropertiesFile = rootProject.file("signing/keystore.properties")
val localSigningProperties = Properties().apply {
    if (localSigningPropertiesFile.isFile) {
        localSigningPropertiesFile.inputStream().use { load(it) }
    }
}

// Preserve the full font; only its APK storage encoding changes. Generated once per source change.
val compactAssets = layout.buildDirectory.dir("generated/compactAssets")
val prepareCompactAssets = tasks.register("prepareCompactAssets") {
    val source = layout.projectDirectory.file("src/main/assets/runtime/ChineseFont.ttf")
    inputs.file(source)
    outputs.dir(compactAssets)
    doLast {
        val output = compactAssets.get().file("runtime/ChineseFont.ttf.xz").asFile
        output.parentFile.mkdirs()
        source.asFile.inputStream().buffered().use { input ->
            org.tukaani.xz.XZOutputStream(output.outputStream().buffered(), org.tukaani.xz.LZMA2Options(6)).use {
                input.copyTo(it, 64 * 1024)
            }
        }
    }
}

val enableRar5 = providers.gradleProperty("bybusEnableRar5").map { it.toBooleanStrict() }.getOrElse(false)
val rar5Build = layout.buildDirectory.dir("generated/rar5")
val verifyRar5Decoder = if (enableRar5) tasks.register("verifyRar5Decoder") {
    val module = rar5Build.map { it.file("jniLibs/arm64-v8a/libbybus_rar5.so") }
    val notices = rar5Build.map { it.file("assets/licenses/libarchive-rar5.txt") }
    val descriptor = rar5Build.map { it.file("decoder.json") }
    val wrappers = listOf("rar5_decoder.c", "rar5_decoder.h", "rar5_jni.c")
        .associateWith { layout.projectDirectory.file("src/main/cpp/rar5/$it").asFile }
    inputs.files(module, notices, descriptor).optional()
    inputs.files(wrappers.values)
    doLast {
        val root = rar5Build.get().asFile
        val native = module.get().asFile
        val licence = notices.get().asFile
        val seal = descriptor.get().asFile
        val hint = "Run scripts/build-rar5-decoder.py with the pinned source before enabling RAR5."
        fun regular(file: java.io.File) = Files.isRegularFile(
            file.toPath(), LinkOption.NOFOLLOW_LINKS
        )
        fun hash(file: java.io.File): String {
            check(regular(file)) { hint }
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        check(regular(seal) && seal.length() in 1L..16384L) { hint }
        val data = JsonSlurper().parse(seal) as? Map<*, *> ?: error(hint)
        check(
            data["release"] == "3.8.11" && data["sourceSha256"] ==
                "a3dc0872b1b39da34dc18ef1b944f0f11ffd37425d70ae04be679279f1cf43d2" &&
                data["commit"] == "03036ffa409a2aa1c5bbad35be2202641a040fda" &&
                data["ndk"] == "30.0.14904198-beta1" && data["api"] == 26 &&
                data["abi"] == "arm64-v8a" && data["pageSize"] == 16384 &&
                data["wrapperSources"] == wrappers.mapValues { (_, file) -> hash(file) }
        ) { "RAR5 build profile or current native source changed. $hint" }
        check(data["librarySha256"] == hash(native) && data["noticeSha256"] == hash(licence)) {
            "RAR5 binary or licence does not match its build receipt. $hint"
        }
        // Generated source roots must contain only these two explicit deliverables.
        val rootPath = root.toPath()
        check(Files.isDirectory(rootPath, LinkOption.NOFOLLOW_LINKS)) { hint }
        fun filesUnder(subdir: String) = Files.walk(rootPath.resolve(subdir)).use { walk ->
            walk.filter { !Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS) }
                .map { rootPath.relativize(it).toString().replace('\\', '/') }
                .collect(Collectors.toSet())
        }
        check(filesUnder("jniLibs") == setOf("jniLibs/arm64-v8a/libbybus_rar5.so") &&
            filesUnder("assets") == setOf("assets/licenses/libarchive-rar5.txt")) {
            "RAR5 staging contains unexpected files. $hint"
        }
    }
} else null

android {
    namespace = "com.example.limbuszhcn"
    compileSdk = 35
    ndkVersion = "30.0.14904198"

    defaultConfig {
        applicationId = "io.github.gravere.bybus"
        // java.time and the native container require API 26; actual game libraries
        // must also pass ABI, kernel page-size and structural qualification.
        minSdk = 26
        targetSdk = 35
        // 显示版本使用 BYBUS 命名；内部版本号保持递增，确保旧版可直接覆盖升级。
        versionCode = 456
        versionName = "v1.5.4"
        buildConfigField("boolean", "CRUISE_AVAILABLE", "true")
        buildConfigField("boolean", "MODS_AVAILABLE", "true")
        buildConfigField("boolean", "LOCAL_COMPLETE_BUNDLE_QA",
            (providers.gradleProperty("bybusLocalCompleteQa").orNull == "true").toString())
        buildConfigField("boolean", "LOCAL_CACHE_OVERLAY",
            (providers.gradleProperty("bybusLocalCacheOverlay").orNull == "true").toString())
        // Keep these non-constant to prevent mixed stale Kotlin inline flags
        // when switching between a private fixture build and an ordinary build.
        buildConfigField("boolean", "LOCAL_BATTLE_SIDECAR_QA",
            """Boolean.parseBoolean("${providers.gradleProperty("bybusLocalBattleSidecar").orNull == "true"}")""")
        buildConfigField("boolean", "LOCAL_VOICE_SWAP_QA",
            """Boolean.parseBoolean("${providers.gradleProperty("bybusLocalVoiceSwap").orNull == "true"}")""")
        buildConfigField("boolean", "LOCAL_TITLE_MUSIC_QA",
            """Boolean.parseBoolean("${providers.gradleProperty("bybusLocalTitleMusic").map { it == "true" }.getOrElse(true)}")""")
        buildConfigField("boolean", "LOCAL_LOBBY_MUSIC_QA",
            """Boolean.parseBoolean("${providers.gradleProperty("bybusLocalLobbyMusic").map { it == "true" }.getOrElse(true)}")""")
        // Enable only the byte-exact, reversible detail profile. The cache,
        // battle and voice QA routes remain independently opt-in. Validated
        // title and lobby music stay enabled on the 1.2 line.
        buildConfigField("boolean", "QUALIFIED_DETAIL_RELOAD",
            """Boolean.parseBoolean("${providers.gradleProperty("bybusLocalDetailHotQa").map { it == "true" }.getOrElse(true)}")""")
        buildConfigField("boolean", "LOCAL_BUNDLE_WATCH",
            (providers.gradleProperty("bybusLocalBundleWatch").orNull == "true").toString())
        // 版本页随资源更新，避免 Kotlin 增量编译保留旧的 BuildConfig 内联常量。
        resValue("string", "app_version_name", requireNotNull(versionName))
        resValue("integer", "app_version_code", versionCode.toString())

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (localSigningPropertiesFile.isFile) {
            create("localDebug") {
                storeFile = localSigningPropertiesFile.parentFile.resolve(
                    localSigningProperties.getProperty("storeFile")
                )
                storePassword = localSigningProperties.getProperty("storePassword")
                keyAlias = localSigningProperties.getProperty("keyAlias")
                keyPassword = localSigningProperties.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        debug {
            buildConfigField("boolean", "LOCAL_ENTRANCE_ONLY_QA", (providers.gradleProperty("bybusEntranceOnlyQa").orNull == "true").toString())
            testProguardFiles("test-proguard-rules.pro")
            // AppSealing 会根据 DEBUGGABLE/JDWP 状态切换保护路径；调试变体保留日志和
            // ADB 入口即可，不能让平台把容器进程当作可调试应用，否则真机行为会偏离生产环境。
            isDebuggable = false
            // Device builds are deliverables too: keep Compose's release optimizations.
            // UI instrumentation needs classes stripped from the normal delivery build.
            // Release and ordinary local builds keep the production shrinking settings.
            val uiInstrumentation = providers.gradleProperty("uiInstrumentation").orNull == "true"
            isMinifyEnabled = !uiInstrumentation
            isShrinkResources = !uiInstrumentation
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("localDebug")?.let { signingConfig = it }
        }
        release {
            // An AAR may ship graphics helpers for other ABIs. Only ARM64 also
            // has the game container, so keep the installer's ABI list accurate.
            ndk { abiFilters += "arm64-v8a" }
            buildConfigField("boolean", "LOCAL_ENTRANCE_ONLY_QA", "false")
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfigs.findByName("localDebug")?.let { signingConfig = it }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets.getByName("main").assets.srcDir(compactAssets)
    // Unsealed or leftover native files never affect a default/off build.
    if (enableRar5) {
        sourceSets.getByName("main").jniLibs.srcDir(rar5Build.map { it.dir("jniLibs") })
        sourceSets.getByName("main").assets.srcDir(rar5Build.map { it.dir("assets") })
        // Preserve the ELF bytes sealed by the source build for final APK verification.
        packaging.jniLibs.keepDebugSymbols.add("**/libbybus_rar5.so")
    }

    // Optional JNI API fixture, built explicitly by scripts/build-jni-probe.py.
    // It is absent from the production source set and Release APK.
    sourceSets.getByName("debug").jniLibs.srcDir(layout.buildDirectory.dir("generated/jniProbe"))
    androidResources {
        ignoreAssetsPatterns.add("ChineseFont.ttf")
        noCompress.add("xz")
    }
}

// An older package version of current Debug code exercises self-replacement in disposable CI.
// It cannot alter any Release output or ship as a production update.
androidComponents.onVariants(androidComponents.selector().withBuildType("debug")) { variant ->
    providers.gradleProperty("installProbeBaseCode").orNull?.let { raw ->
        val code = raw.toInt()
        require(code in 1 until requireNotNull(android.defaultConfig.versionCode))
        variant.outputs.forEach { it.versionCode.set(code) }
        variant.resValues.put(variant.makeResValueKey("integer", "app_version_code"),
            com.android.build.api.variant.ResValue(code.toString(), "Disposable upgrade probe"))
    }
}

val verifyBundledGoogleAssets = tasks.register("verifyBundledGoogleAssets") {
    val assets = listOf("com.google.android.gms-252432036.apk.part00",
        "com.google.android.gms-252432036.apk.part01", "com.android.vending-84022636.apk")
        .map { layout.projectDirectory.file("src/main/assets/microg/$it").asFile }
    inputs.files(assets).optional()
    val marker = layout.buildDirectory.file("verified-microg.txt")
    outputs.file(marker)
    doLast {
        fun digest(files: List<java.io.File>): String {
            check(files.all { it.isFile }) { "Run python scripts/fetch-build-assets.py before building." }
            val sha = MessageDigest.getInstance("SHA-256")
            files.forEach { file -> file.inputStream().buffered().use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) { val count = input.read(buffer); if (count < 0) break; sha.update(buffer, 0, count) }
            } }
            return sha.digest().joinToString("") { "%02x".format(it) }
        }
        check(digest(assets.take(2)) == "1094fa60ace2367ac52bd08d1bd4f33fa8144ba930e355121b28234b8ebbf382") { "microG Services changed; run fetch-build-assets.py" }
        check(digest(assets.takeLast(1)) == "3f1bde2f72bca746fbb53b61a32c2a85fcb026f886ee96d6fe9a05de9a6c6d5b") { "microG Companion changed; run fetch-build-assets.py" }
        marker.get().asFile.writeText("Verified pinned microG assets\n")
    }
}
tasks.named("preBuild").configure {
    dependsOn(prepareCompactAssets, verifyBundledGoogleAssets)
    verifyRar5Decoder?.let { dependsOn(it) }
}

dependencies {

    implementation(project(":virtualapp"))
    compileOnly(project(":platform-stubs"))
    androidTestCompileOnly(project(":platform-stubs"))
    implementation(project(":migration-core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation("org.yaml:snakeyaml:2.4")
    implementation("com.android.tools.build:apksig:8.8.0")
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    testImplementation("com.google.android.gms:play-services-tasks:18.2.0")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
