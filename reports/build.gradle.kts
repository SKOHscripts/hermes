// reports: PDF, Excel, CSV and inline-styled HTML (decision 0003). The walking skeleton has no report yet, only the
// early check of OpenHTMLtoPDF in its tests (docs/spec/skeleton.md A2).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(21)
    jvm()

    sourceSets {
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.openhtmltopdf.pdfbox)
            implementation(libs.pdfbox)
            implementation(libs.jsoup)
        }
    }
}

// The owner's local sample of A2 reaches the test through the environment; a change of it reruns the test.
tasks.withType<Test>().configureEach {
    inputs.property("pdfSample", providers.environmentVariable("HERMES_PDF_SAMPLE").orElse(""))
}
