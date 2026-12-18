// app: the application on the JVM: command line, server and pages (decision 0003, docs/spec/skeleton.md).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// `hermes --demo` reads the example profile from the application's resources (skeleton R14).
val exampleProfile = tasks.register<Sync>("exampleProfile") {
    from(rootProject.layout.projectDirectory.file("profiles/example.json")) { into("profiles") }
    into(layout.buildDirectory.dir("generated/exampleProfile"))
}

kotlin {
    jvmToolchain(21)
    jvm()

    sourceSets {
        jvmMain {
            resources.srcDir(exampleProfile)
            dependencies {
                implementation(project(":providers"))
                implementation(project(":conformance"))
                implementation(libs.ktor.client.cio)
                implementation(libs.ktor.server.cio)
                implementation(libs.ktor.server.html.builder)
                implementation(libs.java.keyring)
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
