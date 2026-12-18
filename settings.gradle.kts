// HERMES: one Gradle build at the root of the repository (docs/spec/build.md).
rootProject.name = "hermes"

// Maven Central and the Gradle plugin portal only (docs/spec/build.md § Design).
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

// The seven modules of decision 0003; the root build file holds their targets and allowed dependencies.
include(":core", ":providers", ":storage", ":reports", ":app", ":wall-e", ":conformance")
