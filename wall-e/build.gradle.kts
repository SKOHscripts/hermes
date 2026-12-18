// wall-e: the native CI robot (decision 0003, docs/spec/skeleton.md R15 to R17).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)
    linuxX64 {
        binaries.executable {
            baseName = "wall-e"
            entryPoint = "com.skohscripts.hermes.walle.main"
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
