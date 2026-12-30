package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.profile.Access
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.ProfileException
import com.skohscripts.hermes.core.profile.RequestTrackerSettings
import com.skohscripts.hermes.core.profile.parseProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ProductProfileTest {
    private val app = """{"name": "app", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4/", "project": "example-group/app", "access": "write"}"""
    private val site = """{"name": "site", "provider": "github", "apiUrl": "https://api.github.com", "project": "example-org/site"}"""
    private val requests = """{"name": "requests", "provider": "redmine", "apiUrl": "https://requests.example.org/", "project": "example", "role": "requests"}"""
    private val queues = """"workQueues": {"solvableState": "state::ready", "stateQueues": {"development": ["state::doing"], "toSpecify": ["state::idea"]}}"""

    private fun product(vararg trackers: String, shared: String = "") =
        """{"name": "team-1", "product": {"trackers": [${trackers.joinToString()}]}${if (shared.isEmpty()) "" else ", $shared"}}"""

    /** [tracker] with [context]. */
    private fun with(tracker: String, context: String) = tracker.dropLast(1) + ", \"context\": $context}"

    private fun problems(text: String) = assertFailsWith<ProfileException>(text) { parseProduct(text) }.problems

    /** product R1, R3: the trackers of a product, each with its name, its address and its access, "read" unless the profile says "write". */
    @Test
    fun readsAProduct() {
        val product = parseProduct(product(app, site, with(requests, """{"followedFields": ["Customer"]}"""), shared = queues))
        assertEquals("team-1", product.name)
        assertEquals(
            listOf(
                DeliveryTrackerSettings("gitlab", "https://gitlab.example.org/api/v4", "example-group/app", Access.WRITE, "app"),
                DeliveryTrackerSettings("github", "https://api.github.com", "example-org/site", Access.READ, "site"),
            ),
            product.trackers.map { it.deliveryTracker },
        )
        assertEquals(listOf(RequestTrackerSettings("redmine", "https://requests.example.org", listOf("Customer"), name = "requests")), product.requestTrackers)
        assertEquals(List(2) { "state::ready" }, product.trackers.map { it.workQueues?.solvableState })
    }

    /** product R50: HERMES starts with several delivery trackers whatever their parts, and refuses, with what to do, several request trackers and one whose requests no delivery tracker may be linked to; a command that works on one delivery tracker refuses several. */
    @Test
    fun saysWhatAStartRefuses() {
        fun parts(tracker: String, vararg keys: String) = tracker.dropLast(1) + ", \"parts\": [${keys.joinToString { "\"$it\"" }}]}"
        fun refusal(vararg trackers: String) = parseProduct(product(*trackers)).let { read -> runCatching { assertEquals(read, read.served()) }.exceptionOrNull() as ProfileException? }?.problems
        for (served in listOf(listOf(app), listOf(app, site), listOf(app, parts(site, "links"), requests), listOf(parts(app, "backlog"), parts(site, "report")), listOf(parts(app, "backlog")))) {
            assertEquals(null, refusal(*served.toTypedArray()), "$served")
        }
        val desk = """{"name": "desk", "provider": "redmine", "apiUrl": "https://desk.example.org", "project": "example", "role": "requests"}"""
        assertEquals(listOf("product: HERMES reads one request tracker for now: keep one, and take out desk"), refusal(app, requests, desk))
        assertEquals(
            listOf("product: no delivery tracker takes part in the links, which the requests of requests need: add links to the parts of one, or take requests out"),
            refusal(parts(app, "backlog"), requests),
        )

        assertEquals("site" to "https://requests.example.org", parseProduct(product(site, requests)).single().let { it.deliveryTracker.name to it.requestTracker?.apiUrl })
        val several = assertFailsWith<ProfileException> { parseProduct(product(app, site)).single() }.problems
        assertEquals(listOf("product: this command works on one delivery tracker, and this profile lists 2: give it a profile that lists one"), several)
    }

    /** product R49: the page "Links" covers the first delivery tracker, in the order of the profile, that takes part in the links. */
    @Test
    fun saysWhichTrackerTheLinksCover() {
        fun parts(tracker: String, vararg keys: String) = tracker.dropLast(1) + ", \"parts\": [${keys.joinToString { "\"$it\"" }}]}"
        fun linked(vararg trackers: String) = parseProduct(product(*trackers)).trackers.let { it[it.linked()].deliveryTracker.name }
        assertEquals("app", linked(app, site, requests))
        assertEquals("site", linked(site, app, requests))
        assertEquals("site", linked(parts(app, "backlog", "queues"), parts(site, "links"), requests))
        assertEquals("app", linked(parts(app, "backlog"), parts(site, "report")))
    }

    /** product R5: the address of a work item is that of one project: several delivery trackers do not share it, each gives its own. */
    @Test
    fun sharesNoAddressOfAWorkItem() {
        val example = Json.parseToJsonElement(DEPENDENCIES).jsonObject
        fun dependencies(address: String?) = "\"dependencies\": ${JsonObject(example + listOfNotNull(address?.let { "workItemAddress" to JsonPrimitive(it) }))}"
        fun own(name: String) = """{"dependencies": {"workItemAddress": "https://$name.example.org/{id}"}}"""
        val shared = dependencies("https://app.example.org/{id}")
        assertEquals(
            listOf("dependencies.workItemAddress: the address of one project: with several delivery trackers, give it in the context of each"),
            problems(product(app, site, shared = shared)),
        )
        assertEquals("https://app.example.org/{id}", parseProduct(product(app, requests, shared = shared)).single().dependencies!!.workItemAddress)
        // That of the example counts as absent (skeleton R25): a product written from the example is not refused for it.
        val copied = parseProduct(product(app, site, shared = dependencies("https://gitlab.example.org/example-group/example-project/-/issues/{id}")))
        assertEquals(listOf(null, null), copied.trackers.map { it.dependencies!!.workItemAddress })
        val each = parseProduct(product(with(app, own("app")), with(site, own("site")), shared = dependencies(null)))
        assertEquals(listOf("app", "site").map { "https://$it.example.org/{id}" }, each.trackers.map { it.dependencies!!.workItemAddress })
        assertEquals(listOf("https://app.example.org/{id}", null), parseProduct(product(with(app, own("app")), site, shared = dependencies(null))).trackers.map { it.dependencies!!.workItemAddress })
    }

    /** skeleton R6: a key that HERMES no longer uses is accepted in a product too, shared or in the context of a tracker, and named once. */
    @Test
    fun acceptsAKeyNoLongerUsed() {
        fun retired(shared: String, context: String) = parseProduct(product(app, with(site, context), shared = "\"dependencies\": $shared")).retired
        val key = "\"requestLink\": \"(\""
        assertEquals(emptyList(), retired(DEPENDENCIES, "{}"))
        assertEquals(listOf("dependencies.requestLink"), retired(DEPENDENCIES, "{\"dependencies\": {$key}}"))
        assertEquals(listOf("dependencies.requestLink"), retired(DEPENDENCIES.replaceFirst("{", "{$key, "), "{}"))
    }

    /** product R48: a tracker takes part in what its role gives, or in what its key "parts" says. */
    @Test
    fun readsThePartsOfEachTracker() {
        fun parts(tracker: String, vararg keys: String) = tracker.dropLast(1) + ", \"parts\": [${keys.joinToString { "\"$it\"" }}]}"
        val product = parseProduct(product(app, parts(site, "links", "backlog"), requests))
        assertEquals(listOf(Part.entries.toSet(), setOf(Part.BACKLOG, Part.LINKS)), product.trackers.map { it.deliveryTracker.parts })
        assertEquals("requests" to setOf(Part.LINKS), product.requestTrackers.single().let { it.name to it.parts })

        val all = Part.entries.map { it.key }.toTypedArray()
        assertEquals("site", parseProduct(product(parts(site, *all), parts(requests, "links"))).single().deliveryTracker.name)
        assertEquals(listOf("product.trackers[0].parts: must hold at least 1 item(s)"), problems(product(parts(app))))
        assertEquals(listOf("product.trackers[0].parts[1]: must be one of: backlog, queues, releases, report, load, links"), problems(product(parts(app, "links", "to-do"))))
    }

    /** product R48: a part that a tracker read one request at a time cannot feed is refused, with the key that it needs. */
    @Test
    fun refusesAPartWithoutHistory() {
        val planned = requests.dropLast(1) + """, "parts": ["queues", "links", "backlog"]}"""
        assertEquals(listOf("backlog", "queues").map { "product.trackers[1].parts: $it needs history" }, problems(product(app, planned)))
    }

    /** [tracker] with these [keys] of its own, as JSON. */
    private fun keyed(tracker: String, keys: String) = tracker.dropLast(1) + ", $keys}"

    /** product R76: the days of its work items are given for every delivery tracker but one whose key "dates" says not, whatever its parts; "false" is taken for a request tracker too. */
    @Test
    fun readsTheDatesOfEachTracker() {
        fun dates(vararg trackers: String) = parseProduct(product(*trackers)).trackers.map { it.deliveryTracker.dates }
        assertEquals(listOf(true, true), dates(app, keyed(site, """"parts": ["links"]""")))
        assertEquals(listOf(false, true), dates(keyed(app, """"dates": false"""), keyed(site, """"dates": true"""), keyed(requests, """"history": false, "dates": false""")))
        assertEquals(listOf("product.trackers[0].dates: expected true or false"), problems(product(keyed(app, """"dates": "no""""))))
        // The profile of one tracker has neither key: it lists none.
        val alone = app.replace("\"name\": \"app\", ", "").replace(", \"access\": \"write\"", "")
        assertEquals(listOf("deliveryTracker.dates: unknown key"), problems("""{"name": "team-1", "deliveryTracker": ${keyed(alone, "\"dates\": false")}}"""))
    }

    /** product R76: the history is a choice for a request tracker only, whose days need it. */
    @Test
    fun refusesAHistoryOutOfPlace() {
        assertEquals(listOf("product.trackers[1].dates: needs history"), problems(product(app, keyed(requests, """"dates": true"""))))
        for (value in listOf("true", "false")) assertEquals(
            listOf("product.trackers[0].history: a tracker of role delivery is always read whole"), problems(product(keyed(app, "\"history\": $value"))),
        )
    }

    /** product R76: the boxes of a tracker say whether HERMES reads its work items whole and whether it gives their days. */
    @Test
    fun saysWhetherATrackerIsReadWhole() {
        fun boxes(tracker: String) = trackerBoxes(Json.parseToJsonElement(tracker).jsonObject).let { it.history to it.dates }
        assertEquals(true to true, boxes(app))
        assertEquals(true to false, boxes(keyed(site, """"dates": false""")))
        assertEquals(false to false, boxes(requests))
        assertEquals(true to true, boxes(keyed(requests, """"history": true""")))
    }

    /** product R77: a request tracker with its history has a whole profile too, after the delivery trackers, with the shared conventions under its own context and none of the addresses of the others. */
    @Test
    fun readsARequestTrackerWhole() {
        val context = """{"solvableStatuses": ["Done"], "notDelivered": ["status:Rejected"], "dependencies": {"workflowStates": ["status:In progress"]}}"""
        val followed = keyed(with(requests, context), """"history": true, "parts": ["backlog", "links"], "refreshAfterHours": 6""")
        val shared = """"dependencies": {"headings": ["Blocked by"], "workflowStates": ["state::doing"], "workItemAddress": "https://app.example.org/{id}", "requestAddress": "https://requests.example.org/issues/{id}"}"""
        val product = parseProduct(product(followed, app, shared = shared))
        assertEquals(listOf("app"), product.trackers.map { it.deliveryTracker.name })
        assertEquals(listOf("app", "requests"), product.read.map { it.deliveryTracker.name })
        assertEquals(0, product.read.linked())
        assertEquals(product.trackers.single(), product.served().single())
        assertEquals(listOf("Done"), product.trackers.single().requestTracker!!.solvableStatuses)
        assertEquals(emptyList(), product.trackers.single().notDelivered)

        val one = product.followed.single()
        val settings = one.deliveryTracker
        assertEquals(listOf("redmine", "https://requests.example.org", "example"), listOf(settings.provider, settings.apiUrl, settings.project))
        assertEquals(listOf(Access.READ, setOf(Part.BACKLOG, Part.LINKS), 6, true), listOf(settings.access, settings.parts, settings.refreshAfterHours, settings.dates))
        assertEquals(listOf(listOf("status:In progress"), listOf("Blocked by"), listOf("status:Rejected")), listOf(one.dependencies!!.workflowStates, one.dependencies!!.headings, one.notDelivered))
        assertEquals(listOf(null, null, null), listOf(one.requestTracker, one.dependencies!!.workItemAddress, one.dependencies!!.requestAddress))
        // An address of its own context is its own.
        val own = keyed(with(requests, """{"dependencies": {"requestAddress": "https://other.example.org/issues/{id}"}}"""), """"history": true""")
        assertEquals(null to "https://other.example.org/issues/{id}", parseProduct(product(app, own, shared = shared)).followed.single().dependencies!!.let { it.workItemAddress to it.requestAddress })
        assertEquals(emptyList(), product.without(Part.BACKLOG))
        assertEquals(listOf("requests"), product.without(Part.QUEUES))
        // Its keys are read as those of a delivery tracker, at its place in the file.
        assertEquals(listOf("product.trackers[0].context.dependencies.workflowStates: expected a list of strings"), problems(product(keyed(with(requests, """{"dependencies": {"workflowStates": 1}}"""), """"history": true"""), app)))
        assertEquals(listOf("product.trackers[1].context.notDelivered: a tracker may not change this key"), problems(product(app, with(requests, """{"notDelivered": ["status:Rejected"]}"""))))
    }

    /** product R77: a request tracker that is out of the links, being read whole, needs no delivery tracker in them, and the page "Links" reads none of its requests. */
    @Test
    fun followsARequestTrackerWithoutLinks() {
        val product = parseProduct(product(keyed(app, """"parts": ["backlog"]"""), keyed(requests, """"history": true, "parts": ["backlog"]"""))).served()
        assertEquals(null, product.trackers.single().requestTracker)
        assertEquals(listOf("app", "requests"), product.read.map { it.deliveryTracker.name })
    }

    /** product R1: a profile that names its tracker is a product of this one, which may be written. */
    @Test
    fun readsTheProfileOfOneTracker() {
        val text = """{"name": "team-1", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "7"},
            "requestTracker": {"provider": "redmine", "apiUrl": "https://requests.example.org"}}"""
        val profile = parseProfile(text)
        assertEquals(Product("team-1", listOf(profile), listOf(profile.requestTracker!!)), parseProduct(text))
        assertEquals(profile, parseProduct(text).single())
        assertEquals(Access.WRITE, profile.deliveryTracker.access)
        assertEquals(listOf("name: required key missing", "deliveryTracker: required key missing"), problems("{}"))
    }

    /** storage R28: the age from which HERMES refreshes a tracker by itself, 24 hours unless its key says otherwise, in the two forms of a profile; a whole number, 0 or more, and none for a tracker of requests that no refresh reads. */
    @Test
    fun readsTheAgeOfARefresh() {
        fun aged(tracker: String, age: String) = tracker.dropLast(1) + ", \"refreshAfterHours\": $age}"
        fun ages(profile: String) = parseProduct(profile).trackers.map { it.deliveryTracker.refreshAfterHours }
        assertEquals(listOf(0, 24), ages(product(aged(app, "0"), site)))
        val alone = app.replace("\"name\": \"app\", ", "").replace(", \"access\": \"write\"", "")
        assertEquals(listOf(24, 48), listOf(alone, aged(alone, "48")).flatMap { ages("""{"name": "team-1", "deliveryTracker": $it}""") })
        assertEquals(listOf("deliveryTracker.refreshAfterHours: expected a whole number of 0 or more"), problems("""{"name": "team-1", "deliveryTracker": ${aged(alone, "-1")}}"""))
        assertEquals(
            listOf("product.trackers[0].refreshAfterHours: expected a whole number of 0 or more", "product.trackers[1].refreshAfterHours: needs history"),
            problems(product(aged(app, "1.5"), aged(requests, "6"))),
        )
    }

    /** product R1: a profile that holds both forms is refused. */
    @Test
    fun refusesBothForms() {
        val refusal = listOf("product: a profile lists its trackers in product, or names them in deliveryTracker and requestTracker, not both")
        assertEquals(refusal, problems(product(app, shared = """"deliveryTracker": {"provider": "gitlab"}""")))
        assertEquals(refusal, problems(product(app, shared = """"requestTracker": {}""")))
    }

    /** product R1, R3: every problem of the list of the trackers is said, with the place of the tracker. */
    @Test
    fun refusesAWrongProduct() {
        assertEquals(listOf("product: expected an object"), problems("""{"name": "a", "product": []}"""))
        assertEquals(listOf("product.trackers: required key missing", "product.tracker: unknown key"), problems("""{"name": "a", "product": {"tracker": []}}"""))
        assertEquals(listOf("product.trackers: must hold from 1 to 20 items"), problems(product()))
        assertEquals(listOf("product.trackers: must hold from 1 to 20 items"), problems(product(*Array(21) { app })))
        assertEquals(
            listOf(
                "product.trackers[0].token: unknown key",
                "product.trackers[0].name: expected lower-case letters, digits and hyphens only, as app",
                "product.trackers[0].provider: must be one of: gitlab, github, redmine",
                "product.trackers[0].access: must be one of: read, write",
                "product.trackers[0].project: required key missing",
                "product.trackers[1]: expected an object",
                "product.trackers[2].provider: a tracker of role delivery must be one of: gitlab, github",
            ),
            problems(product("""{"name": "My App", "provider": "jira", "apiUrl": "https://a.example.org", "token": "x", "access": "admin"}""", "7", requests.replace(", \"role\": \"requests\"", ""))),
        )
        assertEquals(
            listOf("product: two trackers share the name app", "product: app and app are the same project"),
            problems(product(app, app.replace("/v4/", "/v4"))),
        )
        assertEquals(listOf("product: one tracker at least has the role delivery"), problems(product(requests)))
        assertEquals(listOf("product.trackers[1].project: a GitHub project is written owner/repository"), problems(product(app, site.replace("example-org/site", "site"))))
        assertEquals(listOf("name: required key missing"), problems(product(app).replace("\"name\": \"team-1\", ", "")))
    }

    /** product R16, R17: `equivalents` and `weightUnit` are read in the context of a tracker, and refused with what is wrong. */
    @Test
    fun readsEquivalentsAndWeightUnit() {
        fun with(more: String) = with(site, """{"categorisation": {"criteria": ["Type=kind:"]}, $more}""")
        val read = parseProduct(product(app, with(""""equivalents": {"type": {"feat": "enhancement"}}, "weightUnit": "hours""""))).trackers.last()
        assertEquals(mapOf("type" to mapOf("feat" to "enhancement")) to "hours", read.equivalents to read.weightUnit)
        val at = "product.trackers[1].context"
        assertEquals(
            listOf("$at.equivalents.Area: not a criterion of categorisation.criteria", "$at.equivalents.Type: expected an object", "$at.weightUnit: must be one of: points, hours, none"),
            problems(product(app, with(""""equivalents": {"Area": {}, "Type": 1}, "weightUnit": "days""""))),
        )
        assertEquals(listOf("$at.equivalents.Type.feat: expected a text"), problems(product(app, with(""""equivalents": {"Type": {"feat": 1}}"""))))
        assertEquals(listOf("$at.equivalents: expected an object"), problems(product(app, with(""""equivalents": []"""))))
    }

    /** product R5: a tracker takes the shared conventions, and in their place, key by key, those of its context; a key that it may not change is refused; a problem says whether it is shared. */
    @Test
    fun takesTheContextOfTheTracker() {
        val changed = with(site, """{"workQueues": {"stateQueues": {"development": ["in progress"]}}, "categorisation": {"criteria": ["Type=kind:"]}, "notDelivered": ["duplicate"]}""")
        val (first, second) = parseProduct(product(app, changed, shared = "$queues, \"categorisation\": {\"criteria\": [\"Type=type::\"], \"preciseThemes\": false}, \"notDelivered\": [\"refused\"]")).trackers
        assertEquals(listOf(listOf("refused"), listOf("duplicate")), listOf(first.notDelivered, second.notDelivered))
        assertEquals(listOf("state::doing") to listOf("Type=type::"), first.workQueues!!.stateQueues.development to first.categorisation!!.criteria)
        assertEquals(listOf("in progress") to listOf("Type=kind:"), second.workQueues!!.stateQueues.development to second.categorisation!!.criteria)
        assertEquals(Triple(listOf("state::idea"), "state::ready", false), Triple(second.workQueues.stateQueues.toSpecify, second.workQueues.solvableState, second.categorisation.preciseThemes))

        assertEquals(
            listOf("forecast", "insights", "categorisation.preciseThemes", "weeklyReport").map { "product.trackers[1].context.$it: a tracker may not change this key" } +
                "product.trackers[2].context.workQueues: a tracker may not change this key",
            problems(product(app, with(site, """{"forecast": {}, "insights": {}, "categorisation": {"criteria": [], "preciseThemes": true}, "weeklyReport": {}}"""), with(requests, """{"workQueues": {}}"""))),
        )
        assertEquals(listOf("product.trackers[0].context: expected an object"), problems(product(with(app, "[]"))))
        // Wrong for all, then wrong for one, then put right by the one tracker that reads it.
        val wrong = """"workQueues": {"solvableState": 3}"""
        assertEquals(listOf("workQueues.solvableState: expected a string"), problems(product(app, site, shared = wrong)))
        assertEquals(
            listOf("product.trackers[2].context.solvableStatuses: must hold at least 1 item(s)", "product.trackers[1].context.workQueues.solvableState: expected a string"),
            problems(product(app, with(site, "{$wrong}"), with(requests, """{"solvableStatuses": []}"""))),
        )
        // The context of the first tracker is read once more for each request tracker: its problem is still said once.
        assertEquals(
            listOf("product.trackers[0].context.workQueues.solvableState: expected a string"),
            problems(product(with(app, "{$wrong}"), requests, requests.replace("example\"", "other\"").replace("\"requests\", \"provider", "\"more\", \"provider"))),
        )
        assertEquals("ready", parseProduct(product(with(app, """{"workQueues": {"solvableState": "ready"}}"""), shared = wrong)).single().workQueues!!.solvableState)
        // A section to write needs a tracker that HERMES may write to (R7).
        val section = with(requests, """{"steeringSection": {"markers": {"start": "[s]", "end": "[e]"}, "finishedStatuses": ["Closed"]}}""")
        assertEquals(listOf("product.trackers[1].context.steeringSection: needs the access write"), problems(product(app, section)))
        assertEquals(listOf("Closed"), parseProduct(product(app, section.replace("\"role\"", "\"access\": \"write\", \"role\""))).requestTrackers.single().steeringSection!!.finishedStatuses)
    }

    /** product R15: the context of a tracker ranks the priorities of its scale, in any case, those that it leaves out keeping their place; what is not one of them, no rank, or turns the scale over is refused. */
    @Test
    fun readsTheRanksOfThePriorities() {
        val scale = "\"dependencies\": {\"priorityScale\": [\"high\", \"medium\", \"low\"]}"
        fun ranks(ranks: String, context: String = "") = product(app, with(site, "{\"priorityRanks\": $ranks$context}"), shared = scale)
        assertEquals(listOf(emptyList(), listOf(1, 2, 5)), parseProduct(ranks("{\"LOW\": 5}")).trackers.map { it.priorityRanks })
        // The scale is that of the tracker, once its context is taken.
        assertEquals(listOf(1, 1), parseProduct(ranks("{\"p2\": 1}", ", \"dependencies\": {\"priorityScale\": [\"p1\", \"p2\"]}")).trackers.last().priorityRanks)

        val at = "product.trackers[1].context.priorityRanks"
        assertEquals(listOf("$at: expected an object"), problems(ranks("[1]")))
        assertEquals(
            listOf("$at.urgent: not a priority of dependencies.priorityScale", "$at.high: expected a whole number of 1 or more", "$at.low: expected a whole number of 1 or more"),
            problems(ranks("{\"urgent\": 1, \"high\": 0, \"low\": \"3\"}")),
        )
        assertEquals(listOf("$at: medium (2) may not rank before high (4), which is above it in the scale"), problems(ranks("{\"high\": 4}")))
        assertEquals(listOf("priorityRanks: unknown key"), problems(product(app, site, shared = "\"priorityRanks\": {\"low\": 3}")))
    }
}

/** The keys of `dependencies` that a profile must give, with invented values. */
internal const val DEPENDENCIES = """{
    "headings": ["Blocked by"], "columns": ["Blocker", "Source", "Version", "Status", "Blocking"], "workItemSource": "Tracker", "requestSource": "Request",
    "liftedWords": ["lifted"], "blockingWord": "blocking", "openWord": "open", "developmentFinishedWord": "finished", "closedWord": "closed", "help": "Help.",
    "tableMarkers": {"start": "<!-- B -->", "end": "<!-- /B -->"}, "syncMarker": "<!-- S {ids} -->", "contextMarkers": {"start": "<!-- C {id} -->", "end": "<!-- /C -->"},
    "steeringMarkers": {"start": "<!-- ST -->", "end": "<!-- /ST -->"}, "nearFinalStates": ["review"], "workflowStates": [],
    "priorityScale": ["p1", "p2"], "releaseSuffix": " - m"
}"""
