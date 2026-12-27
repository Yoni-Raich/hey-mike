plugins { kotlin("jvm"); kotlin("plugin.serialization"); id("ru.vyarus.animalsniffer") }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
// Main code only: tests run on the JVM, never on a phone.
animalsniffer { defaultTargets = setOf("main") }
dependencies {
    // Android API 30 (minSdk) signature: fail on JDK calls the phone does not have.
    signature("com.toasttab.android:gummy-bears-api-30:0.16.0@signature")
    api(project(":connect-protocol"))
    implementation(project(":text-rules"))
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    // COSE structures only. Use JCA with the platform's signing key and BC for DER conversion.
    implementation("com.authlete:cbor:1.21") {
        exclude(group = "org.bouncycastle")
    }
    implementation("org.bouncycastle:bcprov-jdk18on:1.86")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
