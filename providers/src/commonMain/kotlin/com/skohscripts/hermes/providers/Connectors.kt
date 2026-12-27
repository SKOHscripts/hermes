package com.skohscripts.hermes.providers

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.GITHUB
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.providers.github.GitHubTracker
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.providers.redmine.RedmineTracker
import io.ktor.client.HttpClient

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
    else -> GitLabTracker(settings.apiUrl, project, token, client, descriptionWrites)
}

/** The link to a work item in a text of this project, its number in the first group (dependencies § Business rules). */
val DeliveryTrackerSettings.workItemLink: Regex get() = workItemLink(listOf(project))

/** [workItemLink] for the texts of several [projects] of the same tracker, which the learning base reads together. */
fun DeliveryTrackerSettings.workItemLink(projects: Collection<String>): Regex =
    if (provider == GITHUB) GitHubTracker.workItemLink(projects) else GitLabTracker.WORK_ITEM_LINK

/**
 * The link to a request in a text, its number in the first group (dependencies R45): beside GitLab, at any address;
 * beside GitHub, whose own links end the same way, at an address of the profile only.
 */
val Profile.requestLink: Regex
    get() {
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
