package com.skohscripts.hermes.walle

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.Comment
import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.NoAnswer
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.LinkedItem
import com.skohscripts.hermes.core.NativeLinks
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
import platform.posix.fputs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

private const val TOKEN = "glpat-RECOGNISABLE-test-token"
private const val EXAMPLE = "../profiles/example.json"
private const val PROJECT = "group/app"

/** The example profile without its reminders, for the tests of the dependency run alone (ci-robot R8). */
private val PROFILE: String by lazy {
    "build/wall-e-no-reminders.json".also { writeFile(it, readFile(EXAMPLE).replace(Regex(",\\s*\"reminders\": \\{[^}]*\\}"), "")) }
}

class WallETest {
    private val out = mutableListOf<String>()
    private val err = mutableListOf<String>()

    private suspend fun wallE(vararg args: String, env: Map<String, String> = mapOf("GITLAB_TRIAGE_TOKEN" to TOKEN)) =
        run(args.toList(), env, out::add, err::add)

    private fun clear() {
        out.clear()
        err.clear()
    }

    /** Runs [action] with the synthetic tracker of [fake] served over HTTP on 127.0.0.1. */
    private fun withTracker(fake: FakeGitLab, action: suspend (apiUrl: String) -> Unit) = runBlocking {
        val server = FakeGitLabServer.start(fake)
        try {
            action(server.apiUrl)
        } finally {
            server.stop()
        }
    }

    private fun item(number: Long, description: String = "", labels: List<String> = emptyList()) =
        WorkItem(number, "Item $number", WorkItemState.OPEN, "https://gitlab.example.org/$PROJECT/-/issues/$number", description, labels, projectId = 1)

    private fun section(vararg blockers: String) = "Goal of the item\n\n## Blocked by\n\n" + blockers.joinToString(" ")

    /** Item 1 lacks an ancestor label, item 2 is blocked by item 3 without the native link; no milestone. */
    private fun project(vararg items: WorkItem = arrayOf(item(1, labels = listOf("theme:a:b")), item(2, section("#3")), item(3))) =
        FakeGitLab(TOKEN).apply { addProject(PROJECT, items.toList()) }

    /** The profile of the tests with these [trackers] in place of its own, each the keys of one, written to [path]. */
    private fun several(path: String, vararg trackers: String) = path.also {
        val listed = "\"product\": {\"trackers\": [${trackers.joinToString { "{$it}" }}]}"
        writeFile(it, readFile(PROFILE).replace(Regex("\"deliveryTracker\": \\{[^}]*\\}"), listed).replace(Regex(",\\s*\"requestTracker\": \\{[^}]*\\}"), ""))
    }

    private fun real(apiUrl: String) = arrayOf("--profile", PROFILE, "--api-url", apiUrl, "--project", PROJECT)

    /** build R5: `wall-e --version` prints "wall-e <hermes.version of gradle.properties>" and exits 0. */
    @Test
    fun versionPrintsWallEVersion() = runBlocking {
        val version = readFile("../gradle.properties").lines().single { it.startsWith("hermes.version=") }.substringAfter('=')
        assertEquals(0, wallE("--version"))
        assertEquals(listOf("wall-e $version"), out)
    }

    /** skeleton R19, R20: the dry run reads the twelve demo items over HTTP, and nothing is written. */
    @Test
    fun dryRunReadsTheDemoItems() {
        val fake = DemoData.fake(TOKEN)
        withTracker(fake) { apiUrl ->
            assertEquals(0, wallE("--dry-run", "--profile", PROFILE, "--api-url", apiUrl, "--project", DemoData.PROJECT))
            val summary = out.single { "work item(s) read" in it }
            assertTrue(summary.startsWith("12 work item(s) read from example-group/example-project: "), summary)
        }
        assertEquals(emptyList(), err)
        assertEquals(0, fake.writeAttempts)
    }

    /** ci-robot R1: the address and project come from the options, else the pipeline's variables (a trailing slash, a numeric ID), else the profile; the white space around the token is left out. */
    @Test
    fun takesItsSettingsFromThePipeline() {
        val fake = FakeGitLab(TOKEN).apply {
            addProject("42", listOf(item(1)))
            addProject("group/other", listOf(item(1), item(2)))
        }
        withTracker(fake) { apiUrl ->
            val variables = mapOf("CI_API_V4_URL" to "$apiUrl/", "CI_PROJECT_ID" to "42", "GITLAB_TRIAGE_TOKEN" to TOKEN)
            assertEquals(0, wallE("--profile", PROFILE, env = variables))
            assertTrue(out.last().startsWith("1 work item(s) read from 42: 0 write(s)"), out.last())
            clear()
            assertEquals(0, wallE("--profile", PROFILE, "--project", "group/other", env = variables))
            assertTrue(out.last().startsWith("2 work item(s) read from group/other: "), out.last())
            clear()
            val profile = "build/wall-e-profile.json"
            writeFile(profile, readFile(PROFILE).replace("https://gitlab.example.org/api/v4", apiUrl).replace("example-group/example-project", "42"))
            assertEquals(0, wallE("--profile", profile, env = mapOf("CI_API_V4_URL" to "", "CI_PROJECT_ID" to "", "GITLAB_TRIAGE_TOKEN" to " $TOKEN\r\n")))
            assertTrue(out.last().startsWith("1 work item(s) read from 42: "), out.last())
        }
        assertEquals(emptyList(), err)
        assertEquals(0, fake.writeAttempts)
    }

    /** ci-robot R1, R3, R5, R8, R19: the real run prints its notes, its summary and each write, sends them in order, and exits 0; without reminders in the profile it prints nothing more, nor the name of the one tracker. */
    @Test
    fun runsTheDependencyRunForReal() {
        val fake = project()
        withTracker(fake) { apiUrl -> assertEquals(0, wallE(*real(apiUrl))) }
        assertEquals(
            listOf(
                "Mode: write (TRIAGE_DRY_RUN absent).",
                "Note: milestone \"Backlog\" not found: the must-have milestone is not set",
                "3 work item(s) read from group/app: 6 write(s) planned (1 ancestor labels and must-have milestone, 2 native links, " +
                    "2 propagation, 0 blocked-by sections, 1 derived states).",
                "#3: propagation: priority priority::3 (one level above #2 that it blocks)",
                "#2: \"blocked by\" link to #3",
                "#2: blocked-by section synchronised with the native links, normalised",
                "#2: propagation: priority priority::4 (default priority of an item in a dependency)",
                "#2: \"state::blocked\" set",
                "#1: ancestor labels theme:a",
            ),
            out,
        )
        assertEquals(emptyList(), err)
        assertEquals(listOf("theme:a:b", "theme:a"), fake.workItem(PROJECT, 1).labels)
        assertEquals(listOf("priority::4", "state::blocked"), fake.workItem(PROJECT, 2).labels)
        assertTrue("<!-- BLOCKERS:SYNC 3 -->" in fake.workItem(PROJECT, 2).description, fake.workItem(PROJECT, 2).description)
        assertEquals(listOf(3L), fake.links(PROJECT, 2).map { it.number })
        assertEquals(6, fake.writes.size)
    }

    /** ci-robot R1: a profile that holds a key no longer used and names no request tracker runs, which the standard error says, and the requests of a description keep their rows from one run to the next. */
    @Test
    fun keepsTheRequestsOfADescription() {
        val profile = "build/wall-e-older-profile.json"
        writeFile(profile, readFile(PROFILE).replace(Regex(",\\s*\"requestTracker\": \\{[^}]*\\}"), "").replaceFirst("\"dependencies\": {", "\"dependencies\": {\"requestLink\": \"(\","))
        val fake = project(item(1, section("https://requests.example.org/issues/901")))
        withTracker(fake) { apiUrl ->
            repeat(2) { assertEquals(0, wallE("--profile", profile, "--api-url", apiUrl, "--project", PROJECT), "$err") }
        }
        assertEquals(List(2) { "wall-e: profile $profile: dependencies.requestLink: no longer used, it can stay" }, err)
        assertTrue("\n| [#901](https://requests.example.org/issues/901) | Request | " in fake.workItem(PROJECT, 1).description, fake.workItem(PROJECT, 1).description)
    }

    /**
     * skeleton R25: with the addresses of a first profile, WALL-E writes a blocker as its number, which the tracker makes a link of, and a request at the address of the request tracker, also in
     * place of the links to the example that an earlier version wrote.
     */
    @Test
    fun writesNoAddressOfTheExample() {
        val profile = "build/wall-e-first-profile.json"
        writeFile(profile, readFile(PROFILE).replace("\"apiUrl\": \"https://requests.example.org\"", "\"apiUrl\": \"https://support.example.com\""))
        val fake = project(item(2, section("https://gitlab.example.org/example-group/example-project/-/issues/3", "https://requests.example.org/issues/901")), item(3))
        withTracker(fake) { apiUrl -> assertEquals(0, wallE("--profile", profile, "--api-url", apiUrl, "--project", PROJECT), "$err") }
        val written = fake.workItem(PROJECT, 2).description
        assertTrue("\n| #3 | Tracker | " in written && "\n| [#901](https://support.example.com/issues/901) | Request | " in written && "example.org" !in written, written)
    }

    /** ci-robot R2: the variable decides the mode, --dry-run forces the dry run, and an unknown value stops WALL-E. */
    @Test
    fun takesTheModeFromTheVariable() {
        val fake = project(item(1))
        withTracker(fake) { apiUrl ->
            suspend fun mode(variable: String?, vararg flag: String): String {
                clear()
                val env = mapOf("GITLAB_TRIAGE_TOKEN" to TOKEN) + listOfNotNull(variable?.let { "TRIAGE_DRY_RUN" to it })
                assertEquals(0, run(listOf(*flag) + real(apiUrl), env, out::add, err::add))
                return out.first()
            }
            assertEquals("Mode: write (TRIAGE_DRY_RUN absent).", mode(null))
            assertEquals("Mode: write (TRIAGE_DRY_RUN=\"\").", mode(""))
            assertEquals("Mode: dry run, nothing is written (TRIAGE_DRY_RUN=\" Yes \").", mode(" Yes "))
            assertEquals("Mode: write (TRIAGE_DRY_RUN=\"off\").", mode("off"))
            assertEquals("Mode: dry run, nothing is written (--dry-run).", mode("0", "--dry-run"))
            clear()
            assertEquals(2, wallE("--dry-run", *real(apiUrl), env = mapOf("GITLAB_TRIAGE_TOKEN" to TOKEN, "TRIAGE_DRY_RUN" to "maybe")))
            assertEquals(
                listOf(
                    "wall-e: TRIAGE_DRY_RUN=\"maybe\" is not recognised: 1, true, yes, y or on simulate; 0, false, no, n, off, " +
                        "empty or absent write. Nothing was written.",
                ),
                err,
            )
            assertEquals(emptyList(), out)
        }
        assertEquals(0, fake.writeAttempts)
    }

    /** ci-robot R4: above 500 writes the real run stops and the dry run goes on; the writes are sorted, capped, or all kept with --force. */
    @Test
    fun capsAndOrdersTheWrites() {
        val many = project(*(1L..501L).map { item(it, labels = listOf("theme:a:b")) }.toTypedArray())
        withTracker(many) { apiUrl ->
            assertEquals(3, wallE(*real(apiUrl)))
            assertEquals(
                listOf("wall-e: 501 writes planned, above the alert threshold of 500: the settings are probably wrong. Run again with --force if this is intended.") +
                    (1L..20L).map { "  #$it: ancestor labels theme:a" } + "Nothing was written.",
                err,
            )
            clear()
            val dry = mapOf("GITLAB_TRIAGE_TOKEN" to TOKEN, "TRIAGE_DRY_RUN" to "1")
            assertEquals(0, wallE(*real(apiUrl), env = dry))
            assertEquals("Dry run: in write mode, this run would stop here.", out[3])
            assertEquals("Slice of this run: 50 write(s), 451 postponed to the next run.", out[4])
            assertEquals("dry run: #501: ancestor labels theme:a", out[5])
            assertEquals(5 + 50 * 2, out.size)
            clear()
            assertEquals(0, wallE("--force", *real(apiUrl), env = dry))
            assertEquals("dry run: #501: ancestor labels theme:a", out[3])
            assertEquals(3 + 501 * 2, out.size)
        }
        assertEquals(0, many.writeAttempts)
        val fake = project()
        withTracker(fake) { apiUrl ->
            assertEquals(0, wallE("--max-writes", "0", *real(apiUrl)))
            assertEquals("Slice of this run: 0 write(s), 6 postponed to the next run.", out.last())
            assertEquals(0, fake.writeAttempts)
            clear()
            assertEquals(0, wallE("--max-writes", "2", *real(apiUrl)))
            assertEquals(listOf("#3: propagation: priority priority::3 (one level above #2 that it blocks)", "#2: \"blocked by\" link to #3"), out.takeLast(2))
            assertEquals(listOf("PUT", "POST"), fake.writes.map { it.method })
            clear()
            // The next run plans again what is left, and --force sends it all.
            assertEquals(0, wallE("--force", "--max-writes", "0", *real(apiUrl)))
            assertEquals(4, out.count { it.startsWith("#") })
        }
        assertEquals(6, fake.writes.size)
    }

    /** ci-robot R5, A1: the dry run prints the requests that the real run then sends, and sends none. */
    @Test
    fun dryRunPlansWhatTheRealRunSends() {
        // The native link exists, so the sync marker is the same in both runs.
        fun seed() = project(item(1, labels = listOf("theme:a:b")), item(2, section("#3")), item(3)).apply {
            addLink(PROJECT, 2, Link(77, 3, 1, LinkType.IS_BLOCKED_BY))
            addLink(PROJECT, 3, Link(77, 2, 1, LinkType.BLOCKS))
        }
        val dry = seed()
        withTracker(dry) { apiUrl -> assertEquals(0, wallE("--dry-run", *real(apiUrl))) }
        assertEquals(0, dry.writeAttempts)
        val planned = out.filter { it.startsWith("  ") }
        assertEquals(5, out.count { it.startsWith("dry run: #") })
        clear()
        val real = seed()
        withTracker(real) { apiUrl -> assertEquals(0, wallE(*real(apiUrl))) }
        assertEquals(real.writes.map { "  ${it.method} ${it.path}" + (it.body?.let { body -> " $body" } ?: "") }, planned)
        assertEquals(5, planned.size)
    }

    /** ci-robot R5: a write that fails is named, the others are sent, and the run exits 1. */
    @Test
    fun reportsFailedWrites() {
        // Item 99 is not in the project: the tracker refuses the link.
        val fake = project(item(2, section("#99")))
        withTracker(fake) { apiUrl -> assertEquals(1, wallE(*real(apiUrl))) }
        assertEquals(
            listOf("wall-e: #2: work item #2 was not found (HTTP 404)", "wall-e: 1 write(s) failed: they are tried again at the next run."),
            err,
        )
        assertEquals(listOf("PUT"), fake.writes.map { it.method }.distinct())
    }

    /** ci-robot R6, R15: a missing profile or token, an unknown option, an option without value and a bad cap are named (exit 2). */
    @Test
    fun namesMissingConfiguration() = runBlocking {
        assertEquals(2, wallE(env = emptyMap()))
        assertEquals(listOf("wall-e: missing --profile, GITLAB_TRIAGE_TOKEN"), err)
        clear()
        for (nothing in listOf("", " \r\n")) {
            assertEquals(2, wallE("--profile", PROFILE, env = mapOf("GITLAB_TRIAGE_TOKEN" to nothing)))
            assertEquals(listOf("wall-e: missing GITLAB_TRIAGE_TOKEN"), err)
            clear()
        }
        assertEquals(2, wallE("--write"))
        assertEquals(listOf("wall-e: unknown option --write") + USAGE.lines(), err)
        clear()
        assertEquals(2, wallE("--profile"))
        assertEquals("wall-e: option --profile needs a value", err.first())
        for (cap in listOf("-1", "x", "1.5")) {
            for (option in listOf("--max-writes", "--max-reminders")) {
                clear()
                assertEquals(2, wallE(option, cap, "--profile", PROFILE))
                assertEquals(listOf("wall-e: $option must be a whole number of 0 or more"), err)
            }
        }
        assertEquals(emptyList(), out)
    }

    /** ci-robot R6: a profile that cannot be read, is not valid or has no dependencies settings stops WALL-E (exit 2). */
    @Test
    fun reportsProfileProblems() = runBlocking {
        assertEquals(2, wallE("--profile", "no-such-profile.json"))
        assertEquals(listOf("wall-e: profile no-such-profile.json: cannot be read"), err)
        clear()
        assertEquals(2, wallE("--profile", ".."))
        assertEquals(listOf("wall-e: profile ..: cannot be read"), err)
        val example = readFile(PROFILE)
        val bad = "build/wall-e-bad-profile.json"
        writeFile(bad, example.replace("\"columns\": [\"Blocker\", ", "\"columns\": [").replace("\"nativeLinks\": true", "\"nativeLinks\": \"yes\""))
        clear()
        assertEquals(2, wallE("--profile", bad))
        assertEquals(
            listOf("wall-e: profile $bad: dependencies.columns: must hold from 5 to 5 items", "wall-e: profile $bad: dependencies.nativeLinks: expected true or false"),
            err,
        )
        writeFile(bad, example.substringBefore(",\n  \"dependencies\"") + "\n}\n")
        clear()
        assertEquals(2, wallE("--profile", bad))
        assertEquals(listOf("wall-e: profile $bad: no dependencies settings"), err)
        assertEquals(emptyList(), out)
    }

    /** ci-robot R6: WALL-E does not start on a tracker that the profile gives as read-only, unless it simulates (product R7). */
    @Test
    fun writesToNoReadOnlyTracker() {
        val fake = project()
        withTracker(fake) { apiUrl ->
            val product = "build/wall-e-product-profile.json"
            val tracker = """"name": "app", "provider": "gitlab", "apiUrl": "$apiUrl", "project": "$PROJECT""""
            fun listing(access: String) = readFile(PROFILE).replace(Regex("\"deliveryTracker\": \\{[^}]*\\}"), "\"product\": {\"trackers\": [{$tracker$access}]}").replace(Regex(",\\s*\"requestTracker\": \\{[^}]*\\}"), "")
            writeFile(product, listing(""))
            assertEquals(2, wallE("--profile", product))
            assertEquals(listOf("wall-e: app is read-only in the profile"), err)
            clear()
            assertEquals(0, wallE("--profile", product, "--dry-run"), "$err")
            assertEquals(0, fake.writeAttempts)
            writeFile(product, listing(", \"access\": \"write\""))
            assertEquals(0, wallE("--profile", product, "--force"), "$err")
        }
    }

    /** ci-robot R18, R19, R20: of several trackers, WALL-E reads and writes that of its pipeline only, under its access, and names it; without one it sends nothing (exit 2), and a repository of GitHub stops it (providers R39). */
    @Test
    fun worksOnTheTrackerOfItsPipeline() {
        val items = listOf(item(1, labels = listOf("theme:a:b")), item(2, section("#3")), item(3))
        val fake = FakeGitLab(TOKEN).apply { listOf(PROJECT, "group/lib", "group/doc").forEach { addProject(it, items) } }
        // Another GitLab, with a project of the same path: any request that reached it, with the token, would fail the run.
        val far = FakeGitLab(TOKEN).apply { fault = Fault.Status(500) }
        withTracker(fake) { apiUrl ->
            val farServer = FakeGitLabServer.start(far)
            try {
                val product = several(
                    "build/wall-e-several-trackers.json",
                    """"name": "app", "provider": "gitlab", "apiUrl": "$apiUrl", "project": "$PROJECT", "access": "write"""",
                    """"name": "far", "provider": "gitlab", "apiUrl": "${farServer.apiUrl}", "project": "group/lib", "access": "write"""",
                    """"name": "lib", "provider": "gitlab", "apiUrl": "$apiUrl", "project": "group/lib", "access": "write"""",
                    """"name": "doc", "provider": "gitlab", "apiUrl": "$apiUrl", "project": "group/doc"""",
                    """"name": "site", "provider": "github", "apiUrl": "https://api.github.com", "project": "group/site", "access": "write"""",
                )
                suspend fun inPipeline(vararg variables: Pair<String, String>) = wallE("--profile", product, env = mapOf("GITLAB_TRIAGE_TOKEN" to TOKEN, *variables))

                assertEquals(0, inPipeline("CI_API_V4_URL" to apiUrl, "CI_PROJECT_ID" to "42", "CI_PROJECT_PATH" to "group/lib"), "$err")
                assertEquals(emptyList(), err)
                assertEquals(listOf("Mode: write (TRIAGE_DRY_RUN absent).", "Tracker: lib, group/lib at $apiUrl."), out.take(2))
                assertTrue(out.any { it.startsWith("3 work item(s) read from group/lib: 6 write(s) planned") }, "$out")
                assertTrue(fake.writes.isNotEmpty() && fake.writes.all { "/projects/group%2Flib/" in it.path }, "${fake.writes}")

                val sent = fake.writeAttempts
                clear()
                assertEquals(2, inPipeline("CI_API_V4_URL" to apiUrl, "CI_PROJECT_PATH" to "group/doc"))
                assertEquals(listOf("wall-e: doc is read-only in the profile"), err)
                clear()
                assertEquals(2, inPipeline("GITHUB_API_URL" to "https://api.github.com", "GITHUB_REPOSITORY" to "group/site"))
                assertEquals(listOf("wall-e: the tracker site of the profile is github: this command knows GitLab only"), err)
                clear()
                assertEquals(2, inPipeline("CI_API_V4_URL" to apiUrl, "CI_PROJECT_ID" to "9", "CI_PROJECT_PATH" to "group/other"))
                assertTrue(err.single().startsWith("wall-e: profile $product: product: none of its delivery trackers is 9 or group/other at $apiUrl, the project of this run: it lists app ("), "$err")
                // The mode is the first line, printed before any request: without it, nothing was sent.
                assertEquals(emptyList(), out)
                assertEquals(sent, fake.writeAttempts)
            } finally {
                farServer.stop()
            }
        }
    }

    /** ci-robot R18: a blocker of another project of the profile, named by a section or by a native link, keeps its row and the blocked label, and nothing reaches the work item of its number here; native links that cannot be read stop the run (exit 2), unless the tracker takes no part in them. */
    @Test
    fun keepsTheBlockersOfOtherProjects() {
        val lib = "https://gitlab.example.org/group/lib/-/issues"
        val fake = project(item(2, section("$lib/3"), listOf("priority::1", "state::ready")), item(3, labels = listOf("priority::3")), item(4, labels = listOf("priority::1", "state::blocked")))
        fake.setNativeLinks(PROJECT, NativeLinks(4, blockedBy = listOf(LinkedItem("$lib/5", "Five", WorkItemState.OPEN))))
        withTracker(fake) { apiUrl ->
            // The other tracker is never asked: nothing answers at its address.
            fun profile(more: String = "") = several(
                "build/wall-e-other-projects.json", """"name": "app", "provider": "gitlab", "apiUrl": "$apiUrl", "project": "$PROJECT", "access": "write"$more""",
                """"name": "lib", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "group/lib"""",
            )
            suspend fun inPipeline(profile: String) = wallE("--profile", profile, env = mapOf("GITLAB_TRIAGE_TOKEN" to TOKEN, "CI_API_V4_URL" to apiUrl, "CI_PROJECT_PATH" to PROJECT))

            assertEquals(0, inPipeline(profile()), "$err")
            assertEquals("| [group/lib#3]($lib/3) | Tracker | - | - | **blocking** |", fake.workItem(PROJECT, 2).description.lines().last { it.startsWith("| ") })
            assertEquals(listOf("priority::1", "state::blocked"), fake.workItem(PROJECT, 2).labels)
            assertEquals(setOf("/projects/group%2Fapp/issues/2"), fake.writes.map { it.path.substringAfter("/api/v4") }.toSet())

            val sent = fake.writeAttempts
            clear()
            fake.failingQueries = setOf("NativeLinks")
            assertEquals(2, inPipeline(profile()))
            assertTrue(err.last().startsWith("wall-e: the links of app with other projects cannot be read: "), "$err")
            assertEquals(sent, fake.writeAttempts)
            clear()
            assertEquals(0, inPipeline(profile(""", "parts": ["backlog"]""")), "$err")
        }
    }

    /** providers R39: a profile of another tracker stops WALL-E before any request (exit 2). */
    @Test
    fun knowsGitLabOnly() = runBlocking {
        val other = "build/wall-e-github-profile.json"
        writeFile(other, readFile(PROFILE).replace("\"provider\": \"gitlab\"", "\"provider\": \"github\""))
        assertEquals(2, wallE("--profile", other))
        assertEquals(listOf("wall-e: the tracker of the profile is github: this command knows GitLab only"), err)
        assertEquals(emptyList(), out)
    }

    /** ci-robot R6: a failed read exits 2 with the message of providers R5, after the mode line. */
    @Test
    fun reportsReadErrors() {
        val fake = project()
        withTracker(fake) { apiUrl ->
            assertEquals(2, wallE("--profile", PROFILE, "--api-url", apiUrl, "--project", "group/unknown"))
            assertEquals(listOf("wall-e: project group/unknown was not found (HTTP 404)"), err)
            clear()
            fake.fault = Fault.Status(401)
            assertEquals(2, wallE(*real(apiUrl)))
            assertEquals(listOf("wall-e: the token was refused (HTTP 401)"), err)
            assertEquals(listOf("Mode: write (TRIAGE_DRY_RUN absent)."), out)
        }
        clear()
        runBlocking { assertEquals(2, wallE("--profile", PROFILE, "--api-url", "http://127.0.0.1:1/api/v4")) }
        // What the HTTP library says, then the message.
        assertTrue(err.first().startsWith("wall-e: cannot reach 127.0.0.1: ") && "CURLE_COULDNT_CONNECT" in err.first(), err.first())
        assertEquals("wall-e: cannot reach 127.0.0.1: the connection failed", err[1])
        assertTrue(err.size == 3 && err[2].startsWith("wall-e: no proxy variable is set"), err.toString())
        assertEquals(0, fake.writeAttempts)
    }

    /**
     * ci-robot R21: a read without answer names the proxy variable libcurl follows, and no line holds its value. libcurl
     * reads the variables of the process, not these: the run through a real proxy is continuous-integration R11's.
     */
    @Test
    fun namesTheProxyVariableWithoutItsValue() = runBlocking {
        val secret = "http://someone:s3cret@proxy.example.org:3128"
        val env = mapOf("GITLAB_TRIAGE_TOKEN" to TOKEN, "HTTPS_PROXY" to "", "all_proxy" to "unused", "http_proxy" to secret)
        assertEquals(2, wallE("--profile", PROFILE, "--api-url", "http://127.0.0.1:1/api/v4", env = env))
        assertEquals(
            "wall-e: the run goes by the proxy of http_proxy, unless no_proxy lists 127.0.0.1: check the address in http_proxy, " +
                "that this proxy runs and lets 127.0.0.1 through, and the user name and password it may ask for.",
            err.last(),
        )
        assertTrue((out + err).none { "s3cret" in it || "someone" in it || "proxy.example.org" in it }, err.toString())

        fun hint(url: String, detail: String, vararg env: Pair<String, String>) =
            wayHint(noAnswer(NoAnswer.FAILED, detail), url, mapOf(*env))
        assertEquals(
            "the name of the proxy in HTTPS_PROXY is not known here: check HTTPS_PROXY.",
            hint("https://tracker.example.org", "CURLE_COULDNT_RESOLVE_PROXY", "HTTPS_PROXY" to secret, "all_proxy" to secret),
        )
        assertTrue("proxy of ALL_PROXY" in hint("https://tracker.example.org", "x", "http_proxy" to secret, "ALL_PROXY" to secret)!!)
        assertEquals(
            "no proxy variable is set for this address: where the runner reaches tracker.example.org through a proxy only, set https_proxy.",
            hint("https://tracker.example.org/api/v4", "x", "http_proxy" to secret),
        )
    }

    /** ci-robot R22: a refused certificate names SSL_CERT_FILE, whatever the proxy, and says when it names no file. */
    @Test
    fun saysWhatToCheckAboutCertificates() {
        fun hint(detail: String, file: String?) = wayHint(
            noAnswer(NoAnswer.UNTRUSTED_CERTIFICATE, detail),
            "https://tracker.example.org",
            listOfNotNull("https_proxy" to "http://proxy.example.org:3128", file?.let { "SSL_CERT_FILE" to it }).toMap(),
        )!!
        val refused = "CURLE_PEER_FAILED_VERIFICATION"
        val unreadable = "CURLE_SSL_CACERT_BADFILE"
        val bundle = "/etc/ssl/certs/ca-certificates.crt"
        assertTrue(hint(refused, null).startsWith("where an authority of your company signed the certificate of tracker.example.org"))
        assertTrue(hint(refused, "../gradle.properties").startsWith("check that the file SSL_CERT_FILE names"))
        assertTrue(hint(refused, "no-such-file").startsWith("SSL_CERT_FILE names no file, so $bundle was used: where an authority"))
        assertTrue(hint(unreadable, null).startsWith("no certificate can be read from $bundle: install ca-certificates"))
        assertTrue(hint(unreadable, "../gradle.properties").startsWith("no certificate can be read from the file that SSL_CERT_FILE names"))
        assertTrue(hint(unreadable, "..").startsWith("SSL_CERT_FILE names no file, so $bundle was used: no certificate can be read"))
    }

    private fun noAnswer(why: NoAnswer, detail: String) = TrackerException(
        TrackerError.Unreachable("tracker.example.org", why),
        ErrorDescription.Network("connect", "https://tracker.example.org", detail),
    )

    /** ci-robot R6: neither output ever shows the token, on success or failure, nor when a request cannot carry it. */
    @Test
    fun outputNeverShowsTheToken() {
        val fake = project()
        withTracker(fake) { apiUrl ->
            for (fault in listOf(Fault.Status(401), Fault.Status(500), Fault.Redirect("https://gitlab.example.org/x"), Fault.Body("{"), null)) {
                fake.fault = fault
                wallE(*real(apiUrl))
            }
            assertEquals(2, wallE(*real(apiUrl), env = mapOf("GITLAB_TRIAGE_TOKEN" to "$TOKEN\r$TOKEN")))
        }
        // A line for each failure, and what the decoder says of the body that is not JSON.
        assertEquals(6, err.size)
        assertEquals("wall-e: the token holds a line break or another character that a request cannot carry, copy it again", err.last())
        assertTrue(out.size > 4)
        assertTrue((out + err).none { TOKEN in it })
    }

    /** ci-robot R7: the Curl engine reads and writes over HTTP. */
    @Test
    fun readsOverHttpWithCurl() {
        val fake = project()
        withTracker(fake) { apiUrl -> assertEquals(0, wallE("--max-writes", "1", *real(apiUrl))) }
        assertEquals(listOf("PUT"), fake.writes.map { it.method })
    }

    /** ci-robot R7: the CA bundle is the file of SSL_CERT_FILE when it names one, the system path otherwise. */
    @Test
    fun caBundleFollowsSslCertFile() {
        assertEquals("../gradle.properties", caBundle(mapOf("SSL_CERT_FILE" to "../gradle.properties")))
        assertEquals("/etc/ssl/certs/ca-certificates.crt", caBundle(emptyMap()))
        assertEquals("/etc/ssl/certs/ca-certificates.crt", caBundle(mapOf("SSL_CERT_FILE" to "")))
        assertEquals("/etc/ssl/certs/ca-certificates.crt", caBundle(mapOf("SSL_CERT_FILE" to "no-such-file.pem")))
        assertEquals("/etc/ssl/certs/ca-certificates.crt", caBundle(mapOf("SSL_CERT_FILE" to "..")))
    }

    /** ci-robot R8, R15, R16: with reminders in the profile, the dry run prints the reminder, the follow-up and the lift after the dependency run, with the requests the real run then sends; --max-reminders caps them. */
    @Test
    fun remindsAfterTheDependencyRun() {
        val now = Instant.parse("2026-03-18T07:00:00Z")
        fun dated(number: Long, created: String, vararg labels: String) =
            item(number, labels = labels.toList()).copy(author = "ana", createdAt = created, updatedAt = created)
        fun seed() = project(
            dated(1, "2026-03-10T09:00:00Z"),
            dated(2, "2026-03-11T09:00:00Z", "needs-categorisation", "priority::2", "theme:a", "state::ready"),
            dated(3, "2026-03-05T09:00:00Z", "needs-categorisation"),
        ).apply { addComment(PROJECT, 3, Comment("@ana a reminder\n\n<!-- categorisation-reminder -->")) }
        suspend fun remind(apiUrl: String, vararg options: String) =
            run(listOf(*options, "--profile", EXAMPLE, "--api-url", apiUrl, "--project", PROJECT), mapOf("GITLAB_TRIAGE_TOKEN" to TOKEN), out::add, err::add, now)
        val issues = "/api/v4/projects/group%2Fapp/issues"
        val dry = seed()
        withTracker(dry) { apiUrl -> assertEquals(0, remind(apiUrl, "--dry-run")) }
        assertEquals(0, dry.writeAttempts)
        assertEquals(emptyList(), err)
        assertEquals(
            listOf(
                "3 work item(s) read from group/app: 0 write(s) planned (0 ancestor labels and must-have milestone, 0 native links, " +
                    "0 propagation, 0 blocked-by sections, 0 derived states).",
                "Reminders: 1 work item(s) to remind, 1 possible follow-up(s), 1 marker(s) to lift (criteria: Priority, Theme, State; " +
                    "reminder after 2 day(s), to the author since 2026-01-01, to the assignees before).",
                "dry run: #1: reminder to @ana: missing Priority, Theme, State",
                "  PUT $issues/1 {\"add_labels\":\"needs-categorisation\"}",
            ),
            out.drop(2).take(4),
        )
        assertTrue(out[6].startsWith("  POST $issues/1/notes {\"body\":\"@ana Please complete the categorisation of this work item. It misses:\\n\\n- **Priority**: only one `priority::…`\\n"), out[6])
        assertEquals("dry run: #3: follow-up 1/3 to @ana: missing Priority, Theme, State", out[7])
        assertTrue(out[8].startsWith("  POST $issues/3/notes {\"body\":\"@ana Reminder 1/3: "), out[8])
        assertEquals(
            listOf(
                "dry run: #2: marker lifted: the work item is complete",
                "  PUT $issues/2 {\"remove_labels\":\"needs-categorisation,needs-categorisation-no-answer\"}",
                "Coverage: 0 incomplete work item(s) left to remind (0 created since 2026-01-01, 0 earlier), 0 follow-up(s) postponed, " +
                    "0 write(s) of the dependency run postponed.",
                "Every open work item was reviewed.",
            ),
            out.drop(9),
        )
        val planned = out.filter { it.startsWith("  ") }
        clear()
        val real = seed()
        withTracker(real) { apiUrl -> assertEquals(0, remind(apiUrl)) }
        assertEquals(real.writes.map { "  ${it.method} ${it.path} ${it.body}" }, planned)
        assertEquals(listOf("needs-categorisation"), real.workItem(PROJECT, 1).labels)
        assertEquals(listOf("priority::2", "theme:a", "state::ready"), real.workItem(PROJECT, 2).labels)
        assertEquals(2, real.comments(PROJECT, 3).size)
        assertTrue(real.comments(PROJECT, 1).single().body.endsWith("\n\n<!-- categorisation-reminder -->"))
        assertEquals(3, out.count { it.startsWith("#") })
        clear()
        val capped = seed()
        withTracker(capped) { apiUrl -> assertEquals(0, remind(apiUrl, "--max-reminders", "0")) }
        assertEquals("Slice of this run: 0 reminder(s), 1 postponed to the next run; 0 follow-up(s), 1 postponed.", out[4])
        assertEquals(listOf("#2: marker lifted: the work item is complete"), out.filter { it.startsWith("#") })
        assertEquals(listOf("PUT"), capped.writes.map { it.method })
        assertEquals(emptyList(), err)
    }

    /** ci-robot R7: `wall-e --help` prints the usage and exits 0. */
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

@OptIn(ExperimentalForeignApi::class)
private fun writeFile(path: String, text: String) {
    val file = fopen(path, "w") ?: error("cannot write $path")
    try {
        fputs(text, file)
    } finally {
        fclose(file)
    }
}
