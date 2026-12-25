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
            implementation(libs.sqlite.jdbc.mc)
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
            srcDirs.setFrom("src/commonMain/sqldelight")
            // The tables are written once, in the numbered migrations (docs/spec/storage.md § Data model).
            deriveSchemaFromMigrations.set(true)
        }
        // The learning base is a file of its own, with its own migrations (docs/spec/machine-learning.md R41).
        create("LearningDatabase") {
            packageName.set("com.skohscripts.hermes.storage.learning")
            srcDirs.setFrom("src/commonMain/sqldelight-learning")
            deriveSchemaFromMigrations.set(true)
        }
    }
}

// The driver classes come from one build of SQLite only, the one that encrypts (docs/spec/encryption.md): the one
// SQLDelight's driver asks for has the same classes under the same names.
configurations.configureEach { exclude(group = "org.xerial", module = "sqlite-jdbc") }
