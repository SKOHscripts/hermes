package com.skohscripts.hermes.core.product

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class TrackerFileTest {
    private val app = """{"name": "app", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "example-group/app", "access": "write"}"""
    private val lib = """{"name": "lib", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "example-group/lib"}"""
    private val site = """{"name": "site", "provider": "github", "apiUrl": "https://api.github.com", "project": "example-org/site", "context": {"dependencies": {"blockedLabel": "held"}}}"""
    private val desk = """{"name": "desk", "provider": "redmine", "apiUrl": "https://requests.example.org", "project": "example", "role": "requests"}"""
    private val shared = """"dependencies": {"blockedLabel": "blocked", "workflowStates": ["doing"]}, "workQueues": {"stateQueues": {"development": ["doing"], "toSpecify": ["idea"]}}"""

    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    private fun file(vararg trackers: String) = json("""{"name": "team", "x": 1, "product": {"trackers": [${trackers.joinToString()}]}, $shared}""")

    private fun JsonObject.changing(vararg changes: Pair<String, String?>): JsonObject = changes.fold(this) { all, (path, value) ->
        val (object_, key) = path.split('.')
        val inner = all.getValue(object_).jsonObject
        JsonObject(all + (object_ to JsonObject(if (value == null) inner - key else inner + (key to Json.parseToJsonElement(value)))))
    }

    /** label-words R8: with one delivery tracker, what changes goes in the shared conventions, a request tracker beside it or not, and a key of its context changes there; the other keys keep their order. */
    @Test
    fun changesTheSharedConventionsOfOneTracker() {
        val before = file(app, desk)
        val after = withConventions(before, 0, conventionsOf(before, 0).changing("dependencies.workflowStates" to """["doing", "review"]""", "dependencies.blockedLabel" to null))
        assertEquals(json("""{"workflowStates": ["doing", "review"]}"""), after["dependencies"])
        assertEquals(before - "dependencies", after - "dependencies")
        assertEquals(before.keys.toList(), after.keys.toList())
        val own = file(site)
        val changed = withConventions(own, 0, conventionsOf(own, 0).changing("dependencies.blockedLabel" to "\"waits\""))
        assertEquals(own["dependencies"], changed["dependencies"])
        assertEquals(json("""{"dependencies": {"blockedLabel": "waits"}}"""), trackersIn(changed)[0]["context"])
        assertEquals(before, withConventions(before, 0, conventionsOf(before, 0)))
    }

    /** label-words R8: with several delivery trackers, what changes goes in the context of the one it is said of, a key that leaves it included, and the others read what they did. */
    @Test
    fun changesTheContextOfOneTrackerOfSeveral() {
        val before = file(app, lib, site, desk)
        val next = conventionsOf(before, 1).changing("dependencies.workflowStates" to """["todo"]""", "dependencies.blockedLabel" to null, "workQueues.stateQueues" to """{"development": ["todo"], "toSpecify": ["idea"]}""")
        val after = withConventions(before, 1, next)
        assertEquals(listOf(conventionsOf(before, 0), next, conventionsOf(before, 2)), (0..2).map { conventionsOf(after, it) })
        // One queue changed: the others go on following the product.
        assertEquals(json("""{"dependencies": {"workflowStates": ["todo"]}, "workQueues": {"stateQueues": {"development": ["todo"]}}}"""), trackersIn(after)[1]["context"])
        assertEquals(json("""{"dependencies": {"blockedLabel": "blocked"}}"""), trackersIn(after)[0]["context"])
        assertEquals(listOf(trackersIn(before)[2], trackersIn(before)[3]), trackersIn(after).drop(2))
        assertEquals(JsonPrimitive(1), after["x"])
        // An object that has nothing left goes, a label with a dot is one key, and a context without anything left goes too.
        val ranks = json("""{"name": "team", "product": {"trackers": [$app, $site]}, "dependencies": {"blockedLabel": "blocked"}, "workQueues": {"priorityRanks": {"1.0": 1}}}""")
        val gone = withConventions(ranks, 1, JsonObject(conventionsOf(ranks, 1) - "dependencies" - "workQueues"))
        assertEquals(setOf("name", "product"), gone.keys)
        assertEquals(listOf(json("""{"dependencies": {"blockedLabel": "blocked"}, "workQueues": {"priorityRanks": {"1.0": 1}}}"""), null), trackersIn(gone).map { it["context"] })
    }
}
