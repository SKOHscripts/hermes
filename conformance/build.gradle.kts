// conformance: the synthetic tracker shared by tests and the demo, and the replay of the golden fixtures of
// conformance/fixtures/ (decision 0003, docs/spec/conformance.md).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)
    jvm()
    linuxX64()
}
