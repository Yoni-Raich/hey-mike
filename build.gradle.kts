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

fun Project.moduleGraph(): Map<String, Set<String>> {
    val scopes = setOf("api", "implementation", "compileOnly", "runtimeOnly")
    return subprojects.filter { it.buildFile.isFile }.associate { module ->
        val targets = module.configurations.filter { it.name in scopes }
            .flatMap { it.dependencies.withType(ProjectDependency::class.java) }
            .map { it.dependencyProject.path }.toSortedSet()
        module.path to targets
    }.toSortedMap()
}

tasks.register("moduleMap") {
    group = "help"
    description = "List direct project dependencies of each module's main code."
    notCompatibleWithConfigurationCache("Reads the configured projects at execution time")
    doLast {
        for ((path, targets) in rootProject.moduleGraph()) {
            println(path + " -> " + targets.joinToString().ifEmpty { "(none)" })
        }
    }
}

tasks.register("checkModuleMap") {
    group = "verification"
    description = "Check module ownership and direct dependencies against docs/MODULES.md."
    notCompatibleWithConfigurationCache("Reads the configured projects at execution time")
    doLast {
        val actual = rootProject.moduleGraph()
        val documented = mutableMapOf<String, Set<String>>()
        val source = rootProject.file("docs/MODULES.md")
        for (line in source.readLines()) {
            val cells = line.trim().trim('|').split('|').map { it.trim() }
            if (!cells.first().startsWith("`:")) continue
            check(cells.size == 3 && cells[1].isNotBlank()) { "Missing responsibility or invalid module row: $line" }
            val name = cells[0].trim('`')
            val deps = if (cells[2] == "—") emptySet() else cells[2].split(',').map { it.trim() }.toSet()
            check(documented.put(name, deps) == null) { "Duplicate module in docs/MODULES.md: $name" }
        }
        val errors = mutableListOf<String>()
        val testModules = setOf(":store-testkit", ":node-testkit", ":node-conformance", ":connect-sdk-testing")
        for ((name, deps) in actual) {
            if (name !in testModules) {
                for (dep in deps.intersect(testModules)) errors += "Test support in production: $name -> $dep"
            }
            for (dep in deps.intersect(setOf(":app", ":desktop-app"))) {
                errors += "Libraries cannot depend on app entry points: $name -> $dep"
            }
            val expected = documented[name]
            if (expected == null) errors += "Missing module: $name"
            else {
                for (dep in deps - expected) errors += "Undocumented dependency: $name -> $dep"
                for (dep in expected - deps) errors += "Stale dependency: $name -> $dep"
            }
        }
        for (name in documented.keys - actual.keys) errors += "Stale module: $name"
        val visiting = linkedSetOf<String>()
        val done = mutableSetOf<String>()
        fun visit(name: String) {
            if (name in done) return
            if (!visiting.add(name)) {
                errors += "Module cycle: ${visiting.dropWhile { it != name }.joinToString(" -> ")} -> $name"
                return
            }
            actual[name].orEmpty().forEach { visit(it) }
            visiting.remove(name)
            done.add(name)
        }
        actual.keys.forEach { visit(it) }
        check(errors.isEmpty()) {
            errors.joinToString("\n") + "\nRun :moduleMap. Review the boundary before updating docs/MODULES.md."
        }
        println("Checked ${actual.size} modules and ${actual.values.sumOf { it.size }} direct dependencies.")
    }
}
