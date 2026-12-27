package com.skohscripts.hermes.providers

import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import io.ktor.client.HttpClientConfig
import kotlin.test.Test
import kotlin.test.assertEquals

/** Gives [lines] what a connector says to the error output through this client (providers R5). */
internal fun HttpClientConfig<*>.sayingTo(lines: MutableList<String>) = install("error output") { attributes.put(ERROR_OUTPUT) { lines += it } }

class ConnectorsTest {
    /** providers R47: an address that is that of web pages gives the one of the API, by its text alone; any other gives none. */
    @Test
    fun knowsTheAddressOfWebPages() {
        fun toWrite(provider: String, address: String, project: String = "acme/intranet") = DeliveryTrackerSettings(provider, address, project).addressToWrite

        val api = "https://gitlab.example.org/api/v4"
        for (page in listOf(
            "https://gitlab.example.org",
            "https://gitlab.example.org/api",
            "https://gitlab.example.org/acme/intranet",
            "https://gitlab.example.org/Acme/intranet/-/issues",
            "https://gitlab.example.org/dashboard/projects",
            "https://gitlab.example.org/groups/acme/-/issues?state=opened#top",
        )) assertEquals(api, toWrite("gitlab", page), page)
        // The project was typed without its group, or by its number: nothing says where the path of the GitLab ends.
        for (project in listOf("intranet", "42")) assertEquals(api, toWrite("gitlab", "https://gitlab.example.org/acme/intranet", project), project)
        assertEquals("https://gitlab.example.org:8443/api/v4", toWrite("gitlab", "https://gitlab.example.org:8443/acme/intranet"))
        // A GitLab under a path keeps it.
        for (page in listOf("https://dev.example.org/gitlab", "https://dev.example.org/gitlab/acme/intranet", "https://dev.example.org/gitlab/dashboard")) {
            assertEquals("https://dev.example.org/gitlab/api/v4", toWrite("gitlab", page), page)
        }
        for (page in listOf("https://github.com", "https://www.github.com/acme/intranet", "https://GitHub.com/acme")) assertEquals("https://api.github.com", toWrite("github", page), page)

        for (address in listOf(api, "https://dev.example.org/gitlab/api/v4", "http://127.0.0.1:8080/api/v4")) assertEquals(null, toWrite("gitlab", address), address)
        for (address in listOf("https://api.github.com", "https://github.example.org/api/v3")) assertEquals(null, toWrite("github", address), address)
        // The provider is at fault, not the address: "/api/v4" would lead nowhere.
        for (address in listOf("https://github.com/acme/intranet", "https://api.github.com")) assertEquals(null, toWrite("gitlab", address), address)
    }
}
