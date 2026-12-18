package com.skohscripts.hermes.conformance

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.dependencies.BlockerRow
import com.skohscripts.hermes.core.dependencies.Cause
import com.skohscripts.hermes.core.dependencies.DependencyItem
import com.skohscripts.hermes.core.dependencies.SectionFormat
import com.skohscripts.hermes.core.dependencies.blockerRows
import com.skohscripts.hermes.core.dependencies.blockerStatus
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.derivedStateChange
import com.skohscripts.hermes.core.dependencies.descriptionsEquivalent
import com.skohscripts.hermes.core.dependencies.isBlocked
import com.skohscripts.hermes.core.dependencies.mergeBlockers
import com.skohscripts.hermes.core.dependencies.propagationPlan
import com.skohscripts.hermes.core.guards.DescriptionProblem
import com.skohscripts.hermes.core.guards.DescriptionRules
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.guards.blockedBySection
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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.long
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
        ("dependencies" to "blockedBySectionBounds") to cases { input ->
            blockedBySection(input.text("description")!!, sectionFormat(input).headings)
                ?.let { buildJsonObject { put("start", it.first); put("end", it.last + 1) } } ?: JsonNull
        },
        ("dependencies" to "blockedBySection") to cases { input ->
            val declared = declaredBlockers(input.text("description"), sectionFormat(input))
            buildJsonObject {
                put("workItems", numbers(declared.workItems))
                put("requests", numbers(declared.requests))
                put("liftedRequests", numbers(declared.liftedRequests))
            }
        },
        ("dependencies" to "blockedByRows") to cases { input -> JsonArray(blockerRows(input.text("description"), sectionFormat(input)).map(::row)) },
        ("dependencies" to "descriptionsEquivalent") to cases { JsonPrimitive(descriptionsEquivalent(it.text("a"), it.text("b"))) },
        ("dependencies" to "mergeBlockers") to cases {
            numbers(mergeBlockers(it.longs("description")!!, it.longs("native")!!, it.longs("synced")))
        },
        ("dependencies" to "blockerStatus") to cases {
            JsonPrimitive(camel(blockerStatus((it["blocker"] as? JsonObject)?.let { blocker -> item(blocker) }, it.strings("nearFinal")!!)))
        },
        ("dependencies" to "isBlocked") to cases { input ->
            val read = input["workItems"]!!.jsonArray.map { item(it.jsonObject) }.associateBy { it.id }
            JsonPrimitive(isBlocked(item(input["item"]!!.jsonObject), read, input.strings("nearFinal")!!))
        },
        ("dependencies" to "blockedLabelChange") to cases { input ->
            val change = derivedStateChange(
                input.strings("labels")!!, input["blocked"]!!.jsonPrimitive.boolean, input.text("blockedLabel"), input.text("fallbackState"),
                input.strings("states")!!,
            )
            buildJsonObject {
                put("add", JsonArray(change.addLabels.map(::JsonPrimitive)))
                put("remove", JsonArray(change.removeLabels.map(::JsonPrimitive)))
            }
        },
        ("dependencies" to "propagationPlan") to cases { input ->
            val versions = (input["requestVersions"] as? JsonObject).orEmpty().map { (id, version) -> id.toLong() to version.jsonPrimitive.content }.toMap()
            val plan = propagationPlan(
                input["workItems"]!!.jsonArray.map { item(it.jsonObject) }, versions, input["lowestPriority"]!!.jsonPrimitive.int,
                input.text("releaseSuffix")!!,
            )
            buildJsonObject {
                put(
                    "changes",
                    JsonArray(
                        plan.changes.map { change ->
                            buildJsonObject {
                                put("item", change.item)
                                put("priority", change.priority)
                                put("priorityCause", cause(change.priorityCause))
                                put("release", change.release)
                                put("releaseCause", cause(change.releaseCause))
                            }
                        },
                    ),
                )
                put("cycles", numbers(plan.cycles))
                put("ties", JsonArray(plan.ties.map { buildJsonObject { put("blocked", it.blocked); put("blocker", it.blocker) } }))
            }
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
            if (name in EXPORT_DEFECTS) continue
            assertEquals(case["expected"], compute(case["input"]!!.jsonObject), name)
        }
    }

    private fun JsonObject.text(key: String): String? = this[key]!!.jsonPrimitive.contentOrNull

    private fun JsonObject.strings(key: String): List<String>? = (this[key] as? JsonArray)?.map { it.jsonPrimitive.content }

    private fun JsonObject.longs(key: String): List<Long>? = (this[key] as? JsonArray)?.map { it.jsonPrimitive.long }

    private fun numbers(values: List<Long>) = JsonArray(values.map(::JsonPrimitive))

    /** An enum constant's name as the fixtures write it: `DEVELOPMENT_FINISHED` is `developmentFinished`. */
    private fun camel(value: Enum<*>) = value.name.lowercase().split('_').let { it.first() + it.drop(1).joinToString("") { word -> word.replaceFirstChar(Char::uppercase) } }

    /** A work item of a dependencies fixture: absent keys are the model's defaults. */
    private fun item(input: JsonObject) = DependencyItem(
        id = input["id"]?.jsonPrimitive?.long ?: 0,
        open = input["open"]!!.jsonPrimitive.boolean,
        labels = input.strings("labels").orEmpty(),
        blockedBy = input.longs("blockedBy").orEmpty(),
        requestBlockers = input.longs("requestBlockers").orEmpty(),
        liftedRequests = input.longs("liftedRequests").orEmpty(),
        priority = (input["priority"] as? JsonPrimitive)?.contentOrNull?.toInt(),
        release = (input["release"] as? JsonPrimitive)?.contentOrNull,
    )

    private fun cause(cause: Cause?): JsonElement = cause?.let {
        buildJsonObject {
            put("kind", camel(it.kind))
            put("items", numbers(it.items))
        }
    } ?: JsonNull

    private fun row(row: BlockerRow) = buildJsonObject {
        put("id", row.id)
        put("source", camel(row.source))
        put("version", row.version)
        put("status", row.status)
        put("lifted", row.lifted)
    }

    /**
     * The section of a dependencies fixture: its heading, sources, lifted word and context markers; the texts it does not
     * give are invented here, and the link syntax is the reference trackers', held until their connectors declare it.
     */
    private fun sectionFormat(input: JsonObject): SectionFormat {
        val section = input["section"]!!.jsonObject
        return SectionFormat(
            headings = listOf(section.text("heading")!!),
            columns = listOf("Blocker", "Source", "Version", "Status", "Blocking"),
            workItemSource = section.text("workItemSource")!!,
            requestSource = section.text("requestSource")!!,
            liftedWords = listOf(section.text("liftedWord")!!),
            blockingWord = "**blocking**",
            openWord = "open",
            developmentFinishedWord = "development finished",
            closedWord = "closed",
            help = "_Add a work item number or a request link here._",
            table = Markers("<!-- BLOCKERS:START -->", "<!-- BLOCKERS:END -->"),
            syncMarker = "<!-- BLOCKERS:SYNC {ids} -->",
            contextMarkers = input["contextMarkers"]!!.jsonObject.let { Markers(it.text("start")!!, it.text("end")!!) },
            workItemLink = WORK_ITEM_LINK,
            requestLink = REQUEST_LINK,
            workItemUrl = null,
            requestUrl = null,
        )
    }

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
        // Cases whose expected output the exporter computed on another text than the one it wrote, skipped by name until
        // they are exported again (docs/spec/dependencies.md, open question 5): the section's end is offset by the
        // translation of the lifted word.
        val EXPORT_DEFECTS = setOf("blockedBySectionBounds/table", "blockedBySectionBounds/context-ignored")
        // The reference trackers' links, which their connectors will declare with the run (docs/spec/dependencies.md
        // § Business rules): a work item's issue or work-item path, then a request's issue path.
        val WORK_ITEM_LINK = Regex("/-/(?:issues|work_items)/(\\d+)")
        val REQUEST_LINK = Regex("/issues/(\\d+)")
        // The reference's query endpoint, for the lock's own fixture; the GitLab connector declares none (providers R14).
        val READ_ONLY_PATHS = listOf("/api/graphql")
    }
}
