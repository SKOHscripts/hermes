// The notices of the works of others in a release file (docs/spec/build.md R15). Applied by `app` and `wall-e`.
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import java.util.zip.ZipFile

/** Writes the notices of [release]: the works of the table that it ships, each library with its version, then their texts. */
@CacheableTask
abstract class ThirdPartyNotices : DefaultTask() {
    @get:Input abstract val release: Property<String>
    @get:Input abstract val hermesVersion: Property<String>
    /** The libraries as the build resolved them, "group:name:version". */
    @get:Input abstract val libraries: SetProperty<String>
    @get:Classpath abstract val jars: ConfigurableFileCollection
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val works: RegularFileProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val texts: ConfigurableFileCollection
    @get:Internal abstract val root: DirectoryProperty
    @get:OutputFile abstract val notices: RegularFileProperty

    private class Work(val name: String, val licence: String, val text: String)

    @TaskAction
    fun write() {
        val shipped = works.get().asFile.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.mapNotNull { line ->
            val cells = line.split("|").map { it.trim() }
            check(cells.size == 4) { "third-party: $line: expected four cells" }
            Work(cells[1], cells[2], cells[3]).takeIf { release.get() in cells[0].split(",").map(String::trim) }
        }
        val (libraryRows, others) = shipped.partition { ':' in it.name }
        val rowOf = libraries.get().sorted().associateWith { library -> libraryRows.filter { library.startsWith(it.name) }.maxByOrNull { it.name.length } }
        val problems = rowOf.filterValues { it == null }.keys.map { "third-party: $it is in ${release.get()} and has no line in gradle/third-party/works.txt" } +
            (libraryRows - rowOf.values.filterNotNull().toSet()).map { "third-party: ${it.name} is in no library of ${release.get()}: remove its line from gradle/third-party/works.txt" }
        if (problems.isNotEmpty()) throw GradleException(problems.joinToString("\n"))

        // Each text once, with the works it is the text of.
        val worksOf = linkedMapOf<String, MutableSet<String>>()
        fun add(text: String, work: String) = worksOf.getOrPut(text.replace("\r\n", "\n").trim('\n')) { sortedSetOf() }.add(work)
        for (work in shipped.filter { it.text.isNotEmpty() }) add(root.get().file(work.text).asFile.readText(), work.name)
        for (jar in jars.files.filter { it.extension == "jar" }.sortedBy { it.name }) ZipFile(jar).use { zip ->
            zip.entries().asSequence().filter { !it.isDirectory && LICENCE_FILE.matches(it.name) }.sortedBy { it.name }.forEach { entry ->
                add(zip.getInputStream(entry).reader().readText(), jar.nameWithoutExtension)
            }
        }
        val list = rowOf.map { (library, row) -> "${library.substringBeforeLast(':')} ${library.substringAfterLast(':')}: ${row!!.licence}" } +
            others.map { "${it.name}: ${it.licence}" }
        notices.get().asFile.writeText(
            buildString {
                appendLine("Third-party notices of HERMES ${hermesVersion.get()}, ${release.get()}")
                appendLine()
                appendLine("HERMES is free software under the GNU Affero General Public License, version 3 or later. It ships the works of others")
                appendLine("listed here, each under its own licence. The texts and the notices of these licences follow the list.")
                appendLine()
                list.forEach { appendLine("- $it") }
                worksOf.forEach { (text, names) ->
                    appendLine()
                    appendLine("=".repeat(100))
                    appendLine(names.joinToString(", ") { it.trimEnd(':') })
                    appendLine("=".repeat(100))
                    appendLine()
                    appendLine(text)
                }
            },
        )
    }

    private companion object {
        val LICENCE_FILE = Regex("META-INF/(.*/)?(LICEN[SC]E|NOTICE)[^/]*", RegexOption.IGNORE_CASE)
    }
}

val shipped = configurations.named(if (name == "app") "jvmRuntimeClasspath" else "linuxX64CompileKlibraries")
val thirdPartyNotices = tasks.register<ThirdPartyNotices>("thirdPartyNotices") {
    group = "distribution"
    description = "Writes the notices of the third-party works (docs/spec/build.md R15)."
    release = project.name
    hermesVersion = project.providers.gradleProperty("hermes.version")
    libraries = shipped.flatMap { it.incoming.artifacts.resolvedArtifacts }.map { artifacts ->
        artifacts.map { it.id.componentIdentifier }.filterIsInstance<ModuleComponentIdentifier>().map { "${it.group}:${it.module}:${it.version}" }
    }
    if (project.name == "app") jars.from(shipped)
    root = rootProject.layout.projectDirectory
    works = root.file("gradle/third-party/works.txt")
    texts.from(root.dir("gradle/third-party"), root.dir("wip/tools/suite/fonts").map { it.asFileTree.matching { include("*.txt") } })
    notices = layout.buildDirectory.file("notices/THIRD-PARTY-NOTICES.txt")
}
tasks.named("check") { dependsOn(thirdPartyNotices) }
