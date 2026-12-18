package com.skohscripts.hermes.walle

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import platform.posix.fclose
import platform.posix.fgets
import platform.posix.fopen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TOKEN = "glpat-RECOGNISABLE-test-token"

class WallETest {
    private val out = mutableListOf<String>()
    private val err = mutableListOf<String>()

    private suspend fun wallE(vararg args: String, env: Map<String, String> = mapOf("GITLAB_TRIAGE_TOKEN" to TOKEN)) =
        run(args.toList(), env, out::add, err::add)

    /** Runs [action] with the synthetic tracker of [fake] served over HTTP on 127.0.0.1, then checks that nothing was written. */
    private fun withTracker(fake: FakeGitLab = DemoData.fake(TOKEN), action: suspend (apiUrl: String) -> Unit) = runBlocking {
        val server = FakeGitLabServer.start(fake)
        try {
            action(server.apiUrl)
        } finally {
            server.stop()
        }
        assertEquals(0, fake.writeAttempts)
    }

    /** build R5: `wall-e --version` prints "wall-e <hermes.version of gradle.properties>" and exits 0. */
    @Test
    fun versionPrintsWallEVersion() = runBlocking {
        val version = readFile("../gradle.properties").lines().single { it.startsWith("hermes.version=") }.substringAfter('=')
        assertEquals(0, wallE("--version"))
        assertEquals(listOf("wall-e $version"), out)
    }

    /** skeleton R15, R19, R20: the dry run prints the mode, the twelve demo items read over HTTP, and the count; nothing is written. */
    @Test
    fun dryRunPrintsDemoItems() = withTracker { apiUrl ->
        assertEquals(0, wallE("--dry-run", "--api-url", apiUrl, "--project", DemoData.PROJECT))
        val expected = listOf("Mode: dry run, nothing is written.") +
            DemoData.workItems.map { "#${it.number}\t${if (it.state == WorkItemState.OPEN) "open" else "closed"}\t${it.title}" } +
            "12 work item(s) read from example-group/example-project."
        assertEquals(expected, out)
        assertEquals(emptyList(), err)
    }

    /** skeleton R15: each run of control characters in a title becomes one space. */
    @Test
    fun flattensControlCharacters() {
        val fake = FakeGitLab(TOKEN).apply {
            addProject("1", listOf(WorkItem(1, "a\tb\n\u0007c\r\nd\u007f", WorkItemState.OPEN, "https://gitlab.example.org/x/-/issues/1")))
        }
        withTracker(fake) { apiUrl ->
            assertEquals(0, wallE("--dry-run", "--api-url", apiUrl, "--project", "1"))
            assertEquals("#1\topen\ta b c d ", out[1])
        }
    }

    /** skeleton R16: without --dry-run, WALL-E refuses to run (exit 2) and reads nothing. */
    @Test
    fun refusesToRunWithoutDryRun() = withTracker { apiUrl ->
        assertEquals(2, wallE("--api-url", apiUrl, "--project", DemoData.PROJECT))
        assertEquals(listOf("wall-e: this version only reads: run it with --dry-run. Nothing was written."), err)
        assertEquals(emptyList(), out)
    }

    /** skeleton R16: a missing address, project or token, an unknown option or an option without value is named (exit 2). */
    @Test
    fun namesMissingConfiguration() = runBlocking {
        assertEquals(2, wallE("--dry-run", env = emptyMap()))
        assertEquals(listOf("wall-e: missing --api-url or CI_API_V4_URL, --project or CI_PROJECT_ID, GITLAB_TRIAGE_TOKEN"), err)
        err.clear()
        assertEquals(2, wallE("--dry-run", env = mapOf("CI_API_V4_URL" to "https://gitlab.example.org/api/v4", "CI_PROJECT_ID" to "", "GITLAB_TRIAGE_TOKEN" to TOKEN)))
        assertEquals(listOf("wall-e: missing --project or CI_PROJECT_ID"), err)
        err.clear()
        assertEquals(2, wallE("--dry-run", "--write"))
        assertEquals(listOf("wall-e: unknown option --write") + USAGE.lines(), err)
        err.clear()
        assertEquals(2, wallE("--dry-run", "--project"))
        assertEquals("wall-e: option --project needs a value", err.first())
        assertEquals(emptyList(), out)
    }

    /** skeleton R16: a failed read exits 2 with the message of R5. */
    @Test
    fun reportsReadErrors() {
        val fake = DemoData.fake(TOKEN)
        withTracker(fake) { apiUrl ->
            assertEquals(2, wallE("--dry-run", "--api-url", apiUrl, "--project", "example-group/unknown"))
            assertEquals(listOf("wall-e: project example-group/unknown was not found (HTTP 404)"), err)
            err.clear()
            fake.fault = Fault.Status(401)
            assertEquals(2, wallE("--dry-run", "--api-url", apiUrl, "--project", DemoData.PROJECT))
            assertEquals(listOf("wall-e: the token was refused (HTTP 401)"), err)
        }
        err.clear()
        runBlocking { assertEquals(2, wallE("--dry-run", "--api-url", "http://127.0.0.1:1/api/v4", "--project", DemoData.PROJECT)) }
        assertTrue(err.single().startsWith("wall-e: cannot reach 127.0.0.1: "), err.single())
    }

    /** skeleton R5, R15, R16: neither output ever shows the token, on success or failure. */
    @Test
    fun outputNeverShowsTheToken() {
        val fake = DemoData.fake(TOKEN)
        withTracker(fake) { apiUrl ->
            for (fault in listOf(null, Fault.Status(401), Fault.Status(500), Fault.Redirect("https://gitlab.example.org/x"), Fault.Body("{"))) {
                fake.fault = fault
                wallE("--dry-run", "--api-url", apiUrl, "--project", DemoData.PROJECT)
            }
        }
        assertEquals(4, err.size)
        assertTrue((out + err).none { TOKEN in it })
    }

    /** skeleton R17: the Curl engine reads over HTTP with the address and project of the GitLab CI variables (a numeric ID, a trailing slash). */
    @Test
    fun readsOverHttpWithCurl() {
        val fake = FakeGitLab(TOKEN).apply { addProject("42", DemoData.workItems.take(3)) }
        withTracker(fake) { apiUrl ->
            assertEquals(0, wallE("--dry-run", env = mapOf("CI_API_V4_URL" to "$apiUrl/", "CI_PROJECT_ID" to "42", "GITLAB_TRIAGE_TOKEN" to TOKEN)))
            assertEquals("3 work item(s) read from 42.", out.last())
        }
    }

    /** skeleton R17: the CA bundle is the file of SSL_CERT_FILE when it names one, the system path otherwise. */
    @Test
    fun caBundleFollowsSslCertFile() {
        assertEquals("../gradle.properties", caBundle(mapOf("SSL_CERT_FILE" to "../gradle.properties")))
        assertEquals("/etc/ssl/certs/ca-certificates.crt", caBundle(emptyMap()))
        assertEquals("/etc/ssl/certs/ca-certificates.crt", caBundle(mapOf("SSL_CERT_FILE" to "")))
        assertEquals("/etc/ssl/certs/ca-certificates.crt", caBundle(mapOf("SSL_CERT_FILE" to "no-such-file.pem")))
        assertEquals("/etc/ssl/certs/ca-certificates.crt", caBundle(mapOf("SSL_CERT_FILE" to "..")))
    }

    /** skeleton R17: `wall-e --help` prints the usage and exits 0. */
    @Test
    fun helpPrintsUsage() = runBlocking {
        assertEquals(0, wallE("--help"))
        assertEquals(listOf(USAGE), out)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun readFile(path: String): String {
    val file = fopen(path, "r") ?: error("cannot open $path")
    try {
        return buildString {
            memScoped {
                val buffer = allocArray<ByteVar>(4096)
                while (fgets(buffer, 4096, file) != null) append(buffer.toKString())
            }
        }
    } finally {
        fclose(file)
    }
}
