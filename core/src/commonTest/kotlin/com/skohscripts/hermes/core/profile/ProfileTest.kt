package com.skohscripts.hermes.core.profile

import com.skohscripts.hermes.core.categorisation.Criterion
import com.skohscripts.hermes.core.categorisation.criteria
import com.skohscripts.hermes.core.priorities.Stakeholder
import com.skohscripts.hermes.core.product.TRACKER_RULES
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import com.skohscripts.hermes.core.learning.Reach
import com.skohscripts.hermes.core.learning.Selection
import com.skohscripts.hermes.core.learning.selection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileTest {
    private val valid = """
        {"name": "team-1", "deliveryTracker": {"provider": "gitlab",
         "apiUrl": "https://gitlab.example.org/api/v4/", "project": "example-group/example-project"}}
    """.trimIndent()

    /** skeleton R6: a valid profile decodes, its API address without the trailing slash. */
    @Test
    fun decodesAValidProfile() {
        val profile = parseProfile(valid)
        assertEquals("team-1", profile.name)
        assertEquals(DeliveryTrackerSettings("gitlab", "https://gitlab.example.org/api/v4", "example-group/example-project"), profile.deliveryTracker)
    }

    /** providers R34: a repository of GitHub is named by its owner and its name, which are parts of an address, and is only read (product R1). */
    @Test
    fun readsAGitHubTracker() {
        fun of(project: String) = """{"name": "team-1", "deliveryTracker": {"provider": "github", "apiUrl": "https://api.github.com", "project": "$project"}}"""
        for (project in listOf("example/app", "ex-ample_corp/.github", "example/app..js")) {
            assertEquals(DeliveryTrackerSettings("github", "https://api.github.com", project, Access.READ), parseProfile(of(project)).deliveryTracker)
        }
        for (project in listOf("7", "example/", "/app", "example/group/app", "example/my app", "example/..", "../app", "example/.", "example/app?x", "example/app#1", "example/a%2Fb")) {
            val problems = assertFailsWith<ProfileException>(project) { parseProfile(of(project)) }.problems
            assertEquals(listOf("deliveryTracker.project: a GitHub project is written owner/repository"), problems, project)
        }
    }

    /** skeleton R6: every problem is listed, one per key, not only the first; invalid JSON is one problem. */
    @Test
    fun listsEveryProblem() {
        val error = assertFailsWith<ProfileException> {
            parseProfile("""{"name": "Bad Name", "deliveryTracker": {"provider": "redmine", "apiUrl": "ftp://x?y", "project": 7}}""")
        }
        assertEquals(
            listOf(
                "name: expected lower-case letters, digits and hyphens only, as my-product",
                "deliveryTracker.provider: must be one of: gitlab, github",
                "deliveryTracker.apiUrl: expected an address that starts with http:// or https:// and holds no space, ? or #, as https://gitlab.example.org/api/v4",
                "deliveryTracker.project: expected a string",
            ),
            error.problems,
        )
        assertEquals(
            listOf("name: required key missing", "deliveryTracker: required key missing"),
            assertFailsWith<ProfileException> { parseProfile("{}") }.problems,
        )
        assertEquals(
            listOf("name: must be from 1 to 64 characters", "name: expected lower-case letters, digits and hyphens only, as my-product", "deliveryTracker: expected an object"),
            assertFailsWith<ProfileException> { parseProfile("""{"name": "", "deliveryTracker": []}""") }.problems,
        )
        val notJson = assertFailsWith<ProfileException> { parseProfile("{name") }.problems
        assertEquals(1, notJson.size)
        assertTrue(notJson.single().startsWith("\$: not valid JSON: "), notJson.single())
        assertEquals(listOf("\$: expected an object"), assertFailsWith<ProfileException> { parseProfile("[]") }.problems)
    }

    /** skeleton R6: a text that is not written as its key asks is told how to write it, with an example that the key takes; no problem shows a regular expression. */
    @Test
    fun saysHowToWriteEachText() {
        fun problems(table: List<ProfileRule>, rule: ProfileRule, text: String): List<String> {
            val value = JsonPrimitive(text).let { if (rule.type == ValueType.STRINGS) JsonArray(listOf(it)) else it }
            val found = mutableListOf<String>()
            checkObject(JsonObject(mapOf(rule.key.substringAfterLast('.') to value)), rule.key.substringBeforeLast('.', ""), found, table)
            // The keys beside it, which are missing, say so.
            return found.filter { it.startsWith(rule.key) }
        }
        for (table in listOf(PROFILE_RULES, TRACKER_RULES)) {
            for (rule in table) {
                val pattern = rule.pattern ?: continue
                val place = if (rule.type == ValueType.STRINGS) "${rule.key}[0]" else rule.key
                assertEquals(listOf("$place: expected ${pattern.words}, as ${pattern.example}"), problems(table, rule, "?"))
                assertEquals(emptyList(), problems(table, rule, pattern.example), rule.key)
            }
        }
    }

    /** skeleton R6: an unknown key is refused at every level, a `token` key first of all; `$schema` is allowed. */
    @Test
    fun refusesUnknownKeysAndToken() {
        val error = assertFailsWith<ProfileException> {
            parseProfile(
                """{"${'$'}schema": "./profile.schema.json", "name": "a", "token": "glpat-x", "deliveryTracker":
                   {"provider": "gitlab", "apiUrl": "https://gitlab.example.org", "project": "1", "token": "glpat-x", "extra": 1}}""",
            )
        }
        assertEquals(listOf("token: unknown key", "deliveryTracker.token: unknown key", "deliveryTracker.extra: unknown key"), error.problems)
        assertTrue(error.problems.none { "glpat-x" in it })
    }

    private val dependencies = """
        "headings": ["Blocked by", "Waiting for"], "columns": ["Blocker", "Source", "Version", "Status", "Blocking"],
        "workItemSource": "Tracker", "requestSource": "Request", "liftedWords": ["lifted"], "blockingWord": "blocking",
        "openWord": "open", "developmentFinishedWord": "done", "closedWord": "closed", "help": "Add a blocker.",
        "tableMarkers": {"start": "<!-- T -->", "end": "<!-- /T -->"}, "syncMarker": "<!-- S {ids} -->",
        "contextMarkers": {"start": "<!-- C {id} -->", "end": "<!-- /C -->"},
        "steeringMarkers": {"start": "<!-- ST -->", "end": "<!-- /ST -->"},
        "nearFinalStates": ["review"], "workflowStates": [], "priorityScale": ["p1", "p2"], "releaseSuffix": " - m"
    """.trimIndent()

    private fun withDependencies(keys: String) = valid.dropLast(1) + ", \"dependencies\": {$keys}}"

    /** dependencies R25: a full dependencies object decodes; the optional keys take their defaults, the mirror on. */
    @Test
    fun readsTheDependencySettings() {
        val settings = parseProfile(withDependencies(dependencies)).dependencies!!
        assertEquals(listOf("Blocked by", "Waiting for"), settings.headings)
        assertEquals(MarkerSettings("<!-- C {id} -->", "<!-- /C -->"), settings.contextMarkers)
        assertEquals(listOf(null, null, null, null, null, null, true, false, 50), with(settings) {
            listOf(workItemAddress, requestAddress, blockedLabel, fallbackState, themes, mustHave, nativeLinks, createMissingReleases, newReleaseDays)
        })
        val full = parseProfile(
            withDependencies(
                dependencies + """, "workItemAddress": "https://tracker.example.org/group/app/-/issues/{id}", "blockedLabel": "blocked",
                "themes": {"prefix": "theme:", "separator": ":"}, "mustHave": {"label": "must", "milestone": "Next"}, "nativeLinks": false,
                "createMissingReleases": true, "newReleaseDays": 20,
                "requestContext": {"title": "Request {link}", "columns": ["Field", "Value"], "fields": ["Subject", "Status", "Version", "Batch"]}""",
            ),
        ).dependencies!!
        assertEquals(RequestContextSettings("Request {link}", listOf("Field", "Value"), listOf("Subject", "Status", "Version", "Batch")), full.requestContext)
        assertEquals(null, settings.requestContext)
        // The title of a context table holds the request's link, and its lists have their sizes.
        val problems = runCatching {
            parseProfile(withDependencies(dependencies + """, "requestContext": {"title": "Request", "columns": ["Field"], "fields": ["Subject", "Status", "Version", "Batch"]}"""))
        }.exceptionOrNull().let { (it as ProfileException).problems }
        assertEquals(listOf("dependencies.requestContext.title", "dependencies.requestContext.columns"), problems.map { it.substringBefore(":") })
        assertEquals(ThemeSettings("theme:", ":"), full.themes)
        assertEquals(MustHaveSettings("must", "Next"), full.mustHave)
        assertEquals(false, full.nativeLinks)
        assertEquals(true to 20, full.createMissingReleases to full.newReleaseDays)
        assertEquals(null, parseProfile(valid).dependencies)
    }

    /** dependencies R46: an empty object takes every default, one word alone changes that word only, and the lists that name the words of a team may be given empty. */
    @Test
    fun givesEachDependencyKeyItsDefault() {
        val short = parseProfile(withDependencies("")).dependencies!!
        assertEquals(DependencySettings(), short)
        assertEquals(List(4) { emptyList<String>() }, with(short) { listOf(headings, nearFinalStates, workflowStates, priorityScale) })
        assertEquals("", short.releaseSuffix)
        assertEquals(short.copy(openWord = "still open"), parseProfile(withDependencies("\"openWord\": \"still open\"")).dependencies)
        assertEquals(short, parseProfile(withDependencies("\"headings\": [], \"nearFinalStates\": [], \"workflowStates\": [], \"priorityScale\": []")).dependencies)
    }

    /** skeleton R25: the addresses of the example never serve: that of a work item is left out, that of a request is taken at the address of the request tracker; those that somebody wrote stay. */
    @Test
    fun replacesTheAddressesOfTheExample() {
        fun addresses(workItem: String, request: String, requests: String?) = parseProfile(
            withDependencies("""$dependencies, "workItemAddress": "$workItem", "requestAddress": "$request"""").dropLast(1) +
                requests?.let { """, "requestTracker": {"provider": "redmine", "apiUrl": "$it"}""" }.orEmpty() + "}",
        ).dependencies!!.let { it.workItemAddress to it.requestAddress }
        val workItem = "https://gitlab.example.org/example-group/example-project/-/issues/{id}"
        val request = "https://requests.example.org/issues/{id}"
        assertEquals(null to "https://support.example.com/redmine/issues/{id}", addresses(workItem, request, "https://support.example.com/redmine/"))
        assertEquals(null to request, addresses(workItem, request, "https://requests.example.org"))
        // A number alone would lead to a work item.
        assertEquals(null to request, addresses(workItem, request, null))
        val mine = "https://gitlab.example.com/acme/app/-/issues/{id}" to "https://tickets.example.com/{id}"
        assertEquals(mine, addresses(mine.first, mine.second, "https://support.example.com"))
    }

    /** dependencies R25: every problem of the dependencies object is listed, placeholders included. */
    @Test
    fun listsEveryProblemOfTheDependencySettings() {
        val broken = dependencies
            .replace("\"Waiting for\"", "\"\"")
            .replace("\"Blocking\"]", "\"Blocking\", \"More\"]")
            .replace("\"liftedWords\": [\"lifted\"]", "\"liftedWords\": []")
            .replace("<!-- S {ids} -->", "<!-- S -->")
            .replace("<!-- C {id} -->", "<!-- C -->")
            .replace("\"priorityScale\": [\"p1\", \"p2\"]", "\"priorityScale\": \"p1\"")
        val error = assertFailsWith<ProfileException> {
            parseProfile(withDependencies("$broken, \"nativeLinks\": \"yes\", \"themes\": {\"prefix\": \"t:\"}, \"requestAddress\": \"x\", \"extra\": 1"))
        }
        assertEquals(
            listOf(
                "dependencies.extra: unknown key",
                "dependencies.headings[1]: must have at least 1 character(s)",
                "dependencies.columns: must hold from 5 to 5 items",
                "dependencies.liftedWords: must hold at least 1 item(s)",
                "dependencies.syncMarker: expected a text with {ids} where the numbers go, as <!-- BLOCKERS:SYNC {ids} -->",
                "dependencies.contextMarkers.start: expected a text with {id} where the number goes, as <!-- BLOCKERS:CONTEXT {id} -->",
                "dependencies.requestAddress: expected a text with {id} where the number goes, as https://requests.example.org/issues/{id}",
                "dependencies.priorityScale: expected a list of strings",
                "dependencies.themes.separator: required key missing",
                "dependencies.nativeLinks: expected true or false",
            ),
            error.problems,
        )
    }

    /** skeleton R6: a key that HERMES no longer uses is accepted whatever its value, changes nothing and is named; beside it, an unknown key is still refused. */
    @Test
    fun acceptsAKeyNoLongerUsed() {
        val current = parseProfile(withDependencies(dependencies))
        assertEquals(emptyList(), current.retired)
        for (value in listOf("\"/issues/(\\\\d+)\"", "\"(\"", "\"\"", "3", "null", "{\"a\": 1}")) {
            assertEquals(current.copy(retired = listOf("dependencies.requestLink")), parseProfile(withDependencies("$dependencies, \"requestLink\": $value")), value)
        }
        val error = assertFailsWith<ProfileException> { parseProfile(withDependencies("$dependencies, \"requestLink\": \"x\", \"requestLinks\": \"x\"")) }
        assertEquals(listOf("dependencies.requestLinks: unknown key"), error.problems)
    }

    /** work-queues R21: the workQueues object decodes with its defaults, and every problem of its keys is listed. */
    @Test
    fun validatesTheWorkQueueSettings() {
        fun withQueues(keys: String) = valid.dropLast(1) + ", \"workQueues\": {$keys}}"
        assertEquals(null, parseProfile(valid).workQueues)
        assertEquals(WorkQueueSettings(), parseProfile(withQueues("")).workQueues)
        val full = parseProfile(
            withQueues(
                """"stateQueues": {"development": ["doing", "fixing"], "integrated": []}, "solvableState": "ready",
                "acceptance": {"prefix": "acceptance::", "validated": "ok", "inProgress": "running", "toAssign": "to assign"},
                "importance": {"optional": "nice"}, "leftOut": ["epic", "umbrella"]""",
            ),
        ).workQueues!!
        assertEquals(listOf("epic", "umbrella"), full.leftOut)
        assertEquals(StateQueueSettings(development = listOf("doing", "fixing")), full.stateQueues)
        assertEquals("ready", full.solvableState)
        assertEquals(AcceptanceSettings("acceptance::", "ok", "running", "to assign"), full.acceptance)
        assertEquals(ImportanceSettings(optional = "nice"), full.importance)
        val error = assertFailsWith<ProfileException> {
            parseProfile(
                withQueues(
                    """"stateQueues": {"development": "doing", "toSpecify": [""], "done": []}, "solvableState": "",
                    "acceptance": {"prefix": "acceptance::", "validated": 1}, "importance": {"mustHave": [], "other": "x"}, "leftOut": ["epic", ""], "limit": 10""",
                ),
            )
        }
        assertEquals(
            listOf(
                "workQueues.limit: unknown key",
                "workQueues.stateQueues.done: unknown key",
                "workQueues.stateQueues.development: expected a list of strings",
                "workQueues.stateQueues.toSpecify[0]: must have at least 1 character(s)",
                "workQueues.leftOut[1]: must have at least 1 character(s)",
                "workQueues.solvableState: must have at least 1 character(s)",
                "workQueues.acceptance.validated: expected a string",
                "workQueues.acceptance.inProgress: required key missing",
                "workQueues.acceptance.toAssign: required key missing",
                "workQueues.importance.other: unknown key",
                "workQueues.importance.mustHave: expected a string",
            ),
            error.problems,
        )
    }

    /** providers R24: the requestTracker object decodes without its trailing slash, is optional, and every problem of its keys is listed, a token first of all. */
    @Test
    fun validatesTheRequestTrackerSettings() {
        fun withRequests(keys: String) = valid.dropLast(1) + ", \"requestTracker\": {$keys}}"
        assertNull(parseProfile(valid).requestTracker)
        assertEquals(
            RequestTrackerSettings("redmine", "https://requests.example.org/tracker"),
            parseProfile(withRequests(""""provider": "redmine", "apiUrl": "https://requests.example.org/tracker/"""")).requestTracker,
        )
        assertEquals(
            listOf("Customer", "Severity"),
            parseProfile(withRequests(""""provider": "redmine", "apiUrl": "https://requests.example.org", "followedFields": ["Customer", "Severity"]""")).requestTracker!!.followedFields,
        )
        assertEquals(
            listOf("requestTracker.followedFields[0]: must have at least 1 character(s)"),
            runCatching { parseProfile(withRequests(""""provider": "redmine", "apiUrl": "https://requests.example.org", "followedFields": [""]""")) }.exceptionOrNull().let { (it as ProfileException).problems },
        )
        val writes = parseProfile(withRequests(""""provider": "redmine", "apiUrl": "https://requests.example.org", "solvableStatuses": ["Done"], "versionLabelPrefix": "v:", "relatedLinks": false""")).requestTracker!!
        assertEquals(Triple(listOf("Done"), "v:", false), Triple(writes.solvableStatuses, writes.versionLabelPrefix, writes.relatedLinks))
        val defaults = parseProfile(withRequests(""""provider": "redmine", "apiUrl": "https://requests.example.org"""")).requestTracker!!
        assertEquals(Triple(listOf("Resolved", "Closed"), null, true), Triple(defaults.solvableStatuses, defaults.versionLabelPrefix, defaults.relatedLinks))
        // links R27: the section is off without its object, which asks for its markers and for the finished statuses.
        assertNull(defaults.steeringSection)
        fun section(keys: String) = withRequests(""""provider": "redmine", "apiUrl": "https://requests.example.org", "steeringSection": {$keys}""")
        val section = parseProfile(section(""""markers": {"start": "[s]", "end": "[e]"}, "finishedStatuses": ["Closed"], "title": "Titre"""")).requestTracker!!.steeringSection!!
        assertEquals(SteeringSectionSettings(MarkerSettings("[s]", "[e]"), listOf("Closed"), title = "Titre"), section)
        assertEquals(
            listOf("requestTracker.steeringSection.markers: required key missing", "requestTracker.steeringSection.finishedStatuses: must hold at least 1 item(s)"),
            assertFailsWith<ProfileException> { parseProfile(section(""""finishedStatuses": []""")) }.problems,
        )
        assertEquals(
            listOf(
                "requestTracker.token: unknown key",
                "requestTracker.provider: must be one of: redmine",
                "requestTracker.apiUrl: expected an address that starts with http:// or https:// and holds no space, ? or #, as https://requests.example.org",
            ),
            assertFailsWith<ProfileException> { parseProfile(withRequests(""""provider": "gitlab", "apiUrl": "requests.example.org", "token": "key-x"""")) }.problems,
        )
        assertEquals(
            listOf("requestTracker.provider: required key missing", "requestTracker.apiUrl: required key missing"),
            assertFailsWith<ProfileException> { parseProfile(withRequests("")) }.problems,
        )
    }

    /** categorisation R1: the criteria of a profile are read as names and prefixes, exclusive or not; the object is optional, the rule of the precise themes is on by default, and a criterion without name, without a colon, or sharing a prefix is refused. */
    @Test
    fun readsTheCategorisationSettings() {
        fun with(keys: String) = valid.dropLast(1) + ", \"categorisation\": {$keys}}"
        assertNull(parseProfile(valid).categorisation)
        val settings = parseProfile(with(""""criteria": ["Priority=priority::", " Theme = theme: ", "Kind of work=kind::"], "preciseThemes": false""")).categorisation!!
        assertEquals(listOf(Criterion("Priority", "priority::"), Criterion("Theme", "theme:"), Criterion("Kind of work", "kind::")), settings.criteria())
        assertEquals(listOf(true, false, true), settings.criteria().map { it.exclusive })
        assertEquals(false, settings.preciseThemes)
        // The name ends at the first "=": a prefix may hold one.
        assertEquals(listOf(Criterion("A", "b=kind::")), parseProfile(with(""""criteria": ["A=b=kind::"]""")).categorisation!!.criteria())
        val defaults = parseProfile(with(""""criteria": []""")).categorisation!!
        assertEquals(emptyList<Criterion>() to true, defaults.criteria() to defaults.preciseThemes)

        assertEquals(
            List(5) { "categorisation.criteria[$it]: expected a name, =, then a prefix that ends with a colon, or two labels or more with commas between them, as Theme=theme:" },
            assertFailsWith<ProfileException> {
                parseProfile(with(""""criteria": ["=kind::", "Kind=kind", "Kind", "Kind=", "Kind=two words:"]"""))
            }.problems,
        )
        assertEquals(
            listOf("categorisation.criteria: two criteria share the prefix kind::"),
            assertFailsWith<ProfileException> { parseProfile(with(""""criteria": ["Kind=kind::", "Type=kind::", "Team=team:"]""")) }.problems,
        )
        assertEquals(
            listOf("categorisation.rules: unknown key", "categorisation.criteria: required key missing", "categorisation.preciseThemes: expected true or false"),
            assertFailsWith<ProfileException> { parseProfile(with(""""rules": [], "preciseThemes": "yes"""")) }.problems,
        )
    }

    /** settings R8: the windows of the pages, those of the reference without a key, and refused under their minimum or over 520 weeks. */
    @Test
    fun readsTheWindowsOfThePages() {
        fun with(keys: String) = valid.dropLast(1) + ", $keys}"
        val plain = parseProfile(with(""""workQueues": {}"""))
        assertEquals(listOf(12, 26, 30, 20, 30), listOf(plain.forecast.throughputWeeks, plain.forecast.sampleWeeks, plain.backlog.staleDays, plain.backlog.listLength, plain.workQueues!!.dueSoonDays))
        val set = parseProfile(with(""""workQueues": {"dueSoonDays": 0}, "forecast": {"throughputWeeks": 8, "sampleWeeks": 52}, "backlog": {"staleDays": 45, "listLength": 5}"""))
        assertEquals(listOf(8, 52, 45, 5, 0), listOf(set.forecast.throughputWeeks, set.forecast.sampleWeeks, set.backlog.staleDays, set.backlog.listLength, set.workQueues!!.dueSoonDays))
        val wrong = assertFailsWith<ProfileException> {
            parseProfile(with(""""workQueues": {"dueSoonDays": -1}, "forecast": {"throughputWeeks": 1, "sampleWeeks": 521}, "backlog": {"staleDays": 1, "listLength": 0}"""))
        }.problems
        assertEquals(listOf("workQueues.dueSoonDays", "forecast.throughputWeeks", "forecast.sampleWeeks", "backlog.staleDays", "backlog.listLength"), wrong.map { it.substringBefore(':') }, "$wrong")
    }

    /** forecast R15: the holidays of the projections, a country of the shared module and the team's own days; a profile without them skips weekends only. */
    @Test
    fun readsTheForecastSettings() {
        fun with(keys: String) = valid.dropLast(1) + ", \"forecast\": {$keys}}"
        assertEquals(ForecastSettings(), parseProfile(valid).forecast)
        assertEquals(ForecastSettings("FR", listOf("2026-05-15", "2027-01-04")), parseProfile(with(""""holidayCountry": "FR", "extraHolidays": ["2026-05-15", "2027-01-04"]""")).forecast)
        assertEquals(ForecastSettings(), parseProfile(with("")).forecast)
        assertEquals(
            listOf("forecast.holidayCountry: no holiday calendar for ZZ"),
            assertFailsWith<ProfileException> { parseProfile(with(""""holidayCountry": "ZZ"""")) }.problems,
        )
        assertEquals(
            listOf("forecast.country: unknown key", "forecast.holidayCountry: expected the two capital letters of a country, as FR", "forecast.extraHolidays[1]: expected a day, as 2027-05-15"),
            assertFailsWith<ProfileException> { parseProfile(with(""""country": "FR", "holidayCountry": "fr", "extraHolidays": ["2026-05-15", "15 May"]""")) }.problems,
        )
    }

    /** collaborative-priorities R1, R14: the stakeholders of a profile are texts with an ID, a name and an optional weight, the owner is one of them, and the rest is refused. */
    @Test
    fun readsTheStakeholders() {
        fun with(keys: String) = valid.dropLast(1) + ", \"priorities\": {$keys}}"
        assertNull(parseProfile(valid).priorities)
        assertEquals(listOf("lead", "reviewer1", "reviewer2", "reviewer3"), parseProfile(valid).stakeholders.map { it.id })
        assertEquals("reviewer1", parseProfile(with(""""owner": "reviewer1"""")).stakeholders.single { it.owner }.id)
        val declared = parseProfile(with(""""stakeholders": ["bo=Bo Chen", " amy = Amy Lind * 2 ", "cy_2=Cy Moreau*0.5"], "owner": "bo""""))
        assertEquals(
            listOf(Stakeholder("bo", "Bo Chen", owner = true), Stakeholder("amy", "Amy Lind", 2.0), Stakeholder("cy_2", "Cy Moreau", 0.5)),
            declared.stakeholders,
        )
        assertEquals(
            List(6) { "priorities.stakeholders[$it]: expected an ID of letters, digits or _, =, a name and, for a weight, * and a number, as amy=Amy Lind*2" } +
                "priorities.owner: expected an ID of letters, digits or _, as amy",
            assertFailsWith<ProfileException> {
                parseProfile(with(""""stakeholders": ["bo-2=Bo Chen", "bo=", "bo", "bo=Bo*heavy", "bo=Bo*-1", "bo=Bo=Chen"], "owner": "bo 2""""))
            }.problems,
        )
        assertEquals(
            listOf(
                "priorities.stakeholders[1]: an ID may not end with _WEIGHT", "priorities.stakeholders: two stakeholders share the ID amy",
                "priorities.owner: no stakeholder has the ID cy",
            ),
            assertFailsWith<ProfileException> { parseProfile(with(""""stakeholders": ["amy=Amy Lind", "bo_WEIGHT=Bo", "amy=Amy Two"], "owner": "cy"""")) }.problems,
        )
        assertEquals(listOf("priorities.owner: no stakeholder has the ID amy"), assertFailsWith<ProfileException> { parseProfile(with(""""owner": "amy"""")) }.problems)
        // The age that asks for a new import of the workbooks (R14).
        assertEquals(7, parseProfile(with(""""reimportAfterDays": 7""")).priorities!!.reimportAfterDays)
        assertEquals(
            listOf("priorities.reimportAfterDays: expected a whole number of 1 or more"),
            assertFailsWith<ProfileException> { parseProfile(with(""""reimportAfterDays": 0""")) }.problems,
        )
    }

    /** links R21, R23: the steering block of a profile has its own words and needs the markers of the dependencies; the label to arbitrate and its threshold are optional. */
    @Test
    fun readsTheSteeringSettings() {
        fun with(keys: String) = valid.dropLast(1) + ", \"priorities\": {$keys}}"
        assertEquals(
            listOf("priorities.steeringBlock: needs dependencies.steeringMarkers"),
            assertFailsWith<ProfileException> { parseProfile(with(""""steeringBlock": {}""")) }.problems,
        )
        val example = parseProfile(with(""""arbitrateLabel": "to arbitrate", "divergenceThreshold": 3""")).priorities!!
        assertEquals(listOf("to arbitrate", 3, null), listOf(example.arbitrateLabel, example.divergenceThreshold, example.steeringBlock))
        assertEquals(SteeringBlockSettings(), SteeringBlockSettings(title = "Steering (synchronised - do not edit by hand)", requestHeading = "Request #{id}", syncLine = "Last synchronised:"))
        assertEquals(
            listOf(
                "priorities.arbitrateLabel: must have at least 1 character(s)", "priorities.divergenceThreshold: expected a whole number of 1 or more",
                "priorities.steeringBlock.words: unknown key", "priorities.steeringBlock.title: must have at least 1 character(s)",
                "priorities.steeringBlock.requestHeading: expected a text with {id} where the number goes, as Request #{id}",
            ),
            assertFailsWith<ProfileException> {
                parseProfile(with(""""arbitrateLabel": "", "divergenceThreshold": 0, "steeringBlock": {"words": "x", "title": "", "requestHeading": "Request"}"""))
            }.problems,
        )
    }

    /** machine-learning R33, R34, R36: the load by person is off without its key and covers 4 weeks, from 1 to 12; a share of full time goes from 0.1 to 1, the smallest one for a person of several usernames, whatever the case, and 1 for the others. */
    @Test
    fun readsTheLoadByPerson() {
        fun with(keys: String) = valid.dropLast(1) + ", \"learning\": {$keys}}"
        assertEquals(listOf(false, 4, emptyList<String>()), parseProfile(with("")).learning!!.let { listOf(it.load, it.loadWeeks, it.loadShares) })
        val read = parseProfile(with(""""load": true, "loadWeeks": 12, "loadShares": ["ana=0.5", "Bo = 1.0", "bo-m=0.25"]""")).learning!!
        assertEquals(listOf(true, 12), listOf(read.load, read.loadWeeks))
        assertEquals(listOf(0.5, 0.25, 1.0, 1.0), listOf(setOf("Ana"), setOf("bo", "bo-m"), setOf("bo"), setOf("cy")).map(read::shareOf))
        assertEquals(
            listOf("learning.loadWeeks: expected a whole number from 1 to 12") + (0..4).map { "learning.loadShares[$it]: expected a username, = and a share of full time from 0.1 to 1, as ana=0.5" },
            assertFailsWith<ProfileException> { parseProfile(with(""""loadWeeks": 13, "loadShares": ["ana", "ana=0.05", "ana=1.5", "ana=half", "=0.5"]""")) }.problems,
        )
    }

    /**
     * machine-learning R36, R38: the `learning` object of a profile is optional; its keys have their defaults, the record
     * on, learning off, which needs the record, no project excluded, no learning source, the comments read and the copies of 7 days and 4 weeks, and a
     * value of another form, a number out of its bounds, more than 50 sources or an unknown key is refused, with the
     * key named. The dates learn from every project (R67) unless the profile leaves some out, 200 at most, or says how far
     * they reach.
     */
    @Test
    fun checksTheLearningKeys() {
        fun with(keys: String) = valid.dropLast(1) + ", \"learning\": {$keys}}"
        assertNull(parseProfile(valid).learning)
        assertEquals(LearningSettings(record = true, excluded = emptyList(), backupDays = 7, backupWeeks = 4, comments = true), parseProfile(with("")).learning)
        assertEquals(LearningSettings(comments = false), parseProfile(with(""""comments": false""")).learning)
        assertEquals(listOf("learning.comments: expected true or false"), assertFailsWith<ProfileException> { parseProfile(with(""""comments": "no"""")) }.problems)
        assertEquals(LearningSettings(backupDays = 0, backupWeeks = 52), parseProfile(with(""""backupDays": 0, "backupWeeks": 52""")).learning)
        assertEquals(
            listOf("learning.backupDays: expected a whole number from 0 to 30", "learning.backupWeeks: expected a whole number from 0 to 52"),
            assertFailsWith<ProfileException> { parseProfile(with(""""backupDays": 31, "backupWeeks": -1""")) }.problems,
        )
        assertEquals(
            LearningSettings(false, listOf("example-group/archive", "example-group/sandbox")),
            parseProfile(with(""""record": false, "excluded": ["example-group/archive", "example-group/sandbox"]""")).learning,
        )
        assertEquals(
            listOf("learning.other: unknown key", "learning.record: expected true or false", "learning.excluded[1]: must have at least 1 character(s)"),
            assertFailsWith<ProfileException> { parseProfile(with(""""other": 1, "record": "yes", "excluded": ["example-group/archive", ""]""")) }.problems,
        )
        assertEquals(listOf("learning.excluded: expected a list of strings"), assertFailsWith<ProfileException> { parseProfile(with(""""excluded": "example-group/archive"""")) }.problems)
        // The learning sources: other projects of the tracker, 50 at most.
        assertEquals(LearningSettings(sources = listOf("example-group/library")), parseProfile(with(""""sources": ["example-group/library"]""")).learning)
        val many = (1..51).joinToString { "\"example-group/p$it\"" }
        assertEquals(
            listOf("learning.sources: must hold from 0 to 50 items"),
            assertFailsWith<ProfileException> { parseProfile(with(""""sources": [$many]""")) }.problems,
        )
        assertEquals(listOf("learning.sources[0]: must have at least 1 character(s)"), assertFailsWith<ProfileException> { parseProfile(with(""""sources": [""]""")) }.problems)
        // What the dates learn from (R67): 200 projects left out at most, each by the host of its tracker and its path.
        assertEquals(Selection(setOf("tracker.example:8443/group/lib"), Reach.TRACKER), parseProfile(with(""""unselected": ["tracker.example:8443/group/lib"], "datesReach": "tracker"""")).learning.selection())
        assertEquals(Selection(emptySet(), Reach.SELECTED), parseProfile(with("")).learning.selection())
        assertEquals(Reach.PRODUCT, parseProfile(with(""""datesReach": "product"""")).learning.selection().dates)
        assertEquals(
            listOf(
                "learning.unselected[0]: expected the host of a tracker, / and the path of a project, as tracker.example.com/group/project",
                "learning.datesReach: must be one of: project, product, tracker, selected", "learning.textsReach: unknown key",
            ).sorted(),
            assertFailsWith<ProfileException> { parseProfile(with(""""unselected": ["lib"], "datesReach": "suite", "textsReach": "project"""")) }.problems.sorted(),
        )
        // Learning is off until it is turned on, and learns from what is recorded.
        assertEquals(listOf(false, true), listOf("", """"enabled": true""").map { parseProfile(with(it)).learning!!.enabled })
        assertEquals(listOf("learning.enabled: needs learning.record"), assertFailsWith<ProfileException> { parseProfile(with(""""enabled": true, "record": false""")) }.problems)
        val left = (1..201).joinToString { "\"tracker.example/group/p$it\"" }
        assertEquals(listOf("learning.unselected: must hold from 0 to 200 items"), assertFailsWith<ProfileException> { parseProfile(with(""""unselected": [$left]""")) }.problems)
    }

    /** insights R17: what HERMES points out is set by five optional keys, each within its bounds; a kind to hide is one that exists. */
    @Test
    fun readsWhatTheInsightsWatch() {
        fun with(keys: String) = valid.dropLast(1) + ", \"insights\": {$keys}}"
        assertEquals(InsightSettings(shown = 5, perPage = 2, holdsAtLeast = 3, postponed = emptyList(), hidden = emptyList()), parseProfile(valid).insights)
        assertEquals(
            InsightSettings(20, 0, 50, listOf("deferred", "state::later"), listOf("K1", "K3")),
            parseProfile(with(""""shown": 20, "perPage": 0, "holdsAtLeast": 50, "postponed": ["deferred", "state::later"], "hidden": ["K1", "K3"]""")).insights,
        )
        assertEquals(
            listOf(
                "insights.shown: expected a whole number from 1 to 20", "insights.perPage: expected a whole number from 0 to 5", "insights.holdsAtLeast: expected a whole number from 2 to 50",
                "insights.postponed[0]: must have at least 1 character(s)", "insights.hidden[1]: must be one of: K1, K2, K3, K4, K5, K6, K7, K8, K10",
            ),
            assertFailsWith<ProfileException> { parseProfile(with(""""shown": 0, "perPage": 6, "holdsAtLeast": 1, "postponed": [""], "hidden": ["K1", "K11"]""")) }.problems,
        )
    }

    /** weekly-report R9: the flag label of the report is optional, and refused empty or under another key. */
    @Test
    fun readsTheWeeklyReportSettings() {
        fun with(keys: String) = valid.dropLast(1) + ", \"weeklyReport\": {$keys}}"
        assertNull(parseProfile(valid).weeklyReport)
        assertEquals(WeeklyReportSettings("to-raise"), parseProfile(with(""""flagLabel": "to-raise"""")).weeklyReport)
        assertEquals(WeeklyReportSettings(), parseProfile(with("")).weeklyReport)
        assertEquals(
            listOf("weeklyReport.label: unknown key", "weeklyReport.flagLabel: must have at least 1 character(s)"),
            assertFailsWith<ProfileException> { parseProfile(with(""""label": "x", "flagLabel": """"")) }.problems,
        )
    }

    /** ci-robot R8: the reminders of a profile are optional, need a marker and a start date, default the rest, and refuse a number that is not whole or below 0, a date and a comment marker of another form. */
    @Test
    fun validatesTheReminderSettings() {
        fun with(keys: String) = valid.dropLast(1) + ", \"categorisation\": {\"criteria\": [], \"reminders\": {$keys}}}"
        assertNull(parseProfile(valid.dropLast(1) + ", \"categorisation\": {\"criteria\": []}}").categorisation!!.reminders)
        val defaults = parseProfile(with(""""marker": "to-sort", "startDate": "2026-03-01"""")).categorisation!!.reminders!!
        assertEquals(ReminderSettings("to-sort", "2026-03-01", 2, 7, 3, null, "<!-- categorisation-reminder -->"), defaults)
        assertEquals("to-sort-no-answer", defaults.noAnswer)
        val given = parseProfile(
            with(""""marker": "to-sort", "startDate": "2026-03-01", "delayDays": 0, "followUpDays": 14, "maxFollowUps": 1, "noAnswerLabel": "silent", "commentMarker": "<!-- sorted -->""""),
        ).categorisation!!.reminders!!
        assertEquals(ReminderSettings("to-sort", "2026-03-01", 0, 14, 1, "silent", "<!-- sorted -->"), given)
        assertEquals("silent", given.noAnswer)
        assertEquals(
            listOf(
                "categorisation.reminders.days: unknown key",
                "categorisation.reminders.marker: required key missing",
                "categorisation.reminders.startDate: expected a day, as 2027-05-15",
                "categorisation.reminders.delayDays: expected a whole number of 0 or more",
                "categorisation.reminders.followUpDays: expected a whole number of 0 or more",
                "categorisation.reminders.maxFollowUps: expected a whole number of 0 or more",
                "categorisation.reminders.noAnswerLabel: must have at least 1 character(s)",
                "categorisation.reminders.commentMarker: expected a hidden comment, as <!-- categorisation-reminder -->",
            ),
            assertFailsWith<ProfileException> {
                parseProfile(with(""""days": 2, "startDate": "1 March", "delayDays": -1, "followUpDays": 1.5, "maxFollowUps": "3", "noAnswerLabel": "", "commentMarker": "reminder""""))
            }.problems,
        )
    }
}
