package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.ProfileException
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

    /**
     * settings R24: a profile that names its trackers, once it lists them, describes the same product but for their names: the access that HERMES
     * had, the address of a work item and the keys of the request tracker in their `context`. The list takes the place of `deliveryTracker`, and
     * every other key, known or not, keeps its value and its order.
     */
    @Test
    fun listsTheTrackersThatAProfileNames() {
        val address = """"provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "Example-Group/My App.v2", "refreshAfterHours": 6"""
        val requests = """"provider": "redmine", "apiUrl": "https://requests.example.org", "followedFields": ["Sponsor"], "relatedLinks": false"""
        val section = """"steeringSection": {"markers": {"start": "<!-- a -->", "end": "<!-- b -->"}, "finishedStatuses": ["Closed"]}"""
        val conventions = """"dependencies": {"workItemAddress": "https://gitlab.example.org/example-group/app/-/issues/{id}", "blockedLabel": "blocked"}, "forecast": {"sampleWeeks": 20}"""
        fun unnamed(text: String) = parseProduct(text).let { read ->
            fun Profile.bare() = copy(deliveryTracker = deliveryTracker.copy(name = ""), requestTracker = requestTracker?.copy(name = ""))
            read.copy(trackers = read.trackers.map { it.bare() }, requestTrackers = read.requestTrackers.map { it.copy(name = "") })
        }
        for (text in listOf(
            """{"name": "team", $conventions, "deliveryTracker": {$address}, "language": "fr", "requestTracker": {$requests}}""",
            """{"name": "team", "deliveryTracker": {$address}, "requestTracker": {$requests, $section}, $conventions}""",
            """{"name": "team", "deliveryTracker": {"provider": "github", "apiUrl": "https://api.github.com", "project": "example-org/site"}}""",
            """{"name": "team", "deliveryTracker": {$address}, "dependencies": {"workItemAddress": "https://gitlab.example.org/{id}"}}""",
        )) {
            val before = json(text)
            val after = listing(before)
            assertEquals(unnamed(text), unnamed("$after"), text)
            assertEquals(before.keys.map { if (it == "deliveryTracker") "product" else it } - "requestTracker", after.keys.toList())
            assertEquals(before - NAMED_TRACKERS - "dependencies", after - "product" - "dependencies")
            assertEquals(after, listing(after))
        }
        val listed = trackersIn(listing(json("""{"name": "team", "x-own": 1, "deliveryTracker": {$address}, "requestTracker": {$requests}, $conventions}""")))
        assertEquals(listOf("my-app-v2" to "write", "redmine" to null), listed.map { (it["name"] as JsonPrimitive).content to (it["access"] as? JsonPrimitive)?.content })
        assertEquals(json("""{"followedFields": ["Sponsor"], "relatedLinks": false}"""), contextOf(listed[1]))
    }

    /** settings R21: the name proposed is the last part of the project in what a name may hold, or the provider, and one that is taken gets a number. */
    @Test
    fun proposesAName() {
        fun name(project: String, vararg taken: String) = proposedName(json("""{"provider": "gitlab", "project": "$project"}"""), taken.toSet())
        assertEquals(
            listOf("app", "app-2", "app-3", "gitlab", "gitlab", "l-t", "a-very-long-name", "a-very-long-na-2"),
            listOf(name("group/App"), name("group/app", "app"), name("group/app", "app", "app-2"), name("1234"), name("group/__"), name("group/l été".replace("é", "?")), name("a-very-long-name-of-a-project"), name("a-very-long-name-of-a-project", "a-very-long-name")),
        )
    }

    /** settings R21: a tracker is added at the end of the list, and takes the place of that of the example of the same role, which is no tracker. */
    @Test
    fun addsATracker() {
        val example = json("""{"name": "team", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "example-group/example-project"}, "requestTracker": {"provider": "redmine", "apiUrl": "https://requests.example.org"}}""")
        fun names(file: JsonObject) = trackersIn(file).map { (it["name"] as JsonPrimitive).content }
        assertEquals(listOf("redmine", "lib"), names(adding(example, json(lib.replace("gitlab.example.org", "gitlab.example.com")))))
        assertEquals(listOf("example-project", "desk"), names(adding(example, json(desk.replace("requests.example.org", "requests.example.com")))))
        val other = json("""{"name": "team", "deliveryTracker": {"provider": "github", "apiUrl": "https://api.github.com", "project": "example-org/site"}}""")
        assertEquals(listOf("site", "lib"), names(adding(other, json(lib))))
    }

    /** settings R21, R22: the uses change the keys of a tracker that say them and no other; what is the rule of the role is not written, and what says the same stays as written. */
    @Test
    fun writesTheUsesOfATracker() {
        val every = Part.entries.map { it.key }.toSet()
        fun uses(tracker: String, parts: Set<String>, history: Boolean = false, dates: Boolean = true, writes: Boolean = false) = withUses(json(tracker), parts, history, dates, writes) - json(tracker).keys
        val bare = """{"name": "lib", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "example-group/lib"}"""
        assertEquals(json("{}"), JsonObject(uses(bare, every)))
        assertEquals(json("""{"parts": ["backlog", "links"], "dates": false, "access": "write"}"""), JsonObject(uses(bare, setOf("links", "backlog"), dates = false, writes = true)))
        // No list of the work items: no date to give, and none is written.
        assertEquals(json("{}"), JsonObject(uses(desk, setOf("links"), dates = false)))
        assertEquals(json("""{"history": true}"""), JsonObject(uses(desk, setOf("links"), history = true)))
        assertEquals(json("""{"history": true, "dates": false}"""), JsonObject(uses(desk, setOf("links"), history = true, dates = false)))
        val said = json("""{"name": "lib", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "example-group/lib", "parts": ["links", "backlog"], "dates": true, "access": "read"}""")
        assertEquals(said, withUses(said, setOf("backlog", "links"), history = false, dates = true, writes = false))
        assertEquals(said - "parts" - "dates" + json("""{"dates": false, "access": "write"}"""), withUses(said, every, history = false, dates = false, writes = true).toMap())
    }

    /** product R76: a request tracker that HERMES reads one request at a time needs no project; every other one does. */
    @Test
    fun asksForAProjectWhereOneIsRead() {
        fun problems(tracker: String) = try {
            parseProduct("""{"name": "team", "product": {"trackers": [$app, $tracker]}}""")
            emptyList()
        } catch (e: ProfileException) {
            e.problems
        }
        assertEquals(emptyList(), problems("""{"name": "desk", "provider": "redmine", "apiUrl": "https://requests.example.org", "role": "requests"}"""))
        for (whole in listOf("""{"name": "lib", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4"}""", """{"name": "desk", "provider": "redmine", "apiUrl": "https://requests.example.org", "role": "requests", "history": true}"""))
            assertEquals(listOf("product.trackers[1].project: required key missing"), problems(whole))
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

    /** label-words R8: a request tracker that is read whole reads the shared conventions too: what is said of it goes in its context, and what is said of the one delivery tracker beside it leaves it as it was. */
    @Test
    fun changesTheContextOfARequestTrackerReadWhole() {
        val before = file(app, desk.replace(""""role"""", """"history": true, "context": {"followedFields": ["Sponsor"]}, "role""""))
        val next = conventionsOf(before, 1).changing("dependencies.priorityScale" to """["priority:High"]""")
        val after = withConventions(before, 1, next)
        assertEquals(before - "product", after - "product")
        assertEquals(trackersIn(before)[0], trackersIn(after)[0])
        assertEquals(json("""{"followedFields": ["Sponsor"], "dependencies": {"priorityScale": ["priority:High"]}}"""), trackersIn(after)[1]["context"])
        val beside = withConventions(after, 0, conventionsOf(after, 0).changing("dependencies.workflowStates" to """["todo"]""", "dependencies.blockedLabel" to null))
        assertEquals(next, conventionsOf(beside, 1))
        assertEquals(json("""{"dependencies": {"workflowStates": ["todo"]}}"""), trackersIn(beside)[0]["context"])
    }
}
