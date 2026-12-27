package com.skohscripts.hermes.core.profile

import com.skohscripts.hermes.core.product.MAX_TRACKERS
import com.skohscripts.hermes.core.product.TRACKER_RULES
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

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
