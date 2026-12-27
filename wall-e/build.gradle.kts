// wall-e: the native CI robot (decision 0003, docs/spec/ci-robot.md).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)
    linuxX64 {
        binaries.executable {
            baseName = "wall-e"
            entryPoint = "com.skohscripts.hermes.walle.main"
            // Kotlin's POSIX bindings ask for libcrypt, which WALL-E does not call and some images lack (build R7).
            linkerOpts("--as-needed")
        }
    }

    sourceSets {
        linuxX64Main.dependencies {
            implementation(project(":providers"))
            implementation(libs.ktor.client.curl)
        }
        linuxX64Test.dependencies {
            implementation(kotlin("test"))
            implementation(project(":conformance"))
        }
    }
}

apply(from = "../gradle/third-party-notices.gradle.kts")
