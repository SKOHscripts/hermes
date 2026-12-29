package com.skohscripts.hermes.core.profile

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.categorisation.criteria
import com.skohscripts.hermes.core.product.MAX_TRACKERS
import com.skohscripts.hermes.core.product.TRACKER_RULES
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.queues.Queue
import com.skohscripts.hermes.core.queues.planItems
import com.skohscripts.hermes.core.queues.planStep
import com.skohscripts.hermes.core.queues.queueRules
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

// The tests run in the module directory: the profiles are at the root of the repository.
private val profiles = File("../profiles")

class ProfileFilesTest {
    /** skeleton R7: the committed example profile is valid and holds the invented values of the spec, its dependency settings included. */
    @Test
    fun exampleProfileIsValid() {
        val profile = parseProfile(File(profiles, "example.json").readText())
        assertEquals(DeliveryTrackerSettings("gitlab", "https://gitlab.example.org/api/v4", "example-group/example-project"), profile.deliveryTracker)
        assertEquals("example", profile.name)
        assertEquals(listOf("Blocked by"), profile.dependencies!!.headings)
        assertEquals(RequestTrackerSettings("redmine", "https://requests.example.org", listOf("Customer"), versionLabelPrefix = "version:"), profile.requestTracker)
        assertEquals(ReminderSettings("needs-categorisation", "2026-01-01"), profile.categorisation!!.reminders)
    }

    /** product R59: the committed profile of the suite starts as it is: the three public repositories, all read only, with the labels that they share; without any one of its keys it would say something else. */
    @Test
    fun suiteProfileIsValid() {
        val text = File(profiles, "suite.json").readText()
        val suite = parseProduct(text).served()
        assertEquals("suite", suite.name)
        assertEquals(
            listOf("wip", "hermes", "Kairos").map { DeliveryTrackerSettings("github", "https://api.github.com", "SKOHscripts/$it", Access.READ, it.lowercase()) },
            suite.trackers.map { it.deliveryTracker },
        )
        for (tracker in suite.trackers) {
            // The labels as the three repositories have them.
            fun item(vararg labels: String) = WorkItem(1, "Item", WorkItemState.OPEN, "", labels = labels.toList())
            fun planned(vararg labels: String) = planItems(listOf(item(*labels)), tracker.dependencies!!, tracker.workQueues!!, Regex("#(\\d+)"), Regex("#(\\d+)")).single()
            val rules = queueRules(tracker.dependencies!!, tracker.workQueues!!)
            assertEquals(Queue.NEXT_TO_START, planStep(planned("enhancement"), rules))
            for (state in listOf("needs-decision", "needs-spec", "deferred")) assertEquals(Queue.TO_SPECIFY, planStep(planned("enhancement", state), rules), state)
            assertEquals(listOf("2 shared tooling"), planned("suite: 2 shared tooling").themes)
            assertEquals(listOf(listOf("epic"), emptyList()), listOf(planned("enhancement", "epic"), planned("enhancement")).map { it.leftOut })
        }
        val criteria = suite.trackers.map { it.categorisation?.criteria().orEmpty() }
        assertEquals(listOf(1, 2, 2), criteria.map { it.size })
        assertTrue(criteria.all { it.first().fills("enhancement") })
        assertTrue(criteria[1].last().fills("domain: guards") && criteria[2].last().fills("sync"))

        fun JsonObject.leaves(path: List<String> = emptyList()): List<List<String>> = flatMap { (key, value) -> if (value is JsonObject) value.leaves(path + key) else listOf(path + key) }
        fun JsonObject.less(path: List<String>): JsonObject = JsonObject(if (path.size == 1) this - path.single() else this + (path[0] to getValue(path[0]).jsonObject.less(path.drop(1))))
        val json = Json.parseToJsonElement(text).jsonObject
        for (path in json.leaves() - setOf(listOf("\$schema"))) assertNotEquals(suite, runCatching { parseProduct("${json.less(path)}") }.getOrNull(), "$path")
        for ((index, tracker) in json.getValue("product").jsonObject.getValue("trackers").jsonArray.withIndex()) for (path in tracker.jsonObject.leaves()) {
            val less = json.getValue("product").jsonObject.getValue("trackers").jsonArray.mapIndexed { at, one -> if (at == index) one.jsonObject.less(path) else one }
            assertNotEquals(suite, runCatching { parseProduct("${JsonObject(json + ("product" to JsonObject(mapOf("trackers" to JsonArray(less)))))}") }.getOrNull(), "$index $path")
        }
    }

    /** skeleton R25: the committed example holds each word that the pages say, and the two addresses that HERMES replaces: whoever changes one here changes what a page says. */
    @Test
    fun exampleWordsAreThoseOfTheFile() {
        val example = parseProfile(File(profiles, "example.json").readText())
        assertEquals(
            mapOf(
                "dependencies.priorityScale" to listOf("priority::1", "priority::2", "priority::3", "priority::4"),
                "dependencies.blockedLabel" to listOf("state::blocked"),
                "dependencies.fallbackState" to listOf("state::ready"),
                "requestTracker.versionLabelPrefix" to listOf("version:"),
                "priorities.arbitrateLabel" to listOf("to-arbitrate"),
                "priorities.stakeholders" to listOf("Amy Lind", "Bo Chen", "Cy Moreau"),
                "forecast.holidayCountry" to listOf("FR"),
                "forecast.extraHolidays" to listOf("2026-05-15"),
            ),
            example.copy(example = example).exampleWords().groupBy({ it.key }, { it.text }),
        )
        val dependencies = Json.parseToJsonElement(File(profiles, "example.json").readText()).jsonObject["dependencies"]!!.jsonObject
        assertEquals("https://requests.example.org/issues/{id}", dependencies["requestAddress"]!!.jsonPrimitive.content)
        assertEquals("https://gitlab.example.org/example-group/example-project/-/issues/{id}", dependencies["workItemAddress"]!!.jsonPrimitive.content)
        assertEquals(null, example.dependencies!!.workItemAddress)
    }

    /** dependencies R46: a key left out takes the word of the example, but for what names something of the project: headings, states, labels, releases, themes and addresses. */
    @Test
    fun theDefaultsAreTheWordsOfTheExample() {
        val example = parseProfile(File(profiles, "example.json").readText()).dependencies!!
        assertEquals(
            example.copy(
                headings = emptyList(), requestAddress = null, nearFinalStates = emptyList(), workflowStates = emptyList(), blockedLabel = null, fallbackState = null,
                priorityScale = emptyList(), releaseSuffix = "", themes = null, mustHave = null, requestContext = null,
            ),
            DependencySettings(),
        )
    }

    /** skeleton R7: the schema and PROFILE_RULES have the same keys, types, required keys and rules, and the schema refuses unknown keys at every level; so do the trackers of a product, listed instead of the one of the profile. */
    @Test
    fun schemaMatchesValidation() {
        val schema = Json.parseToJsonElement(File(profiles, "profile.schema.json").readText()).jsonObject
        val properties = schema["properties"]!!.jsonObject
        // The first of the two forms is the one of PROFILE_RULES.
        val forms = schema["oneOf"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("""{"required":["deliveryTracker"]}""", """{"required":["product"]}"""), forms.map { "$it" })
        assertEquals("""{"required":["product","requestTracker"]}""", "${schema["not"]}")
        val single = JsonObject(schema + ("properties" to JsonObject(properties - "product")) + ("required" to Json.parseToJsonElement("""["name", "deliveryTracker"]""")))
        assertEquals(asInTheSchema(PROFILE_RULES), rulesOf(single, "").toSet())

        val trackers = properties["product"]!!.jsonObject["properties"]!!.jsonObject.values.single().jsonObject
        assertEquals(1 to MAX_TRACKERS, trackers["minItems"]!!.jsonPrimitive.int to trackers["maxItems"]!!.jsonPrimitive.int)
        val tracker = trackers["items"]!!.jsonObject
        // What a context may hold depends on the role: the validation alone says it.
        val own = JsonObject(tracker + ("properties" to JsonObject(tracker["properties"]!!.jsonObject - "context")))
        assertEquals(asInTheSchema(TRACKER_RULES), rulesOf(own, "").toSet())
    }

    /** [rules] without what a problem says of a pattern, which the schema does not have. */
    private fun asInTheSchema(rules: List<ProfileRule>) = rules.map { it.copy(pattern = it.pattern?.copy(words = "", example = "")) }.toSet()

    private fun rulesOf(objectSchema: JsonObject, path: String): List<ProfileRule> {
        assertEquals("object", objectSchema["type"]!!.jsonPrimitive.content, path)
        assertEquals(false, objectSchema["additionalProperties"]!!.jsonPrimitive.boolean, "additionalProperties of '$path'")
        val required = objectSchema["required"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
        return objectSchema["properties"]!!.jsonObject.flatMap { (name, property) ->
            property as JsonObject
            val key = if (path.isEmpty()) name else "$path.$name"
            val type = ValueType.entries.single { it.json == property["type"]!!.jsonPrimitive.content }
            val known = setOf(
                "type", "additionalProperties", "required", "properties", "pattern", "minLength", "maxLength", "enum", "items", "minItems",
                "maxItems", "minimum", "maximum",
            )
            assertEquals(emptySet(), property.keys - known, "keywords of '$key' that the validation does not apply")
            // A list holds strings, whose bounds, pattern and values are its items'.
            val items = property["items"]?.jsonObject
            if (type == ValueType.STRINGS) assertEquals(setOf("type", "minLength"), items!!.keys - setOf("pattern", "enum"), "items of '$key'")
            val strings = items ?: property
            val rule = ProfileRule(
                key = key,
                type = type,
                required = name in required,
                pattern = strings["pattern"]?.jsonPrimitive?.content?.let { TextPattern(it, "", "") },
                minLength = strings["minLength"]?.jsonPrimitive?.int,
                maxLength = strings["maxLength"]?.jsonPrimitive?.int,
                allowed = strings["enum"]?.jsonArray?.map { it.jsonPrimitive.content },
                minItems = property["minItems"]?.jsonPrimitive?.int,
                maxItems = property["maxItems"]?.jsonPrimitive?.int,
                minimum = property["minimum"]?.jsonPrimitive?.int,
                maximum = property["maximum"]?.jsonPrimitive?.int,
            )
            listOf(rule) + if (type == ValueType.OBJECT) rulesOf(property, key) else emptyList()
        }
    }
}
