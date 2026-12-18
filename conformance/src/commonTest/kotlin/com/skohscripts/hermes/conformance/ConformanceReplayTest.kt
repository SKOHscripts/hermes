package com.skohscripts.hermes.conformance

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertTrue

class ConformanceReplayTest {
    /** The domains whose rewrite has started: each of their fixture files needs a replay. Empty in the skeleton. */
    private val startedDomains: Set<String> = emptySet()

    /** The replays, by domain and function; each compares the cases of one fixture file (docs/spec/conformance.md). */
    private val replays: Map<Pair<String, String>, (JsonObject) -> Unit> = emptyMap()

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

    private fun jsonFiles(directory: Path): List<Path> = SystemFileSystem.list(directory).sortedBy { it.name }.flatMap {
        when {
            SystemFileSystem.metadataOrNull(it)?.isDirectory == true -> jsonFiles(it)
            it.name.endsWith(".json") -> listOf(it)
            else -> emptyList()
        }
    }
}
