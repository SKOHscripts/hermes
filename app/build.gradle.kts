// app: the application on the JVM: server, pages and command line (decision 0003).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)
    jvm()
}
