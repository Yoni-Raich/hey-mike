plugins { kotlin("jvm"); id("ru.vyarus.animalsniffer") }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
// Main code only: tests run on the JVM, never on a phone.
animalsniffer { defaultTargets = setOf("main") }
dependencies {
    // Android API 30 (minSdk) signature: fail on JDK calls the phone does not have.
    signature("com.toasttab.android:gummy-bears-api-30:0.16.0@signature")
    api(project(":core"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    testImplementation("junit:junit:4.13.2")
}
