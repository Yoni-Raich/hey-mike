import java.util.Properties
plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
}
val appVersion = Properties().apply { rootProject.file("version.properties").inputStream().use(::load) }
configurations.configureEach { exclude(group = "org.jetbrains", module = "annotations-java5") }
val versionCodeOverride = project.findProperty("versionCodeOverride")?.toString()?.toIntOrNull()
val versionNameOverride = project.findProperty("versionNameOverride")?.toString()
val nightlyKeystorePath = System.getenv("DEV_NIGHTLY_KEYSTORE")?.takeIf { it.isNotBlank() }
// A separate test build that lives beside an installed Mike: -PtestIdSuffix=.v1 gives
// dev.androidagent.app.v1, "Mike 1.0 Test". It replaces every flavor's ID, so a build
// with the property can never update a real install. A wrong value stops the build.
val testIdSuffix = project.findProperty("testIdSuffix")?.toString()?.also {
    require(Regex("""\.v\d+""").matches(it)) { "testIdSuffix must look like .v1, not '$it'." }
}
android {
    namespace = "dev.androidagent.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.androidagent.app"
        minSdk = 30
        targetSdk = 35
        versionCode = versionCodeOverride ?: appVersion.getProperty("versionCode").toInt()
        versionName = versionNameOverride ?: appVersion.getProperty("versionName")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Package native Codex binaries for both the ARM64 phone and the local
        // x86_64 emulator so emulator tests do not use ARM translation.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    flavorDimensions += "channel"
    productFlavors {
        create("prod") { dimension = "channel"; resValue("string", "app_name", "Hey Mike"); buildConfigField("boolean", "DELTA_TRANSFER", "false") }
        // Delta APK transfer is a dev-channel feature only; the official release never ships it.
        create("dev") { dimension = "channel"; applicationIdSuffix = ".dev"; resValue("string", "app_name", "Hey Mike Dev"); buildConfigField("boolean", "DELTA_TRANSFER", "true") }
    }
    if (testIdSuffix != null) productFlavors.configureEach {
        applicationIdSuffix = testIdSuffix
        resValue("string", "app_name", "Mike 1.0 Test")
    }
    signingConfigs {
        if (nightlyKeystorePath != null) {
            create("devNightly") {
                storeFile = file(nightlyKeystorePath)
                storePassword = System.getenv("DEV_NIGHTLY_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("DEV_NIGHTLY_KEY_ALIAS")
                keyPassword = System.getenv("DEV_NIGHTLY_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        debug {
            if (nightlyKeystorePath != null) signingConfig = signingConfigs.getByName("devNightly")
        }
        release { isMinifyEnabled = false; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro", "jsch-rules.pro") }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    lint { checkDependencies = true }
    // ChatDockTest draws the whole chat screen, which needs the app's own texts and icons.
    testOptions { unitTests.isIncludeAndroidResources = true }
    sourceSets.getByName("main") {
        jniLibs.srcDir(layout.buildDirectory.dir("generated/runtime/jniLibs"))
        assets.srcDir(layout.buildDirectory.dir("generated/runtime/assets"))
    }
    // The scripted chat of `:node-testkit`, for the scripted engine; never in a release build.
    sourceSets.getByName("debug") { java.srcDir("../node-testkit/src/shared/kotlin") }
    packaging {
        jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/*.so" }
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/**", "META-INF/INDEX.LIST", "META-INF/DEPENDENCIES")
            merges += "META-INF/LICENSE.md"
        }
    }
}
val prepareCodexRuntime by tasks.registering(Exec::class) {
    workingDir(rootProject.projectDir)
    val python = if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3"
    commandLine(python, rootProject.file("tools/prepare_runtime.py").absolutePath)
    inputs.file(rootProject.file("tools/prepare_runtime.py"))
    outputs.dir(layout.buildDirectory.dir("generated/runtime"))
}
tasks.named("preBuild") { dependsOn(prepareCodexRuntime) }
// Retain the exact signed debug APK as a future delta base, including the bootstrap update.
// A test build is no base for anyone's installed app.
if (testIdSuffix == null) tasks.matching { it.name == "assembleDevDebug" }.configureEach {
    doLast {
        val apk = layout.buildDirectory.file("outputs/apk/dev/debug/app-dev-debug.apk").get().asFile
        if (apk.isFile) exec {
            commandLine(if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3",
                rootProject.file("remote/src/main/resources/file-transfer/host_transfer.py").absolutePath,
                "--export", apk.absolutePath)
        }
    }
}
dependencies {
    implementation(project(":connect-host"))
    implementation(project(":ui-logic"))
    implementation(project(":pulse-icons"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation(project(":web"))
    implementation(project(":core")); implementation(project(":workspace")); implementation(project(":runtime"))
    implementation(project(":engine-codex")); implementation(project(":engine-claude")); implementation(project(":mcp-loopback")); implementation(project(":adb")); implementation(project(":device-tools")); implementation(project(":overlay")); implementation(project(":voice")); implementation(project(":a11y")); implementation(project(":automations")); implementation(project(":remote"))
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.noties.markwon:core:4.6.2")
    implementation("io.noties.markwon:ext-tables:4.6.2")
    implementation("io.noties.markwon:ext-strikethrough:4.6.2")
    implementation("io.noties.markwon:syntax-highlight:4.6.2")
    annotationProcessor("io.noties:prism4j-bundler:2.0.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.4.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("org.apache.sshd:sshd-core:2.15.0")
    testImplementation("junit:junit:4.13.2")
}

// Official (prod) builds do not carry the delta-transfer native library, host helper or its licenses.
androidComponents {
    onVariants(selector().withFlavor("channel" to "prod")) { variant ->
        variant.packaging.jniLibs.excludes.add("**/libmike_delta.so")
        variant.packaging.resources.excludes.addAll("file-transfer/**", "assets/file-transfer/**")
    }
}

// ThemeTokensTest reads the design document and the screens as text.
tasks.withType<Test>().configureEach {
    inputs.file(rootProject.file("docs/release-1.0/DESIGN.md")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir("src/main/java").withPathSensitivity(PathSensitivity.RELATIVE)
}
