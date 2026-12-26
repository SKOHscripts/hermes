package com.skohscripts.hermes.providers

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.GITHUB
import com.skohscripts.hermes.providers.github.GitHubTracker
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import io.ktor.client.HttpClient

/**
 * The connector of the provider that [settings] names (providers § Design), for its project or for another [project] of
 * the same tracker, such as a learning source. A connector that only reads leaves [descriptionWrites] aside.
 */
fun deliveryTracker(
    settings: DeliveryTrackerSettings,
    token: String,
    client: HttpClient,
    project: String = settings.project,
    descriptionWrites: DescriptionWrites? = null,
): DeliveryTracker = when (settings.provider) {
    GITHUB -> GitHubTracker(settings.apiUrl, project, token, client)
    else -> GitLabTracker(settings.apiUrl, project, token, client, descriptionWrites)
}

/** The link to a work item in a text of this project, its number in the first group (dependencies § Business rules). */
val DeliveryTrackerSettings.workItemLink: Regex get() = workItemLink(listOf(project))

/** [workItemLink] for the texts of several [projects] of the same tracker, which the learning base reads together. */
fun DeliveryTrackerSettings.workItemLink(projects: Collection<String>): Regex =
    if (provider == GITHUB) GitHubTracker.workItemLink(projects) else GitLabTracker.WORK_ITEM_LINK
