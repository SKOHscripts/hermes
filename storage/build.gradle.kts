// storage: the local store, SQLDelight on SQLite (decision 0003, docs/spec/storage.md).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.sqldelight)
}

kotlin {
    jvmToolchain(21)
    jvm()

    sourceSets {
        jvmMain.dependencies {
            api(project(":core"))
            implementation(libs.sqldelight.sqlite.driver)
            implementation(libs.kotlinx.serialization.json)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

sqldelight {
    databases {
        create("HermesDatabase") {
            packageName.set("com.skohscripts.hermes.storage.db")
            // The tables are written once, in the numbered migrations (docs/spec/storage.md § Data model).
            deriveSchemaFromMigrations.set(true)
        }
    }
}
