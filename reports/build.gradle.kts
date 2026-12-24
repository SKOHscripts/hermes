// reports: PDF, Excel, CSV and inline-styled HTML (decision 0003): the PDF of a release note
// (docs/spec/release-notes.md R11 to R14) and the workbook of the priorities (docs/spec/collaborative-priorities.md
// R10, R11); its tests keep the early check of OpenHTMLtoPDF (docs/spec/skeleton.md A2).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// The print font of the `wip` pin, embedded in the PDF files, and the tokens of the suite theme, whose light colours
// they print with (docs/spec/release-notes.md R12).
val printFont = tasks.register<Sync>("printFont") {
    val fonts = rootProject.layout.projectDirectory.dir("wip/theme/print")
    from(fonts) { into("print") }
    from(rootProject.layout.projectDirectory.file("wip/tools/suite/tokens.css")) { into("print") }
    into(layout.buildDirectory.dir("generated/printFont"))
    doFirst { check(fonts.file("NotoSans-Regular.ttf").asFile.exists()) { "wip/ has no print font: run git submodule update --init" } }
}

kotlin {
    jvmToolchain(21)
    jvm()

    sourceSets {
        jvmMain {
            resources.srcDir(printFont)
            dependencies {
                implementation(project(":core"))
                implementation(libs.openhtmltopdf.pdfbox)
                implementation(libs.jsoup)
                implementation(libs.commonmark)
                implementation(libs.commonmark.ext.gfm.tables)
                implementation(libs.fastexcel)
                implementation(libs.fastexcel.reader)
            }
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.pdfbox)
        }
    }
}

// The owner's local sample of A2 reaches the test through the environment; a change of it reruns the test.
tasks.withType<Test>().configureEach {
    inputs.property("pdfSample", providers.environmentVariable("HERMES_PDF_SAMPLE").orElse(""))
}
