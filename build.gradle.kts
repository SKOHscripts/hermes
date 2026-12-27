// HERMES root build (docs/spec/build.md): the plugins declared once, the module rule and its check.
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

plugins {
    base // gives the root a `check` that runs checkModuleDependencies
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.sqldelight) apply false
}

/** One row of the module table of docs/spec/build.md § Business rules. */
data class ModuleRule(val targets: Set<String>, val dependsOn: Set<String>, val testsAlsoDependOn: Set<String> = emptySet())

// The table of docs/spec/build.md, the contract: change both together. No module depends on `app` or `wall-e`.
val moduleRules = mapOf(
    "core" to ModuleRule(setOf("jvm", "linuxX64"), emptySet(), setOf("conformance")),
    "providers" to ModuleRule(setOf("jvm", "linuxX64"), setOf("core"), setOf("conformance")),
    "conformance" to ModuleRule(setOf("jvm", "linuxX64"), setOf("core", "providers")),
    "storage" to ModuleRule(setOf("jvm"), setOf("core"), setOf("conformance")),
    "reports" to ModuleRule(setOf("jvm"), setOf("core"), setOf("conformance")),
    "app" to ModuleRule(setOf("jvm"), setOf("core", "providers", "storage", "reports", "conformance")),
    "wall-e" to ModuleRule(setOf("linuxX64"), setOf("core", "providers"), setOf("conformance")),
)

// The only libraries of `core` (group to name prefix); kotlin-test counts as the standard library in tests only.
val coreLibraries = listOf(
    "org.jetbrains.kotlin" to "kotlin-stdlib",
    "org.jetbrains.kotlinx" to "kotlinx-coroutines-",
    "org.jetbrains.kotlinx" to "kotlinx-serialization-",
    "org.jetbrains.kotlinx" to "kotlinx-datetime",
)
val coreTestLibraries = coreLibraries + ("org.jetbrains.kotlin" to "kotlin-test")

val declaredConfiguration = Regex("(.*(Implementation|Api|CompileOnly|RuntimeOnly))|implementation|api|compileOnly|runtimeOnly")

subprojects {
    group = "com.skohscripts.hermes"
    // R4: a dynamic or changing version fails the build, naming the dependency.
    configurations.configureEach {
        resolutionStrategy {
            failOnDynamicVersions()
            failOnChangingVersions()
        }
    }
    // A failed test prints its message and full stack, as in Kairos (native tests included).
    tasks.withType<AbstractTestTask>().configureEach {
        testLogging {
            events("failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
    // R1: the tests write in a temporary folder of their own. Its path is given when they start: as an input of the task,
    // it would keep one clone from reading the results of another in the build cache.
    tasks.withType<Test>().configureEach {
        val folder = File(System.getProperty("java.io.tmpdir"), "hermes-tests-${rootDir.path.hashCode().toUInt()}-${project.name}")
        doFirst {
            folder.deleteRecursively()
            folder.mkdirs()
            (this as Test).systemProperty("java.io.tmpdir", folder.path)
        }
        doLast { folder.deleteRecursively() }
    }
}

// Read at execution time, once every module is configured.
val moduleViolations = provider {
    subprojects.sortedBy { it.name }.flatMap { module ->
        val rule = moduleRules[module.name]
            ?: return@flatMap listOf("checkModuleDependencies: ${module.name}: not in the module table (docs/spec/build.md)")
        val targets = module.extensions.findByType<KotlinMultiplatformExtension>()?.targets?.names.orEmpty() - "metadata"
        val targetProblem = if (targets != rule.targets) {
            listOf("checkModuleDependencies: ${module.name}: targets ${targets.sorted()}, the table says ${rule.targets.sorted()} (docs/spec/build.md)")
        } else {
            emptyList()
        }
        targetProblem + module.configurations.filter { declaredConfiguration.matches(it.name) }.sortedBy { it.name }.flatMap { configuration ->
            val test = "Test" in configuration.name
            val allowed = if (test) rule.dependsOn + rule.testsAlsoDependOn else rule.dependsOn
            configuration.dependencies.mapNotNull { dependency ->
                val forbidden = when (dependency) {
                    is ProjectDependency -> dependency.path.removePrefix(":").let { it != module.name && it !in allowed }
                    is ExternalModuleDependency -> module.name == "core" &&
                        (if (test) coreTestLibraries else coreLibraries).none { (group, name) ->
                            dependency.group == group && dependency.name.startsWith(name)
                        }
                    else -> false
                }
                val name = if (dependency is ProjectDependency) dependency.path else "${dependency.group}:${dependency.name}"
                if (forbidden) "checkModuleDependencies: ${module.name} ${configuration.name} -> $name: not allowed (docs/spec/build.md)" else null
            }
        }
    }
}

val checkModuleDependencies = tasks.register("checkModuleDependencies") {
    group = "verification"
    description = "Fails on a module dependency or a core library that docs/spec/build.md does not allow (R3)."
    val violations = moduleViolations
    doLast {
        val found = violations.get()
        if (found.isNotEmpty()) throw GradleException(found.joinToString("\n"))
    }
}

tasks.named("check") { dependsOn(checkModuleDependencies) }
