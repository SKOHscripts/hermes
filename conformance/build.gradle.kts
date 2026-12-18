// conformance: the synthetic tracker shared by tests and the demo, and the replay of the golden fixtures of
// conformance/fixtures/ (decision 0003, docs/spec/conformance.md, docs/spec/skeleton.md R18).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)
    jvm()
    linuxX64()

    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
            implementation(libs.ktor.server.cio)
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.io.core)
            implementation(project(":providers")) // the GitLab connector's attachment syntax for the guards' replay
        }
    }
}

// The fixtures are an input of the replay: changing one runs the tests again (docs/spec/build.md § Design).
tasks.withType<AbstractTestTask>().configureEach { inputs.dir("fixtures") }
