plugins {
    id("com.android.application") version "8.7.3" apply false
    id("com.android.library") version "8.7.3" apply false
    kotlin("android") version "2.1.0" apply false
    kotlin("jvm") version "2.1.0" apply false
    kotlin("plugin.compose") version "2.1.0" apply false
    kotlin("plugin.serialization") version "2.1.0" apply false
    id("org.jetbrains.compose") version "1.8.2" apply false
    id("ru.vyarus.animalsniffer") version "2.0.1" apply false
}

tasks.register("moduleMap") {
    group = "help"
    description = "List direct project dependencies of each module's main code."
    val modules = rootProject.subprojects.filter { it.buildFile.isFile }.sortedBy { it.path }
    notCompatibleWithConfigurationCache("Reads the configured projects at execution time")
    doLast {
        val scopes = setOf("api", "implementation", "compileOnly", "runtimeOnly")
        for (module in modules) {
            val targets = module.configurations.filter { it.name in scopes }
                .flatMap { it.dependencies.withType(ProjectDependency::class.java) }
                .map { it.dependencyProject.path }.toSortedSet()
            println(module.path + " -> " + targets.joinToString().ifEmpty { "(none)" })
        }
    }
}
