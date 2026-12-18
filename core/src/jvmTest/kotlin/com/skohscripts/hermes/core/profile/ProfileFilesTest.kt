package com.skohscripts.hermes.core.profile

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
    /** skeleton R7: the committed example profile is valid and holds the invented values of the spec. */
    @Test
    fun exampleProfileIsValid() {
        val profile = parseProfile(File(profiles, "example.json").readText())
        assertEquals(Profile("example", DeliveryTrackerSettings("gitlab", "https://gitlab.example.org/api/v4", "example-group/example-project")), profile)
    }

    /** skeleton R7: the schema and PROFILE_RULES have the same keys, types, required keys and rules, and the schema refuses unknown keys at every level. */
    @Test
    fun schemaMatchesValidation() {
        val schema = Json.parseToJsonElement(File(profiles, "profile.schema.json").readText()).jsonObject
        assertEquals(PROFILE_RULES.toSet(), rulesOf(schema, "").toSet())
    }

    private fun rulesOf(objectSchema: JsonObject, path: String): List<ProfileRule> {
        assertEquals("object", objectSchema["type"]!!.jsonPrimitive.content, path)
        assertEquals(false, objectSchema["additionalProperties"]!!.jsonPrimitive.boolean, "additionalProperties of '$path'")
        val required = objectSchema["required"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
        return objectSchema["properties"]!!.jsonObject.flatMap { (name, property) ->
            property as JsonObject
            val key = if (path.isEmpty()) name else "$path.$name"
            val type = ValueType.entries.single { it.json == property["type"]!!.jsonPrimitive.content }
            val known = setOf("type", "additionalProperties", "required", "properties", "pattern", "minLength", "maxLength", "enum")
            assertEquals(emptySet(), property.keys - known, "keywords of '$key' that the validation does not apply")
            val rule = ProfileRule(
                key = key,
                type = type,
                required = name in required,
                pattern = property["pattern"]?.jsonPrimitive?.content,
                minLength = property["minLength"]?.jsonPrimitive?.int,
                maxLength = property["maxLength"]?.jsonPrimitive?.int,
                allowed = property["enum"]?.jsonArray?.map { it.jsonPrimitive.content },
            )
            listOf(rule) + if (type == ValueType.OBJECT) rulesOf(property, key) else emptyList()
        }
    }
}
