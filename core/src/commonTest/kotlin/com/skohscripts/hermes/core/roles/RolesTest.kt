package com.skohscripts.hermes.core.roles

import com.skohscripts.hermes.core.roles.Permission.ADMIN_SETTINGS
import com.skohscripts.hermes.core.roles.Permission.DELIVERY_READ
import com.skohscripts.hermes.core.roles.Permission.HISTORY_READ
import com.skohscripts.hermes.core.roles.Permission.LINKS_READ
import com.skohscripts.hermes.core.roles.Permission.LINKS_WRITE
import com.skohscripts.hermes.core.roles.Permission.LOAD_READ
import com.skohscripts.hermes.core.roles.Permission.OWN_SETTINGS
import com.skohscripts.hermes.core.roles.Permission.PROJECT_MANAGE
import com.skohscripts.hermes.core.roles.Permission.RELEASE_NOTES_READ
import com.skohscripts.hermes.core.roles.Permission.RELEASE_NOTES_WRITE
import com.skohscripts.hermes.core.roles.Permission.WORK_ITEMS_WRITE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RolesTest {
    private fun role(vararg keys: String, hash: String = "00ff", enabled: Boolean = true) = Role(keys.toList(), hash, "abcd", enabled = enabled)

    /** roles-permissions R1, R2, R4, R13: a right to write gives the right to read its pages and an unknown key gives nothing; a role that is not enabled or does not exist may do nothing; the application is open until an enabled administrator has a password; the six presets. */
    @Test
    fun givesTheRightsOfARole() {
        assertEquals(setOf(LINKS_WRITE, LINKS_READ, PROJECT_MANAGE, DELIVERY_READ, ADMIN_SETTINGS, OWN_SETTINGS), granted(listOf("links.write", "project.manage", "settings.admin", "everything")))
        assertEquals(setOf(WORK_ITEMS_WRITE, DELIVERY_READ, RELEASE_NOTES_WRITE, RELEASE_NOTES_READ, HISTORY_READ), granted(listOf("workItems.write", "releaseNotes.write", "history.read")))
        assertEquals(emptySet(), granted(listOf("view", "")))
        // What measures people comes with no other right (machine-learning R34).
        assertFalse(LOAD_READ in granted(Permission.entries.filter { it != LOAD_READ }.map { it.key }))

        val roles = mapOf("Editor" to role("links.write"), "Off" to role("settings.admin", enabled = false))
        assertEquals(setOf(LINKS_WRITE, LINKS_READ), permissionsOf("Editor", roles))
        assertEquals(listOf(emptySet(), emptySet(), emptySet()), listOf("Off", "Ghost", null).map { permissionsOf(it, roles) })

        assertFalse(adminConfigured(emptyMap()) || adminConfigured(roles) || adminConfigured(mapOf("Admin" to role("settings.admin", hash = ""))))
        assertTrue(adminConfigured(roles + ("Admin" to role("settings.admin"))))

        assertEquals(listOf("reader", "releaseNotesWriter", "linksEditor", "deliveryEditor", "fullEditor", "administrator"), PRESETS.keys.toList())
        assertEquals(setOf(LINKS_READ, DELIVERY_READ, RELEASE_NOTES_READ, HISTORY_READ, OWN_SETTINGS), READER)
        assertEquals(
            listOf(emptySet(), setOf(RELEASE_NOTES_WRITE), setOf(LINKS_WRITE), setOf(WORK_ITEMS_WRITE), setOf(LINKS_WRITE, WORK_ITEMS_WRITE, PROJECT_MANAGE), Permission.entries.toSet() - READER),
            PRESETS.values.map { it - READER },
        )
    }

    /** roles-permissions R16: a roles file is taken whole, its rights sorted and each once, the state enabled and the rounds of a new password when absent; anything not valid, or no enabled administrator, and nothing is taken. */
    @Test
    fun readsARolesFile() {
        val admin = """"Admin": {"permissions": ["settings.admin", "links.read", "links.read"], "passwordHash": "00FF", "salt": "abcd"}"""
        assertEquals(
            mapOf(
                "Admin" to Role(listOf("links.read", "settings.admin"), "00FF", "abcd"),
                "Reader" to Role(listOf("history.read"), "01", "02", rounds = 1000, enabled = false),
            ),
            rolesOfFile("""{$admin, "Reader": {"permissions": ["history.read"], "passwordHash": "01", "salt": "02", "rounds": 1000, "enabled": false}}"""),
        )
        val refused = listOf(
            "", "not json", "[]", "{}", """{"Admin": 1}""",
            """{$admin, " ": {"permissions": ["links.read"], "passwordHash": "01", "salt": "02"}}""",
            """{$admin, "Other": {"permissions": [], "passwordHash": "01", "salt": "02"}}""",
            """{$admin, "Other": {"permissions": ["everything"], "passwordHash": "01", "salt": "02"}}""",
            """{$admin, "Other": {"permissions": [1], "passwordHash": "01", "salt": "02"}}""",
            """{$admin, "Other": {"permissions": "links.read", "passwordHash": "01", "salt": "02"}}""",
            """{$admin, "Other": {"permissions": ["links.read"], "passwordHash": "xyz", "salt": "02"}}""",
            """{$admin, "Other": {"permissions": ["links.read"], "passwordHash": "", "salt": "02"}}""",
            """{$admin, "Other": {"permissions": ["links.read"], "passwordHash": "01"}}""",
            """{$admin, "Other": {"permissions": ["links.read"], "passwordHash": "01", "salt": "02", "enabled": 1}}""",
            """{$admin, "Other": {"permissions": ["links.read"], "passwordHash": "01", "salt": "02", "enabled": "true"}}""",
            """{$admin, "Other": {"permissions": ["links.read"], "passwordHash": "01", "salt": "02", "rounds": 0}}""",
            """{"Admin": {"permissions": ["settings.admin"], "passwordHash": "01", "salt": "02", "enabled": false}, "Editor": {"permissions": ["links.write"], "passwordHash": "01", "salt": "02"}}""",
        )
        assertEquals(refused.map { null }, refused.map(::rolesOfFile))
    }
}
