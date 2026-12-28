import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import java.security.MessageDigest
import java.util.Properties

plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
    id("org.jetbrains.compose")
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
dependencies {
    implementation(project(":desktop"))
    implementation(project(":node"))
    implementation(project(":runtime-desktop"))
    implementation(project(":store-jvm"))
    implementation(project(":text-rules"))
    implementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("net.java.dev.jna:jna:5.19.1")
    implementation("net.java.dev.jna:jna-platform:5.19.1")
    testImplementation(project(":node-conformance"))
    testImplementation(project(":node-testkit"))
    testImplementation(compose.desktop.uiTestJUnit4)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

// ---- The version (ruling 5) ------------------------------------------------------------------
// The rule of AppVersion.packageVersionOf, again here because the build needs the value before
// any code of the module is compiled. Keep the two and their message the same.
fun packageVersionOf(name: String, code: Int): String {
    val problem = "The package version needs versionName to start with MAJOR.MINOR, each 0 to 255, " +
        "and versionCode 0 to 65535 (got versionName \"$name\", versionCode $code)."
    val match = Regex("""^(\d{1,9})\.(\d{1,9})(?!\d)""").find(name) ?: throw GradleException(problem)
    val major = match.groupValues[1].toInt()
    val minor = match.groupValues[2].toInt()
    if (major > 255 || minor > 255 || code !in 0..65535) throw GradleException(problem)
    return "$major.$minor.$code"
}

val versionFile: File = rootProject.file("version.properties")
fun readVersion(): Pair<String, Int> {
    val props = Properties().apply { versionFile.inputStream().use { load(it) } }
    val name = props.getProperty("versionName") ?: throw GradleException("version.properties has no versionName")
    val code = props.getProperty("versionCode")?.trim()?.toIntOrNull()
        ?: throw GradleException("version.properties has no whole-number versionCode")
    return name.trim() to code
}
/** The package version, or null when the rule does not hold: generateAppVersion then fails with its message. */
val computedPackageVersion: String? = runCatching { readVersion().let { (n, c) -> packageVersionOf(n, c) } }.getOrNull()

val appVersionDir = layout.buildDirectory.dir("generated/app-version")
val generateAppVersion = tasks.register("generateAppVersion") {
    description = "Writes mike-app.properties (versionName, versionCode, packageVersion) from version.properties."
    inputs.file(versionFile)
    outputs.dir(appVersionDir)
    doLast {
        val (name, code) = readVersion()
        val packageVersion = packageVersionOf(name, code)
        fun escape(value: String) = value.replace("\\", "\\\\")
        val file = appVersionDir.get().file("mike-app.properties").asFile
        file.parentFile.mkdirs()
        file.writeText(
            "versionName=${escape(name)}\nversionCode=$code\npackageVersion=$packageVersion\n",
            Charsets.UTF_8,
        )
    }
}
sourceSets.main { resources.srcDir(generateAppVersion) }

// ---- What ships ------------------------------------------------------------------------------
val shippedLibraries = layout.buildDirectory.file("shipped-libraries.txt")
val listShippedLibraries = tasks.register("listShippedLibraries") {
    description = "Writes build/shipped-libraries.txt: one group:name:version per library of runtimeClasspath."
    val ids = configurations.runtimeClasspath.flatMap { it.incoming.artifacts.resolvedArtifacts }.map { artifacts ->
        artifacts.mapNotNull { artifact ->
            (artifact.id.componentIdentifier as? ModuleComponentIdentifier)?.let { "${it.group}:${it.module}:${it.version}" }
        }.distinct().sorted()
    }
    inputs.property("libraries", ids)
    outputs.file(shippedLibraries)
    doLast { shippedLibraries.get().asFile.writeText(ids.get().joinToString("\n", postfix = "\n")) }
}

// ---- Tests -----------------------------------------------------------------------------------
// The Compose test API is marked experimental at 1.8.2, as in :desktop.
tasks.compileTestKotlin { compilerOptions { optIn.add("androidx.compose.ui.test.ExperimentalTestApi") } }
tasks.test {
    // Exercise the same native loader as the Windows package.
    if (System.getProperty("os.name").startsWith("Windows")) {
        providers.gradleProperty("mike.packagingJdk").orNull?.let { home ->
            executable = file("$home/bin/java.exe").absolutePath
        }
        // Windows can lose characters in DLL paths outside its ANSI code page.
        // Keep the Hebrew database and report paths. Only redirect DLL extraction.
        val encoding = System.getProperty("native.encoding") ?: System.getProperty("sun.jnu.encoding")
        if (!charset(encoding).newEncoder().canEncode("מייק בדיקה קישור")) {
            val nativeDir = layout.buildDirectory.dir("tmp/test-native").get().asFile
            doFirst { nativeDir.mkdirs() }
            systemProperty("jna.tmpdir", nativeDir.absolutePath)
            systemProperty("org.sqlite.tmpdir", nativeDir.absolutePath)
        }
    }
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    systemProperty("java.awt.headless", "true")
    maxHeapSize = "2g"
    dependsOn(listShippedLibraries)
    inputs.file(shippedLibraries)
    inputs.file(versionFile)
    // Read by the tests from the module folder: the notices and the committed icon.
    inputs.files(fileTree("app-resources"), fileTree("icons"))
    systemProperty("mike.shippedLibraries", shippedLibraries.get().asFile.absolutePath)
    systemProperty("mike.versionProperties", versionFile.absolutePath)
}

// ---- QA: the real product with scripted engines (task E13) ------------------------------------
// gradlew :desktop-app:runFakeEngines -Pqa.root=<absolute folder under desktop-app\build\qa> [-Pqa.signedOut=true]
// [-Pqa.update=true] [-Pqa.drive=<file of commands, see QaDriver>]. No real engine is started and no real folder is read. Opens a real window.
tasks.register<JavaExec>("runFakeEngines") {
    group = "verification"
    description = "Starts Mike on a scratch root (-Pqa.root, required) with scripted engines, for QA."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.androidagent.desktopapp.qa.QaMainKt")
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
    outputs.upToDateWhen { false }
    doFirst {
        val root = providers.gradleProperty("qa.root").orNull
            ?: throw GradleException("runFakeEngines needs -Pqa.root=<absolute folder>, for example desktop-app\\build\\qa\\one.")
        val options = mutableListOf("--root", root)
        if (providers.gradleProperty("qa.signedOut").orNull == "true") options += "--signed-out"
        if (providers.gradleProperty("qa.update").orNull == "true") options += "--update"
        providers.gradleProperty("qa.drive").orNull?.let { options += listOf("--drive", it) }
        args(options)
    }
}

// ---- The icon --------------------------------------------------------------------------------
tasks.register<JavaExec>("exportIcons") {
    group = "build"
    description = "Draws the Mike icon into icons/mike.ico and src/main/resources/icons/mike-{32,48,256}.png."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.androidagent.desktopapp.tools.IconExportKt")
    systemProperty("java.awt.headless", "true")
    args(file("icons").absolutePath, file("src/main/resources/icons").absolutePath)
    outputs.upToDateWhen { false }
}

// ---- The program and its installer (ruling 5; facts §6, §8) -----------------------------------
// Only the non-release tasks are used (createDistributable, packageMsi, runDistributable, run): no ProGuard.
compose.desktop {
    application {
        mainClass = "dev.androidagent.desktopapp.MainKt"
        javaHome = providers.gradleProperty("mike.packagingJdk").orNull ?: System.getProperty("java.home")
        jvmArgs += listOf(
            "-Dfile.encoding=UTF-8",
            "-Dstdout.encoding=UTF-8",
            "-Djavax.accessibility.assistive_technologies=com.sun.java.accessibility.AccessBridge",
            "-Djavax.accessibility.screen_magnifier_present=true",
        )
        nativeDistributions {
            targetFormats(org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi)
            packageName = "Mike"
            // When version.properties breaks the rule, generateAppVersion fails the build with the rule's message
            // before any package is made; the placeholder only lets the other tasks configure.
            packageVersion = computedPackageVersion ?: "0.0.0"
            description = "Mike, an AI agent on your computer"
            vendor = "Hey Mike"
            copyright = "© 2025-2026 Yoni Raich. AGPL-3.0-only."
            licenseFile.set(rootProject.file("LICENSE"))
            appResourcesRootDir.set(layout.projectDirectory.dir("app-resources"))
            // suggestRuntimeModules on JDK 26 (2026-12-08), plus jdk.accessibility for the Java Access Bridge.
            modules("java.instrument", "java.net.http", "java.security.jgss", "java.sql", "jdk.unsupported", "jdk.accessibility")
            windows {
                iconFile.set(layout.projectDirectory.file("icons/mike.ico"))
                upgradeUuid = "f23c675a-6a79-45e6-baa7-f56e6c6502b0"
                perUserInstall = true
                dirChooser = false
                shortcut = true
                menu = true
                // Without a group jpackage puts the Start-menu entry in a folder named "Unknown".
                menuGroup = "Hey Mike"
            }
        }
    }
}

// The MSI under the names the update check reads (facts §11): artifacts/hey-mike-desktop-<versionName>.msi and its
// .sha256, "<64 lower-case hex>  <file name>\n".
tasks.register("releaseMsi") {
    group = "distribution"
    description = "Copies the MSI to artifacts/hey-mike-desktop-<versionName>.msi and writes its .sha256."
    dependsOn("packageMsi")
    val msiDir = layout.buildDirectory.dir("compose/binaries/main/msi")
    val artifacts = rootProject.layout.projectDirectory.dir("artifacts")
    val releaseName = providers.provider { "hey-mike-desktop-${readVersion().first}.msi" }
    inputs.file(versionFile)
    inputs.dir(msiDir)
    // Only the two files it writes: artifacts/ also holds the phone's APKs.
    outputs.file(artifacts.file(releaseName))
    outputs.file(artifacts.file(releaseName.map { "$it.sha256" }))
    doLast {
        val msi = msiDir.get().asFile.listFiles { file -> file.name.endsWith(".msi") }.orEmpty().singleOrNull()
            ?: throw GradleException("packageMsi left no single .msi in ${msiDir.get().asFile}")
        val name = releaseName.get()
        val target = artifacts.file(name).asFile
        target.parentFile.mkdirs()
        msi.copyTo(target, overwrite = true)
        val digest = MessageDigest.getInstance("SHA-256")
        target.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        artifacts.file("$name.sha256").asFile.writeText("$hex  $name\n", Charsets.US_ASCII)
        logger.lifecycle("Wrote ${target.path} and its .sha256")
    }
}
