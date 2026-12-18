package com.skohscripts.hermes.core.profile

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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

    /** skeleton R6: every problem is listed, one per key, not only the first; invalid JSON is one problem. */
    @Test
    fun listsEveryProblem() {
        val error = assertFailsWith<ProfileException> {
            parseProfile("""{"name": "Bad Name", "deliveryTracker": {"provider": "redmine", "apiUrl": "ftp://x?y", "project": 7}}""")
        }
        assertEquals(
            listOf(
                "name: must match ^[a-z0-9][a-z0-9-]*$",
                "deliveryTracker.provider: must be one of: gitlab",
                "deliveryTracker.apiUrl: must match ^https?://[^/?#\\s]+(/[^?#\\s]*)?$",
                "deliveryTracker.project: expected a string",
            ),
            error.problems,
        )
        assertEquals(
            listOf("name: required key missing", "deliveryTracker: required key missing"),
            assertFailsWith<ProfileException> { parseProfile("{}") }.problems,
        )
        assertEquals(
            listOf("name: must be from 1 to 64 characters", "name: must match ^[a-z0-9][a-z0-9-]*$", "deliveryTracker: expected an object"),
            assertFailsWith<ProfileException> { parseProfile("""{"name": "", "deliveryTracker": []}""") }.problems,
        )
        val notJson = assertFailsWith<ProfileException> { parseProfile("{name") }.problems
        assertEquals(1, notJson.size)
        assertTrue(notJson.single().startsWith("\$: not valid JSON: "), notJson.single())
        assertEquals(listOf("\$: expected an object"), assertFailsWith<ProfileException> { parseProfile("[]") }.problems)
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
}
