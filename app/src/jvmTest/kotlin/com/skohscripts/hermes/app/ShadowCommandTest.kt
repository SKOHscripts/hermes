package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.parseProfile
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShadowCommandTest {
    private val dir = createTempDirectory("hermes-shadow")
    private val example = Json.parseToJsonElement(File("../profiles/example.json").readText()).jsonObject
    private val project = parseProfile(example.toString()).deliveryTracker.project
    private val file = dir.resolve("rewrite.json")
    private val out = mutableListOf<String>()
    private val err = mutableListOf<String>()

    private val start = "<!-- STEERING:START -->"
    private val end = "<!-- STEERING:END -->"
    private val neutral = "$start\nShadow run: a neutral block in place of the steering block.\n$end"
    private val items = listOf(
        item(1, "Team line.\n\n$start\n| Final priority | 2 |\n$end\n\nAfter the block."),
        item(2, ""),
        // The image is in the block the change replaces: the guard refuses to lose it.
        item(3, "Intro.\n\n$start\n![shot](/uploads/0123456789abcdef0123456789abcdef/shot.png)\n$end"),
    )
    private val fake = FakeGitLab(TEST_TOKEN).apply { addProject(project, items) }

    private fun item(number: Long, description: String) = WorkItem(number, "Item $number", WorkItemState.OPEN, "", description)

    private fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()).joinToString("") { "%02x".format(it) }

    /** Runs the command against the synthetic tracker served on this machine, with the example profile as [edit] leaves it. */
    private fun run(
        vararg args: String = arrayOf(file.toString()),
        token: String? = TEST_TOKEN,
        edit: (JsonObject) -> JsonObject = { it },
    ): Int = runBlocking {
        out.clear()
        err.clear()
        val server = FakeGitLabServer.start(fake)
        try {
            val tracker = JsonObject(example.getValue("deliveryTracker").jsonObject + ("apiUrl" to JsonPrimitive(server.apiUrl)))
            val profile = dir.resolve("profile.json").toFile().apply { writeText(edit(JsonObject(example + ("deliveryTracker" to tracker))).toString()) }
            val env = buildMap {
                put("XDG_DATA_HOME", dir.resolve("data").toString())
                token?.let { put(TOKEN_VARIABLE, it) }
            }
            shadowCommand(args.toList() + listOf("--profile", profile.path), env, MemoryKeyring(), out::add, err::add, progressStep = 2)
        } finally {
            server.stop()
        }
    }

    /** providers R33: each work item is planned once, in order, and the file says the verdict and the writes; nothing is sent. */
    @Test
    fun plansTheChangeOfEveryWorkItem() {
        assertEquals(0, run(), "$err")
        assertEquals(listOf("shadow run: 3 work item(s), 2 written, 1 refused; nothing was sent to the tracker", "$file"), out)
        // Its progress, on the error output: a long run does not stay silent until its last line.
        assertEquals(
            listOf(
                "shadow run: reading the work items of the project, open and closed...",
                "shadow run: 3 work item(s) to plan; nothing is sent to the tracker",
                "shadow run: 2 / 3 work item(s)",
            ),
            err,
        )
        // Windows gives a file the rights of its folder.
        if ("posix" in FileSystems.getDefault().supportedFileAttributeViews()) assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)))

        val written = Json.parseToJsonElement(file.readText()).jsonObject
        assertEquals(JsonPrimitive(1), written["format"])
        val records = written.getValue("items").jsonArray.map { it.jsonObject }
        assertEquals(listOf(1L, 2L, 3L), records.map { it.getValue("number").jsonPrimitive.content.toLong() })
        assertEquals(items.map { sha256(it.description) }, records.map { it.getValue("live").jsonPrimitive.content })
        assertEquals(listOf("written", "written", "refused"), records.map { it.getValue("verdict").jsonPrimitive.content })
        assertEquals(listOf(emptyList(), emptyList(), listOf("lostAttachments")), records.map { record -> record.getValue("problems").jsonArray.map { it.jsonPrimitive.content } })

        fun write(description: String, number: Int) = Json.parseToJsonElement(
            """[{"method":"PUT","path":"/api/v4/projects/example-group%2Fexample-project/issues/$number",
                "body":{"description":${JsonPrimitive(description)},"add_labels":"hermes-shadow-added","remove_labels":"hermes-shadow-removed"}}]""",
        )
        // The block in place is replaced where it stands; a description without one gets it as its last lines.
        assertEquals(write("Team line.\n\n$neutral\n\nAfter the block.", 1), records[0]["writes"])
        assertEquals(write("$neutral\n", 2), records[1]["writes"])
        assertEquals(Json.parseToJsonElement("[]"), records[2]["writes"])

        // The tracker received reads only, and holds what it held.
        assertEquals(emptyList(), fake.writes)
        assertEquals(items.map { it.description }, items.map { fake.workItem(project, it.number).description })
    }

    /** providers R33, R39: the command says why it cannot run, with exit code 2, and leaves no file. */
    @Test
    fun refusesWhatItCannotRun() {
        fun refused(vararg args: String = arrayOf(file.toString()), token: String? = TEST_TOKEN, edit: (JsonObject) -> JsonObject = { it }): List<String> {
            assertEquals(2, run(*args, token = token, edit = edit))
            assertEquals(emptyList(), out)
            assertFalse(file.exists())
            return err.toList()
        }
        assertTrue("hermes shadow FILE [--profile PATH]" in USAGE)
        assertEquals(listOf("shadow needs the file to write", USAGE), refused(*arrayOf()))
        assertEquals(listOf("unknown option --write", USAGE), refused("$file", "--write"))
        assertEquals(listOf("unknown option other.json", USAGE), refused("$file", "other.json"))
        assertEquals(listOf("profile example names no managed region: the shadow run needs its steering markers"), refused { JsonObject(it - "dependencies" - "priorities") })
        val github = refused { profile ->
            JsonObject(profile + ("deliveryTracker" to JsonObject(profile.getValue("deliveryTracker").jsonObject + ("provider" to JsonPrimitive("github")))))
        }
        assertEquals(listOf("the tracker of the profile is github: this command knows GitLab only"), github)
        assertTrue(refused(token = null).first().startsWith("no token for the delivery tracker of profile example"))
        // The tracker is asked once the command says that it reads: its refusal comes after that line.
        assertEquals(
            listOf("shadow run: reading the work items of the project, open and closed...", "shadow run: the token was refused (HTTP 401)"),
            refused(token = "another-token"),
        )
        val missing = dir.resolve("missing").resolve("rewrite.json")
        assertEquals(2, run("$missing"))
        assertTrue(err.last().startsWith("cannot write $missing: "), "$err")
        assertFalse(missing.exists())

        // A command of its own: the window launcher adds nothing to it, and the server options are not its own.
        assertEquals(listOf("unknown option --dry-run", USAGE), launched("shadow", "$file", "--dry-run"))
    }

    private fun launched(vararg args: String): List<String> = runBlocking {
        err.clear()
        val launch = launch(args.toList(), emptyMap(), MemoryKeyring(), out::add, err::add) { null }
        assertEquals(2, (launch as Launch.Exit).code)
        err.toList()
    }
}
