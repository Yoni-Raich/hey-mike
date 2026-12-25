plugins { id("com.android.library"); kotlin("android") }
android {
    namespace = "dev.androidagent.adb"
    compileSdk = 35
    defaultConfig { minSdk = 30; testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    api(project(":core"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // Kadb talks directly to adbd and keeps pairing and normal ADB auth on one identity.
    implementation("com.flyfishxu:kadb:1.3.0")
    // The APK gets these through :runtime, newer than what Kadb declares. Test with
    // the shipped versions, or a Kadb call they reject passes here and fails on phones.
    testRuntimeOnly("org.bouncycastle:bcprov-jdk18on:1.86")
    testRuntimeOnly("org.bouncycastle:bcutil-jdk18on:1.86")
    testImplementation("junit:junit:4.13.2")
}

// Kadb 1.3.0 is Java 21 bytecode. D8 converts it for the phone, but a JVM test
// that loads one of its classes needs a Java 21 runtime.
val java21 = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) }
tasks.withType<Test>().configureEach { javaLauncher.set(java21) }
