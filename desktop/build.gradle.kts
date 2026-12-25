plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
    id("org.jetbrains.compose")
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
dependencies {
    implementation(project(":node-contract"))
    implementation(project(":text-rules"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
    implementation("org.jetbrains:markdown-jvm:0.7.18")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    testImplementation(project(":node-testkit"))
    // RealNodeAppTest: the whole app on the real node, with scripted engines (plan 2E, task E10).
    testImplementation(project(":node"))
    testImplementation(project(":node-conformance"))
    testImplementation(project(":store-jvm"))
    testImplementation(compose.desktop.uiTestJUnit4)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
// The Compose test API is marked experimental at 1.8.2; every UI test uses it.
tasks.compileTestKotlin { compilerOptions { optIn.add("androidx.compose.ui.test.ExperimentalTestApi") } }
tasks.test {
    // ThemeTokensTest reads the design document as text.
    inputs.file(rootProject.file("docs/release-1.0/DESIGN.md")).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("java.awt.headless", "true")
    maxHeapSize = "2g"
    // One process took over eight minutes. Each takes up to 2 GB, so a small machine keeps one.
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 4).coerceIn(1, 4)
}
// Draws every screen case of the gallery (test source set, ruling 2) to build/screens, with an
// index.html and manifest.json per group, a top index.html and manifest.json. Fails, naming the
// case, when a case throws or draws nothing.
tasks.register<JavaExec>("renderScreens") {
    group = "verification"
    description = "Renders every screen case to PNG files under build/screens. With no property the " +
        "folder is emptied first. -Pscreens=<prefix> draws only the cases whose id starts with the " +
        "prefix: it empties and redraws only their groups' folders, keeps the other groups, and " +
        "rebuilds the top index.html and manifest.json from every group on disk."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.androidagent.desktop.gallery.RenderScreensKt")
    systemProperty("java.awt.headless", "true")
    maxHeapSize = "2g"
    val screens = layout.buildDirectory.dir("screens")
    val prefix = providers.gradleProperty("screens")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(screens.get().asFile.absolutePath) + listOfNotNull(prefix.orNull?.takeIf { it.isNotEmpty() })
    })
    // The pictures are for people to look at; draw them every time it is asked.
    outputs.upToDateWhen { false }
}
// Opens the app in a real window on a sample node (test source set, ruling 2), for people to
// try it: -Psample=live|busy|empty|firstRun|starting|failed|edge|signedOut,
// -Ptheme=dark|light. Never part of a test run.
tasks.register<JavaExec>("runSample") {
    group = "application"
    description = "Opens the Mike window on a sample node. -Psample=live|busy|empty|firstRun|starting|failed|edge|signedOut " +
        "(default live), -Ptheme=dark|light."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.androidagent.desktop.sample.SampleMainKt")
    maxHeapSize = "1g"
    val sample = providers.gradleProperty("sample").orElse("live")
    val theme = providers.gradleProperty("theme").orElse("dark")
    argumentProviders.add(CommandLineArgumentProvider { listOf(sample.get(), theme.get()) })
}
