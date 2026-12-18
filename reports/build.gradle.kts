// reports: PDF, Excel, CSV and inline-styled HTML (decision 0003).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)
    jvm()
}
