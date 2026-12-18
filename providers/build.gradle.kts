// providers: the connectors of the delivery trackers, on the Ktor client, shared by the application and native
// WALL-E (decision 0003).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)
    jvm()
    linuxX64()
}
