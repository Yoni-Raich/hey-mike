plugins { kotlin("jvm") }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
dependencies {
    api(project(":core"))
    api(project(":remote"))
    // Job Objects, DPAPI and console checks on Windows. Never ships in the APK.
    implementation("net.java.dev.jna:jna:5.19.1")
    implementation("net.java.dev.jna:jna-platform:5.19.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
// The live check (LiveBinariesTest) runs only with -Dmike.live=true on the Gradle command line.
tasks.test { systemProperty("mike.live", System.getProperty("mike.live") ?: "false") }
