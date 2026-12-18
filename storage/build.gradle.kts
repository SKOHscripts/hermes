// storage: the local store, SQLDelight on SQLite (decision 0003). Empty in the walking skeleton.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)
    jvm()
}
