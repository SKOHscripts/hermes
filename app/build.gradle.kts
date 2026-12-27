// app: the application on the JVM: command line, server and pages (decision 0003, docs/spec/skeleton.md).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// `hermes --demo` reads the example profile from the application's resources (skeleton R14).
val exampleProfile = tasks.register<Sync>("exampleProfile") {
    from(rootProject.layout.projectDirectory.file("profiles/example.json")) { into("profiles") }
    into(layout.buildDirectory.dir("generated/exampleProfile"))
}

// The suite theme of the `wip` pin, served under /assets (docs/spec/application-theme.md R1).
val suiteTheme = tasks.register<Sync>("suiteTheme") {
    val suite = rootProject.layout.projectDirectory.dir("wip/tools/suite")
    from(suite) {
        include("tokens.css", "theme.css", "fonts/**")
        into("assets")
    }
    into(layout.buildDirectory.dir("generated/suiteTheme"))
    doFirst { check(suite.file("tokens.css").asFile.exists()) { "wip/ is empty: run git submodule update --init" } }
}

// jpackage packages for the system it runs on, and for no other (docs/spec/systems.md R1).
val windows = System.getProperty("os.name").startsWith("Windows")
val macos = System.getProperty("os.name").startsWith("Mac")
val arm = System.getProperty("os.arch") == "aarch64"

// JavaFX has a jar per system, its native libraries inside.
// shortcut: Linux on x64 only; linux-aarch64 is there the day HERMES is released for it.
val javafxSystem = if (windows) "win" else if (macos && arm) "mac-aarch64" else if (macos) "mac" else "linux"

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

// The tests open no window on a system that always has a display (docs/spec/systems.md § Design).
tasks.withType<Test>().configureEach { systemProperty("java.awt.headless", "true") }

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
    from(javafxJars.map { jars -> jars.map { zipTree(it) } }) { exclude("*.so", "*.dll", "*.dylib", "module-info.class", "META-INF/**") }
}

val collectJars = tasks.register<Sync>("collectJars") {
    from(tasks.named("jvmJar"))
    from(configurations.named("jvmRuntimeClasspath")) { exclude("javafx-*.jar") }
    from(javafxJar)
    from(javafxJars.map { jars -> jars.map { zipTree(it) } }) { include("*.so", "*.dylib") }
    into(jpackageInput)
}

// `jdeps --multi-release 21 --ignore-missing-deps --print-module-deps --module-path build/jpackage-input
// build/jpackage-input/*.jar` (the module path lets jdeps find the libraries that name their modules), plus
// jdk.crypto.ec, which jdeps does not report and without which a TLS handshake with an elliptic-curve certificate
// fails in the image only (docs/spec/build.md § Decisions). Run jdeps again when a library is added.
val runtimeModules = listOfNotNull(
    "java.base", "java.desktop", "java.instrument", "java.logging", "java.management", "java.net.http", "java.sql",
    "jdk.jfr", "jdk.jsobject", "jdk.net", "jdk.security.auth", "jdk.unsupported", "jdk.xml.dom", "jdk.crypto.ec",
    "jdk.crypto.mscapi".takeIf { windows }, // the certificates that Windows trusts (docs/spec/systems.md R10), which jdeps does not report either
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

val exampleProfiles = rootProject.layout.projectDirectory.dir("profiles")
val notices = tasks.named("thirdPartyNotices")

// macOS seals the application with its signature: what goes in it goes there before (docs/spec/systems.md R3).
val macosResources = tasks.register<Sync>("macosResources") {
    from(exampleProfiles) { into("profiles") }
    from(notices)
    into(layout.buildDirectory.dir("macos/Resources"))
}

val packageAppImage = tasks.register<Exec>("packageAppImage") {
    group = "distribution"
    description = "Writes the application image to app/build/jpackage/ (docs/spec/build.md R6)."
    val version = providers.gradleProperty("hermes.version")
    dependsOn(collectJars, jlinkRuntime)
    inputs.dir(jpackageInput)
    inputs.dir(runtimeImage)
    val icon = rootProject.layout.projectDirectory.file(if (windows) "app/icons/hermes.ico" else if (macos) "app/icons/hermes.icns" else "assets/logo.png")
    inputs.file(icon)
    inputs.property("version", version)
    outputs.dir(appImage)
    doFirst { appImage.get().asFile.deleteRecursively() } // jpackage refuses an existing image
    executable = "${jdkHome.get()}/bin/jpackage"
    args(
        "--type", "app-image", "--name", if (windows || macos) "HERMES" else "hermes", "--app-version", version.get(),
        "--input", jpackageInput.get().asFile.absolutePath, "--main-jar", "app-jvm.jar",
        "--main-class", "com.skohscripts.hermes.app.MainKt",
        "--runtime-image", runtimeImage.get().asFile.absolutePath, "--dest", appImage.get().asFile.absolutePath,
        "--icon", icon.asFile.absolutePath,
    )
    if (macos) {
        dependsOn(macosResources)
        inputs.files(macosResources)
        args("--mac-package-identifier", "com.skohscripts.hermes", "--app-content", macosResources.get().destinationDir.absolutePath)
    } else {
        // The example profile and its schema, to copy from (docs/spec/build.md R6). Not `--app-content`, which puts them in
        // lib/ on Linux: the message of a missing profile says profiles/example.json.
        inputs.dir(exampleProfiles)
        inputs.files(notices)
        val image = appImage.get().dir(if (windows) "HERMES" else "hermes").asFile
        doLast {
            exampleProfiles.asFile.copyRecursively(image.resolve("profiles"))
            notices.get().outputs.files.singleFile.copyTo(image.resolve("THIRD-PARTY-NOTICES.txt"))
            // JavaFX looks for its libraries beside its jar, but on Windows in the folder bin beside that of its jar.
            if (windows) copy { from(javafxJars.get().map { zipTree(it) }) { include("*.dll") }; into(image.resolve("bin")) }
        }
    }
}

// The file to open that installs HERMES (docs/spec/systems.md R1 to R3); on Linux, the archive of the image is the release file.
if (windows || macos) tasks.register<Exec>("packageInstaller") {
    group = "distribution"
    description = "Writes the file that installs HERMES on this system to app/build/installer/ (docs/spec/systems.md R1)."
    val version = providers.gradleProperty("hermes.version")
    val installer = layout.buildDirectory.dir("installer")
    dependsOn(packageAppImage)
    inputs.dir(appImage)
    outputs.dir(installer)
    doFirst { installer.get().asFile.deleteRecursively() }
    executable = "${jdkHome.get()}/bin/jpackage"
    args(
        "--type", if (windows) "msi" else "dmg", "--name", "HERMES", "--app-version", version.get(),
        "--app-image", appImage.get().asFile.resolve(if (windows) "HERMES" else "HERMES.app").absolutePath, "--dest", installer.get().asFile.absolutePath,
    )
    if (macos) args("--icon", rootProject.layout.projectDirectory.file("app/icons/hermes.icns").asFile.absolutePath) // of the disk image, else that of Java
    if (windows) args(
        "--vendor", "SKOHscripts", "--win-per-user-install", "--win-menu", "--win-menu-group", "HERMES", "--win-shortcut",
        // Never the folder that jpackage chooses, %LOCALAPPDATA%\HERMES, where the data is: an update and a removal delete the folder they installed.
        "--install-dir", "HERMES-app",
        // Never changed: Windows knows by it that a file replaces the version installed.
        "--win-upgrade-uuid", "076ee339-a406-4657-9e78-209dec6c99e3",
    )
    doLast {
        val name = "hermes-${version.get()}-" + if (windows) "windows-x64.msi" else if (arm) "macos-arm64.dmg" else "macos-x64.dmg"
        check(installer.get().asFile.listFiles()!!.single().renameTo(installer.get().asFile.resolve(name)))
    }
}
