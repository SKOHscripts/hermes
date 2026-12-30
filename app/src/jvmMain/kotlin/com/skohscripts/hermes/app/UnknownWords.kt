package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.PlannedChange
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.dependencies.RunWrite
import com.skohscripts.hermes.core.profile.ExampleWord
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.exampleWords
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.storage.LocalStore
import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.checkBoxInput
import kotlinx.html.code
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.ul

private const val STAKEHOLDERS = "priorities.stakeholders"

/**
 * The words of the example that a synchronisation would write to this tracker (dry-run R4), of those that its profile
 * still holds (skeleton R25): the labels of the dependency run; when it is the tracker of the page "Links", [ofLinks] (product R8),
 * theirs too, once the address of the request tracker is no longer the example's, where nothing answers; and from then
 * on the names that the steering shows, which are all that the [desk] of the requests gets.
 */
internal suspend fun Reached.wordsWritten(store: LocalStore, ofLinks: Reached, desk: Reached? = null): List<ExampleWord> {
    val steers = ofLinks.profile.requestTracker?.apiUrl.let { it != null && it != ofLinks.profile.example?.requestTracker?.apiUrl }
    if (this === desk) return ofLinks.profile.exampleWords().filter { it.key == STAKEHOLDERS && steers && ofLinks.profile.requestTracker?.steeringSection != null }
    val linked = this === ofLinks && steers
    fun written(key: String) = when (key) {
        "requestTracker.versionLabelPrefix", "priorities.arbitrateLabel" -> linked && tracker.writes
        STAKEHOLDERS -> linked && tracker.writes && profile.priorities?.steeringBlock != null
        else -> tracker.writes && key.startsWith("dependencies.")
    }
    // The cache is not read for whoever has replaced them.
    if (profile.exampleWords().none { written(it.key) }) return emptyList()
    return profile.exampleWords(borne = cached(store).values.flatMapTo(HashSet()) { it.labels }).filter { written(it.key) }
}

/** The words that the card of each of these trackers names, the links being those of the tracker [ofLinks] and the requests those of the [desk]; all of them on the one card of the option of the command line (dry-run R3, R4). */
internal suspend fun List<Reached>.wordsWritten(store: LocalStore, ofLinks: Reached, desk: Reached?): Map<Reached, List<ExampleWord>> {
    val words = associateWith { it.wordsWritten(store, ofLinks, desk) }
    return if (ofLinks.dryRun.forced) words.mapValues { words.values.flatten().distinct() } else words
}

/** The [words] that a synchronisation would write, on the card of the dry run (dry-run R4): a line for each key, which leads to its field. */
internal fun FlowContent.writtenWords(words: List<ExampleWord>, profile: Profile, viewer: Viewer?) {
    if (words.isEmpty()) return
    p { +message("dryRun.words") }
    ul {
        for ((key, held) in words.groupBy { it.key }) li {
            if (changesTheProfile(viewer)) a(href = profile.settingAddress(key)) { code { +key } } else code { +key }
            +"${colon()}${held.joinToString(", ") { it.text }}"
        }
    }
}

/** The box that turning the dry run of the tracker [of] off asks for while a synchronisation would then write [words] there (dry-run R4). */
internal fun FlowContent.confirmWords(words: List<ExampleWord>, of: Reached) {
    if (words.isEmpty()) return
    val confirm = message("dryRun.words.confirm")
    p {
        label {
            checkBoxInput(name = "confirm") {
                value = "yes"
                required = true
                if (of.name != null) attributes["aria-label"] = of.named(confirm)
            }
            +" $confirm"
        }
    }
}

/** The stakeholders of the [profile] that come from the example (links R3), but on a shared view, whose reader changes nothing. */
internal fun FlowContent.exampleStakeholders(profile: Profile, viewer: Viewer?) {
    val names = profile.exampleWords().filter { it.key == STAKEHOLDERS }.map { it.text }
    if (names.isEmpty() || viewer?.shared == true) return
    p {
        +message("links.exampleStakeholders", names.size, names.joinToString(", "))
        settingLink(profile, STAKEHOLDERS, viewer)
    }
}

/** The days off of this profile that come from the example. */
internal fun Profile.exampleDays(): List<ExampleWord> = exampleWords().filter { it.key.startsWith("forecast.") }

/** The [days] off of the example that a figure counts, in the sentence [said]: those that the projected ends skip (forecast R16), or those of a pace that drops (insights K10). */
internal fun FlowContent.exampleDaysOff(days: List<ExampleWord>, said: String = "readiness.exampleDays") {
    if (days.isEmpty()) return
    p { +message(said, days.joinToString(", ") { if (it.key == "forecast.holidayCountry") message("readiness.exampleDays.country", it.text) else it.text }) }
}

/** The [labels] that a plan adds and that the project does not have, or why its labels are [unread] (dry-run R8). */
internal class NewLabels(val labels: Set<String> = emptySet(), val unread: String? = null)

/** The labels that this write adds. */
internal val PlannedChange.added: List<String> get() = if (this is PlannedChange.Update) after.labels - before.labels.toSet() else emptyList()
internal val RunWrite.added: List<String> get() = change?.addLabels.orEmpty()

/**
 * This plan as a page shows it (dry-run R8): with the labels that it adds and that the project does not have. One that a
 * work item bears, by its number in [cached], is there; the [tracker] is asked for the others only.
 */
internal suspend fun Planned.checked(tracker: DeliveryTracker, cached: Map<Long, WorkItem>): Planned {
    val unknown = (changes.flatMap { it.added } + run?.writes.orEmpty().flatMap { it.added }).toSet() - cached.values.flatMapTo(HashSet()) { it.labels }
    if (unknown.isEmpty()) return this
    val found = try {
        NewLabels(unknown - tracker.labels().mapTo(HashSet()) { it.name })
    } catch (e: TrackerException) {
        NewLabels(unread = e.message.orEmpty())
    }
    return Planned(read, failures, changes, sections, run, noRun, found)
}

/** The same operation with its plan [checked]. */
internal suspend fun HeldBack.checked(tracker: DeliveryTracker, cached: Map<Long, WorkItem>) = HeldBack(operation, planned.checked(tracker, cached), toConfirm, at)

/** Above the writes, how many labels the project does not have, or why nobody knows (dry-run R8). */
internal fun FlowContent.countedLabels(new: NewLabels) {
    if (new.unread != null) p { +message("held.labelsUnread", new.unread) }
    if (new.labels.isNotEmpty()) p { +message("held.newLabels", new.labels.size) }
}

/** In the row of a write that adds the labels [added], those that the project does not have (dry-run R8). */
internal fun FlowContent.markedLabels(added: List<String>, new: NewLabels) {
    for (label in added.filter { it in new.labels }) under {
        chip(message("held.newLabel"), "short")
        +" $label"
    }
}
