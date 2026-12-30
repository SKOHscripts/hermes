package com.skohscripts.hermes.providers

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.GITHUB
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.REDMINE
import com.skohscripts.hermes.providers.github.GitHubTracker
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.providers.redmine.RedmineProject
import com.skohscripts.hermes.providers.redmine.RedmineTracker
import io.ktor.client.HttpClient
import io.ktor.http.Url
import io.ktor.http.protocolWithAuthority

/**
 * The connector of the provider that [settings] names (providers § Design), for its project or for another [project] of
 * the same tracker, such as a learning source; it asks for its [token] at each request, and a description is written with
 * [descriptionWrites] only.
 */
fun deliveryTracker(
    settings: DeliveryTrackerSettings,
    token: () -> String,
    client: HttpClient,
    project: String = settings.project,
    descriptionWrites: DescriptionWrites? = null,
): DeliveryTracker = when (settings.provider) {
    GITHUB -> GitHubTracker(settings.apiUrl, project, token, client, descriptionWrites)
    REDMINE -> RedmineProject(settings.apiUrl, project, token, client, descriptionWrites = descriptionWrites)
    else -> GitLabTracker(settings.apiUrl, project, token, client, descriptionWrites)
}

/** Where the path of a page of GitLab begins, after that of the GitLab itself (providers R47); `api` ends an address of the API written in part. */
private val GITLAB_PAGES = setOf("-", "api", "dashboard", "explore", "groups", "projects", "users")

/**
 * The address of the API to write in place of that of this tracker, when it is that of web pages (providers R47), known
 * from its text alone; `null` when it may be that of an API.
 */
val DeliveryTrackerSettings.addressToWrite: String?
    get() {
        if (provider == "redmine") return null // Its pages and its API have one address.
        val url = Url(apiUrl)
        val host = url.host.lowercase().removePrefix("www.")
        if (provider == GITHUB) return "https://api.github.com".takeIf { host == "github.com" }
        // Its pages and its API have the same address.
        if (provider == REDMINE) return null
        if ("/api/" in apiUrl || host == "github.com" || host == "api.github.com") return null
        val group = project.substringBefore('/').takeIf { '/' in project }
        val path = url.encodedPath.split('/').filter { it.isNotEmpty() }.takeWhile { it !in GITLAB_PAGES && !it.equals(group, ignoreCase = true) }
        // One segment is the path of a GitLab; two are those of a project whose group the profile lacks.
        return url.protocolWithAuthority + path.singleOrNull()?.let { "/$it" }.orEmpty() + "/api/v4"
    }

/** The scope that a token needs to read a project, `null` for a provider that has several kinds of tokens, or none that has a scope (providers R46). */
val DeliveryTrackerSettings.tokenScope: String? get() = "api".takeIf { provider == "gitlab" }

/** The link to a work item in a text of this project, its number in the first group (dependencies § Business rules). */
val DeliveryTrackerSettings.workItemLink: Regex get() = workItemLink(listOf(project))

/** [workItemLink] for the texts of several [projects] of the same tracker, which the learning base reads together. */
fun DeliveryTrackerSettings.workItemLink(projects: Collection<String>): Regex =
    when (provider) {
        GITHUB -> GitHubTracker.workItemLink(projects)
        REDMINE -> RedmineProject.workItemLink(apiUrl)
        else -> GitLabTracker.WORK_ITEM_LINK
    }

/** Whether a text of this tracker names a work item by its bare address: a Redmine writes its texts in Textile or in Markdown, does not say which, and makes a link of an address in both. */
val DeliveryTrackerSettings.bareAddresses: Boolean get() = provider == REDMINE

/**
 * The link to a request in a text, its number in the first group (dependencies R45): beside GitLab, at any address;
 * beside GitHub, whose own links end the same way, at an address of the profile only.
 */
val Profile.requestLink: Regex
    get() {
        // The requests that a request tracker names are its own work items.
        if (deliveryTracker.provider == REDMINE) return Regex("(?!)(\\d+)")
        // The one connector of request trackers: its path serves a profile that names none too.
        val path = RedmineTracker.REQUEST_PATH
        // What precedes the number, without the scheme; one without a letter nor a digit would name every work item.
        val addresses = listOfNotNull(requestTracker?.let { it.apiUrl + path }, dependencies?.requestAddress?.substringBefore("{id}"))
            .map { it.removePrefix("https").removePrefix("http") }.filter { it.any(Char::isLetterOrDigit) }
        val starts = if (deliveryTracker.provider == GITHUB) addresses.map { Regex.escape(it) } else listOf(path) + addresses.filterNot { it.endsWith(path) }.map { Regex.escape(it) }
        // Without any, a pattern that finds nothing: left empty, it would find every number.
        val start = starts.singleOrNull() ?: if (starts.isEmpty()) "(?!)" else starts.joinToString("|", "(?:", ")")
        return Regex("$start(\\d+)", RegexOption.IGNORE_CASE)
    }
