// app: the application on the JVM: command line, server and pages (decision 0003, docs/spec/skeleton.md).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// The first profile of an installation (skeleton R24) and that of `hermes --demo` (demo R1), read from the application's resources.
val exampleProfile = tasks.register<Sync>("exampleProfile") {
    from(rootProject.layout.projectDirectory.dir("profiles")) { include("example.json", "city-library.json"); into("profiles") }
    into(layout.buildDirectory.dir("generated/exampleProfile"))
}

// The suite theme of the `wip` pin and the logo of HERMES, served under /assets (docs/spec/application-theme.md R1).
val suiteTheme = tasks.register<Sync>("suiteTheme") {
    val suite = rootProject.layout.projectDirectory.dir("wip/tools/suite")
    from(suite) {
        include("tokens.css", "theme.css", "fonts/**")
        into("assets")
    }
    from(rootProject.layout.projectDirectory.file("assets/logo.svg")) { into("assets") }
    into(layout.buildDirectory.dir("generated/suiteTheme"))
    doFirst { check(suite.file("tokens.css").asFile.exists()) { "wip/ is empty: run git submodule update --init" } }
}

// JavaFX has a jar per system, its native libraries inside.
// shortcut: Linux on x64, the only system released; the others are linux-aarch64, mac, mac-aarch64 and win (#305).
val javafxSystem = "linux"

kotlin {
    jvmToolchain(21)
    jvm()

    sourceSets {
        jvmMain {
            resources.srcDir(exampleProfile)
            resources.srcDir(suiteTheme)
            resources.srcDir(rootProject.layout.projectDirectory.dir("assets")) // the icon of the window (docs/spec/desktop.md R1)
            dependencies {
                implementation(project(":providers"))
                implementation(project(":storage"))
                implementation(project(":reports"))
                implementation(project(":conformance"))
                implementation(libs.ktor.client.cio)
                implementation(libs.ktor.server.cio)
                implementation(libs.ktor.server.html.builder)
                implementation(libs.java.keyring)
                // Its POMs name the jars without a system, which are empty: each is named here instead.
                for (part in listOf(libs.javafx.base, libs.javafx.graphics, libs.javafx.controls, libs.javafx.media, libs.javafx.web)) {
                    implementation("${part.get()}:$javafxSystem") { isTransitive = false }
                }
                implementation(libs.kotlinx.serialization.json)
                runtimeOnly(libs.slf4j.simple)
            }
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
            implementation(libs.ktor.server.test.host)
        }
    }
}

// FeaturesTest reads the options of WALL-E and the page of the site there: undeclared, a change of these files alone would take the result of the build cache.
tasks.withType<Test>().configureEach {
    inputs.files("../wall-e/src/linuxX64Main/kotlin/com/skohscripts/hermes/walle/Main.kt", "../docs/about/features.md").withPathSensitivity(PathSensitivity.RELATIVE)
}

// Application image (docs/spec/build.md R6): jlink then jpackage, the JDK's own tools from the Java 21 toolchain.
val jdkHome = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(21) }
    .map { it.metadata.installationPath.asFile.absolutePath }
val jpackageInput = layout.buildDirectory.dir("jpackage-input")
val runtimeImage = layout.buildDirectory.dir("jlink/runtime")
val appImage = layout.buildDirectory.dir("jpackage")

// JavaFX loads its native libraries from the directory of its jar. Left in the jars, it copies them, 120 MB, to the data
// folder of each person at the first start.
val javafxJars = configurations.named("jvmRuntimeClasspath").map { all -> all.filter { it.name.startsWith("javafx-") } }
val javafxJar = tasks.register<Jar>("javafxJar") {
    archiveBaseName = "javafx"
    from(javafxJars.map { jars -> jars.map { zipTree(it) } }) { exclude("*.so", "module-info.class", "META-INF/**") }
}

val collectJars = tasks.register<Sync>("collectJars") {
    from(tasks.named("jvmJar"))
    from(configurations.named("jvmRuntimeClasspath")) { exclude("javafx-*.jar") }
    from(javafxJar)
    from(javafxJars.map { jars -> jars.map { zipTree(it) } }) { include("*.so") }
    into(jpackageInput)
}

// `jdeps --multi-release 21 --ignore-missing-deps --print-module-deps --module-path build/jpackage-input
// build/jpackage-input/*.jar` (the module path lets jdeps find the libraries that name their modules), plus
// jdk.crypto.ec, which jdeps does not report and without which a TLS handshake with an elliptic-curve certificate
// fails in the image only (docs/spec/build.md § Decisions). Run jdeps again when a library is added.
val runtimeModules = listOf(
    "java.base", "java.desktop", "java.instrument", "java.logging", "java.management", "java.net.http", "java.sql",
    "jdk.jfr", "jdk.jsobject", "jdk.net", "jdk.security.auth", "jdk.unsupported", "jdk.xml.dom", "jdk.crypto.ec",
)

val jlinkRuntime = tasks.register<Exec>("jlinkRuntime") {
    inputs.property("modules", runtimeModules)
    outputs.dir(runtimeImage)
    doFirst { runtimeImage.get().asFile.deleteRecursively() } // jlink refuses an existing directory
    executable = "${jdkHome.get()}/bin/jlink"
    args(
        "--add-modules", runtimeModules.joinToString(","), "--strip-debug", "--no-header-files", "--no-man-pages",
        "--compress", "zip-6",
        "--output", runtimeImage.get().asFile.absolutePath,
    )
}

apply(from = "../gradle/third-party-notices.gradle.kts")

tasks.register<Exec>("packageAppImage") {
    group = "distribution"
    description = "Writes the application image to app/build/jpackage/hermes/ (docs/spec/build.md R6)."
    val version = providers.gradleProperty("hermes.version")
    dependsOn(collectJars, jlinkRuntime)
    inputs.dir(jpackageInput)
    inputs.dir(runtimeImage)
    val icon = rootProject.layout.projectDirectory.file("assets/logo.png")
    inputs.file(icon)
    // The example profile and its schema, to copy from (docs/spec/build.md R6). Not `--app-content`, which puts them in
    // lib/: the user page says profiles/example.json.
    val exampleProfiles = rootProject.layout.projectDirectory.dir("profiles").asFile
    inputs.dir(exampleProfiles)
    inputs.property("version", version)
    outputs.dir(appImage)
    doFirst { appImage.get().asFile.deleteRecursively() } // jpackage refuses an existing image
    val notices = tasks.named("thirdPartyNotices").map { it.outputs.files.singleFile }
    inputs.files(notices)
    doLast {
        exampleProfiles.copyRecursively(appImage.get().asFile.resolve("hermes/profiles"))
        notices.get().copyTo(appImage.get().asFile.resolve("hermes/THIRD-PARTY-NOTICES.txt"))
    }
    executable = "${jdkHome.get()}/bin/jpackage"
    args(
        "--type", "app-image", "--name", "hermes", "--app-version", version.get(),
        "--input", jpackageInput.get().asFile.absolutePath, "--main-jar", "app-jvm.jar",
        "--main-class", "com.skohscripts.hermes.app.MainKt",
        "--runtime-image", runtimeImage.get().asFile.absolutePath, "--dest", appImage.get().asFile.absolutePath,
        "--icon", icon.asFile.absolutePath,
    )
}
