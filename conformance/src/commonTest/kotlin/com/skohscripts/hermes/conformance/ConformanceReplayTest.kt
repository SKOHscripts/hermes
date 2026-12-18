package com.skohscripts.hermes.conformance

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.guards.DescriptionProblem
import com.skohscripts.hermes.core.guards.DescriptionRules
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.guards.TimestampLines
import com.skohscripts.hermes.core.guards.descriptionProblems
import com.skohscripts.hermes.core.guards.isFinishedStatus
import com.skohscripts.hermes.core.guards.moveBlockToEnd
import com.skohscripts.hermes.core.guards.replaceOrAppendBlock
import com.skohscripts.hermes.core.guards.sameBlockContent
import com.skohscripts.hermes.core.guards.textileCellText
import com.skohscripts.hermes.core.guards.writeAllowed
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConformanceReplayTest {
    /** The domains whose rewrite has started: each of their fixture files needs a replay. */
    private val startedDomains: Set<String> = setOf("guards")

    /** The replays, by domain and function; each compares the cases of one fixture file (docs/spec/conformance.md). */
    private val replays: Map<Pair<String, String>, (JsonObject) -> Unit> = mapOf(
        ("guards" to "descriptionGuard") to cases { problems(descriptionProblems(it.text("old"), it.text("new"), workItemRules(it))) },
        ("guards" to "requestDescriptionGuard") to cases {
            problems(descriptionProblems(it.text("old"), it.text("new"), DescriptionRules(REQUEST_ATTACHMENTS, markers(it))))
        },
        ("guards" to "steeringBlockSame") to cases { JsonPrimitive(sameBlockContent(it.text("a"), it.text("b"), timestamps(it))) },
        ("guards" to "requestBlockSame") to cases { JsonPrimitive(sameBlockContent(it.text("a"), it.text("b"), timestamps(it))) },
        ("guards" to "steeringBlockUpsert") to cases {
            JsonPrimitive(replaceOrAppendBlock(it.text("description"), it.text("block")!!, markers(it)))
        },
        ("guards" to "requestBlockUpsert") to cases { JsonPrimitive(moveBlockToEnd(it.text("description"), it.text("block")!!, markers(it))) },
        ("guards" to "requestCellText") to cases { JsonPrimitive(textileCellText(it.text("text"))) },
        ("guards" to "finishedRequestStatus") to cases { JsonPrimitive(isFinishedStatus(it.text("status"), it.strings("finishedStatuses")!!)) },
        ("providers" to "errorDescription") to cases { errorDescription(it["error"]!!.jsonObject) },
        ("guards" to "writeLock") to cases {
            val allowed = writeAllowed(
                it.text("method")!!, it.text("path")!!, it.strings("required")!!.toSet(), it.strings("roleCapabilities")?.toSet(),
                READ_ONLY_PATHS,
            )
            JsonPrimitive(allowed)
        },
    )

    /** build R9: every fixture of a started domain is replayed, the others are pending, and the counts are printed. */
    @Test
    fun replaysEveryFixture() {
        // Both test tasks run in the module directory.
        val files = jsonFiles(Path("fixtures"))
        var replayed = 0
        var pending = 0
        val missing = mutableListOf<String>()
        for (file in files) {
            val fixture = Json.parseToJsonElement(SystemFileSystem.source(file).buffered().use { it.readString() }).jsonObject
            val domain = fixture["domain"]!!.jsonPrimitive.content
            val replay = replays[domain to fixture["function"]!!.jsonPrimitive.content]
            when {
                replay != null -> replay(fixture).also { replayed++ }
                domain in startedDomains -> missing += file.toString()
                else -> pending++
            }
        }
        assertTrue(missing.isEmpty(), "fixtures of a started domain without a replay: ${missing.joinToString()}")
        println("conformance: $replayed files replayed, $pending pending (domains not rewritten yet).")
    }

    /** A replay that computes each case's output from its input and compares it with the expected one. */
    private fun cases(compute: (JsonObject) -> JsonElement): (JsonObject) -> Unit = { fixture ->
        for (case in fixture["cases"]!!.jsonArray.map { it.jsonObject }) {
            val name = "${fixture["function"]!!.jsonPrimitive.content}/${case["id"]!!.jsonPrimitive.content}"
            assertEquals(case["expected"], compute(case["input"]!!.jsonObject), name)
        }
    }

    private fun JsonObject.text(key: String): String? = this[key]!!.jsonPrimitive.contentOrNull

    private fun JsonObject.strings(key: String): List<String>? = (this[key] as? JsonArray)?.map { it.jsonPrimitive.content }

    private fun markers(input: JsonObject) = input["steeringMarkers"]!!.jsonObject.let { Markers(it.text("start")!!, it.text("end")!!) }

    private fun timestamps(input: JsonObject) =
        input["timestampLines"]!!.jsonObject.let { TimestampLines(it.text("syncLinePrefix")!!, it.text("modifiedRowLabel")!!) }

    private fun workItemRules(input: JsonObject) =
        DescriptionRules(GitLabTracker.ATTACHMENTS, markers(input), listOf(input["section"]!!.jsonObject.text("heading")!!))

    /** The description of a failure (providers R6), in the fixture's shape. */
    private fun errorDescription(error: JsonObject): JsonObject = buildJsonObject {
        when (error.text("kind")) {
            "http" -> {
                val description = ErrorDescription.Http.of(error["status"]!!.jsonPrimitive.int, error.text("url")!!, error.text("body")!!)
                put("kind", "http")
                put("status", description.status)
                put("url", description.url)
                put("body", description.body)
            }
            else -> {
                val description = ErrorDescription.Network(error.text("error")!!, error.text("url")!!, error.text("detail")!!)
                put("kind", "network")
                put("error", description.error)
                put("url", description.url)
                put("detail", description.detail)
                put("tlsHint", description.tlsHint)
            }
        }
    }

    private fun problems(problems: List<DescriptionProblem>) = JsonArray(
        problems.map { problem ->
            buildJsonObject {
                when (problem) {
                    DescriptionProblem.Erased -> put("kind", "erased")
                    is DescriptionProblem.LostAttachments -> {
                        put("kind", "lostAttachments")
                        put("names", JsonArray(problem.names.map(::JsonPrimitive)))
                    }
                    is DescriptionProblem.LostLines -> {
                        put("kind", "lostLines")
                        put("lines", JsonArray(problem.lines.map(::JsonPrimitive)))
                        put("others", problem.others)
                    }
                }
            }
        },
    )

    private fun jsonFiles(directory: Path): List<Path> = SystemFileSystem.list(directory).sortedBy { it.name }.flatMap {
        when {
            SystemFileSystem.metadataOrNull(it)?.isDirectory == true -> jsonFiles(it)
            it.name.endsWith(".json") -> listOf(it)
            else -> emptyList()
        }
    }

    private companion object {
        // The request tracker's syntax, which its connector will declare (docs/spec/guards.md § Business rules): an
        // attachment link compares whole, an inline image by file name. The delivery tracker's is GitLabTracker's.
        val REQUEST_ATTACHMENTS = listOf(
            Regex("attachment:[^\\s|)\\]\"'>]+"),
            Regex("!\\s*(?:\\{[^}]*\\}|[<>=])?\\s*([^\\s!()]+\\.(?:png|jpe?g|gif|bmp|svg|webp|tiff?))", RegexOption.IGNORE_CASE),
        )
        // The reference's query endpoint, for the lock's own fixture; the GitLab connector declares none (providers R14).
        val READ_ONLY_PATHS = listOf("/api/graphql")
    }
}
