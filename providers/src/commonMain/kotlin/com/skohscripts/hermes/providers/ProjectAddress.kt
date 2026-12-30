package com.skohscripts.hermes.providers

import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.profile.GITHUB
import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Url
import io.ktor.http.decodeURLPart
import io.ktor.http.protocolWithAuthority

/** What the web address of a project says of its tracker (settings R20): the [provider], the address of its API and the [project] there. */
data class ProjectAddress(val provider: String, val apiUrl: String, val project: String)

/** How many parts of the path of an address may be those of the GitLab itself, before the groups of the project. */
private const val PATH_OF_A_GITLAB = 2

/**
 * What the address [text] of a project, or of a page of it, may say (settings R20), from its text alone and the likeliest first; empty when it names no
 * project, and for an address that carries a password, which would go into the profile. GitHub Enterprise Server is known
 * by a host that starts with "github.", Redmine by `/projects/<name>`; any other address is one of a GitLab, where nothing tells its own path from
 * the first group.
 */
fun projectAddresses(text: String): List<ProjectAddress> {
    val typed = text.trim()
    val whole = if ("://" in typed || '.' !in typed.substringBefore('/')) typed else "https://$typed"
    if (!whole.startsWith("https://", ignoreCase = true) && !whole.startsWith("http://", ignoreCase = true) || whole.any(Char::isWhitespace)) return emptyList()
    val url = runCatching { Url(whole) }.getOrNull()?.takeIf { it.user == null && it.password == null && it.host.isNotEmpty() } ?: return emptyList()
    val path = url.encodedPath.split('/').filter { it.isNotEmpty() }
    val host = url.host.lowercase()
    val site = url.protocolWithAuthority
    fun named(parts: List<String>) = parts.joinToString("/") { it.decodeURLPart() }.removeSuffix(".git")
    if (host.removePrefix("www.") == "github.com" || host.startsWith("github.")) {
        val api = if (host.startsWith("github.") && host != "github.com") "$site/api/v3" else "https://api.github.com"
        return listOfNotNull(ProjectAddress(GITHUB, api, named(path.take(2))).takeIf { path.size >= 2 })
    }
    val at = path.indexOf("projects").takeIf { it >= 0 && it + 1 < path.size && "-" !in path }
    val redmine = at?.let { ProjectAddress("redmine", (listOf(site) + path.take(it)).joinToString("/"), path[it + 1].decodeURLPart()) }
    val project = path.takeWhile { it != "-" }
    // A name that begins the path is one that GitLab keeps for itself.
    val gitlab = if (at == 0) emptyList() else (0..(project.size - 2).coerceAtMost(PATH_OF_A_GITLAB)).map { ProjectAddress("gitlab", (listOf(site) + project.take(it)).joinToString("/") + "/api/v4", named(project.drop(it))) }
    return listOfNotNull(redmine) + gitlab
}

/**
 * The one of the [projectAddresses] of [text] whose server says it is a GitLab, or the likeliest (settings R20). It is asked only when the text leaves a doubt,
 * without a token, which GitLab refuses in its own words.
 */
suspend fun HttpClient.projectAddress(text: String): ProjectAddress? {
    val all = projectAddresses(text)
    if (all.size < 2) return all.firstOrNull()
    val client = forTracker(retries = 0)
    return try {
        all.firstOrNull { it.provider == "gitlab" && client.isGitLab(it.apiUrl) }
    } catch (e: TrackerException) {
        null // Out of reach: the test of the tracker says why.
    } ?: all.first()
}

private suspend fun HttpClient.isGitLab(apiUrl: String): Boolean {
    val answer = sendOrUnreachable(Url(apiUrl).host, "$apiUrl/version") {}
    return (answer.status.value == 200 || answer.status.value == 401) && answer.bodyAsText().trimStart().startsWith('{')
}
