package com.skohscripts.hermes.core.robot

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.categorisation.Criterion
import com.skohscripts.hermes.core.categorisation.criteria
import com.skohscripts.hermes.core.categorisation.impreciseThemes
import com.skohscripts.hermes.core.categorisation.labelFills
import com.skohscripts.hermes.core.dependencies.SectionFormat
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.product.FarReader
import com.skohscripts.hermes.core.profile.CategorisationSettings
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.ReminderSettings
import com.skohscripts.hermes.core.profile.ThemeSettings
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** How many values a reminder asks for, as its text says it (ci-robot R9). */
enum class MissingRule(val text: String) { ONE("only one"), SEVERAL("at least one"), SUB_THEME("choose a sub-theme of") }

/** One thing a work item misses (ci-robot R9): a criterion without value, or a theme to specify, [prefix] being its sub-themes'. */
data class Missing(val name: String, val prefix: String, val rule: MissingRule)

/** A reminder (ci-robot R10, R14): [followUp] is `null` for a first reminder, else the number read from the comments. */
data class Reminder(val item: WorkItem, val missing: List<Missing>, val followUp: Int? = null)

/** What a run may do (ci-robot R10): the first [reminders] and the [followUps] candidates, in order, and the markers to lift. */
class ReminderPlan(val reminders: List<Reminder>, val followUps: List<Reminder>, val lifts: List<WorkItem>)

/** A theme suggested with a reminder, and the related [items] that carry it (ci-robot R12). */
data class Suggestion(val theme: String, val items: List<Long>)

/** What is left after a run (ci-robot R17); [estimatedRuns] is `null` when nothing is left or nothing is sent. */
data class Coverage(val remainingNew: Int, val remainingOlder: Int, val followUpsPostponed: Int, val engineWritesPostponed: Int, val estimatedRuns: Int?) {
    val remaining: Int get() = remainingNew + remainingOlder
    val allReviewed: Boolean get() = remaining == 0 && engineWritesPostponed == 0
    val newFasterThanReminded: Boolean get() = remainingNew > 0
}

/** One action of the reminders (ci-robot R16), journaled by its [text]: the labels of [item] first, then the [comment]. */
data class ReminderAction(
    val item: Long,
    val text: String,
    val addLabels: List<String> = emptyList(),
    val removeLabels: List<String> = emptyList(),
    val comment: String? = null,
)

/** What the reminders plan (ci-robot R17): the [lines] before the [actions], the [coverage] after, the [problems] for the standard error. */
class ReminderJournal(
    val lines: List<String>,
    val problems: List<String> = emptyList(),
    val actions: List<ReminderAction> = emptyList(),
    val coverage: List<String> = emptyList(),
)

private const val SECONDS_PER_DAY = 86_400L
private const val MAX_SUGGESTIONS = 8

/**
 * What [labels] miss (ci-robot R9): each of [criteria] without value, then each theme to specify; [known] holds the labels of
 * the project, and [themes] is `null` when the rule of the precise themes is off.
 */
fun missingCriteria(labels: List<String>, known: Set<String>, criteria: List<Criterion>, themes: ThemeSettings?): List<Missing> =
    criteria.filter { criterion -> labels.none(criterion::fills) }
        .map { Missing(it.name, it.prefix, if (it.exclusive) MissingRule.ONE else MissingRule.SEVERAL) } +
        (if (themes == null) emptyList() else impreciseThemes(labels, known, themes))
            .map { Missing("Precise theme", it + themes!!.separator, MissingRule.SUB_THEME) }

/** Whether [item] was created before [startDate], `YYYY-MM-DD`, or has no creation date (ci-robot R10). */
fun isOlder(item: WorkItem, startDate: String): Boolean = item.createdAt.orEmpty().take(10) < startDate

/** The plan of the reminders of [items] at [now] (ci-robot R10); the follow-ups are candidates, not numbered yet. */
fun reminderPlan(items: List<WorkItem>, criteria: List<Criterion>, themes: ThemeSettings?, settings: ReminderSettings, now: Instant): ReminderPlan {
    val known = items.flatMap { it.labels }.toSet()
    val limit = now - settings.delayDays.days
    // By day and not to the second: the job does not start at the same second every day.
    val followUpDay = (now - settings.followUpDays.days).epochSeconds.floorDiv(SECONDS_PER_DAY)
    val reminders = mutableListOf<Reminder>()
    val followUps = mutableListOf<Reminder>()
    val lifts = mutableListOf<WorkItem>()
    for (item in items) {
        if (item.state != WorkItemState.OPEN) continue
        val missing = missingCriteria(item.labels, known, criteria, themes)
        if (settings.marker in item.labels) {
            val updated = item.updatedAt?.let(Instant::parseOrNull)
            if (missing.isEmpty()) {
                lifts += item
            } else if (settings.followUpDays > 0 && settings.maxFollowUps > 0 && settings.noAnswer !in item.labels &&
                updated != null && updated.epochSeconds.floorDiv(SECONDS_PER_DAY) <= followUpDay
            ) {
                followUps += Reminder(item, missing)
            }
        } else if (missing.isNotEmpty() && item.createdAt?.let(Instant::parseOrNull)?.let { it <= limit } == true) {
            reminders += Reminder(item, missing)
        }
    }
    val (older, new) = reminders.partition { isOlder(it.item, settings.startDate) }
    return ReminderPlan(new.sortedBy { it.item.createdAt } + older.sortedByDescending { it.item.createdAt }, followUps.sortedBy { it.item.updatedAt }, lifts)
}

/** The usernames a reminder of [item] mentions (ci-robot R11). */
fun reminderRecipients(item: WorkItem, startDate: String): List<String> =
    if (isOlder(item, startDate) && item.assignees.isNotEmpty()) item.assignees else listOfNotNull(item.author?.takeIf { it.isNotEmpty() })

/**
 * The themes to suggest for [item] (ci-robot R12): the leaf themes of the items its [section] declares as blockers and of the
 * [linked] ones, found in [byNumber], that it neither carries nor specifies.
 */
fun suggestedThemes(item: WorkItem, byNumber: Map<Long, WorkItem>, linked: Collection<Long>, themes: ThemeSettings, section: SectionFormat): List<Suggestion> {
    val found = mutableMapOf<String, MutableList<Long>>()
    for (number in (declaredBlockers(item.description, section).workItems + linked).distinct().sorted()) {
        val other = byNumber[number]?.takeIf { number != item.number } ?: continue
        for (label in other.labels) {
            val child = label + themes.separator
            if (!labelFills(label, themes.prefix) || other.labels.any { it.startsWith(child) }) continue
            if (label in item.labels || item.labels.any { it.startsWith(child) }) continue
            found.getOrPut(label) { mutableListOf() } += number
        }
    }
    return found.entries.sortedBy { it.key }.take(MAX_SUGGESTIONS).map { Suggestion(it.key, it.value) }
}

/** The comment of [reminder] (ci-robot R13), in the references GitLab renders: `@user`, `~"label"`, `#n`. */
fun reminderText(reminder: Reminder, recipients: List<String>, suggestions: List<Suggestion>, settings: ReminderSettings): String {
    val number = reminder.followUp ?: 0
    val last = number > 0 && number >= settings.maxFollowUps
    val head = when {
        number == 0 -> "Please complete the categorisation of this work item. It misses:"
        last -> "Last reminder: this work item is still incomplete. It misses:"
        else -> "Reminder $number/${settings.maxFollowUps}: this work item is still incomplete. It misses:"
    }
    return buildList {
        add((recipients.map { "@$it" } + head).joinToString(" "))
        add("")
        reminder.missing.forEach { missing ->
            // A listed criterion names each of its labels (categorisation R1); a prefix holds no comma.
            val wanted = if (',' in missing.prefix) missing.prefix.split(',').joinToString { "`${it.trim()}`" } else "`${missing.prefix}…`"
            add("- **${missing.name}**: ${missing.rule.text} $wanted")
        }
        if (suggestions.isNotEmpty()) {
            add("")
            add("Themes of the linked or blocking work items, to add if they also concern this one:")
            add("")
            suggestions.forEach { suggestion -> add("- ~\"${suggestion.theme}\" (${suggestion.items.joinToString { "#$it" }})") }
        }
        add("")
        add("Please also check that **every** theme concerned is present, at the most precise level.")
        add("")
        add("The label ~\"${settings.marker}\" is removed automatically once the work item is complete.")
        if (last) add("No reminder follows: the work item stays flagged with the label ~\"${settings.noAnswer}\".")
        add("")
        add(settings.commentMarker)
    }.joinToString("\n")
}

/**
 * The first reminders and the follow-ups of one run, [cap] at most together (ci-robot R15): one place in three for the older
 * items, then the new ones, the follow-ups, and the rest of the older ones.
 */
fun reminderShare(reminders: List<Reminder>, followUps: List<Reminder>, cap: Int, startDate: String): Pair<List<Reminder>, List<Reminder>> {
    val (older, new) = reminders.partition { isOlder(it.item, startDate) }
    val reserved = minOf(maxOf(1, cap / 3), older.size, cap)
    val keptNew = new.take(cap - reserved)
    val keptFollowUps = followUps.take(cap - reserved - keptNew.size)
    return keptNew + older.take(cap - keptNew.size - keptFollowUps.size) to keptFollowUps
}

/** What is left of [reminders] once [kept] are sent, and in how many runs of [cap] (ci-robot R17). */
fun reminderCoverage(reminders: List<Reminder>, kept: List<Reminder>, followUpsPostponed: Int, engineWritesPostponed: Int, cap: Int, startDate: String): Coverage {
    val sent = kept.map { it.item.number }.toSet()
    val (older, new) = reminders.filter { it.item.number !in sent }.partition { isOlder(it.item, startDate) }
    val left = older.size + new.size
    return Coverage(new.size, older.size, followUpsPostponed, engineWritesPostponed, if (left > 0 && cap > 0) (left + cap - 1) / cap else null)
}

/** The lines of [coverage] in the job's log (ci-robot R17). */
fun coverageLines(coverage: Coverage, cap: Int, startDate: String): List<String> = buildList {
    add(
        "Coverage: ${coverage.remaining} incomplete work item(s) left to remind (${coverage.remainingNew} created since $startDate, " +
            "${coverage.remainingOlder} earlier), ${coverage.followUpsPostponed} follow-up(s) postponed, " +
            "${coverage.engineWritesPostponed} write(s) of the dependency run postponed.",
    )
    if (coverage.estimatedRuns != null) {
        add("At $cap reminder(s) per run: about ${coverage.estimatedRuns} more run(s) to cover them all.")
    } else if (coverage.allReviewed) {
        add("Every open work item was reviewed.")
    }
    if (coverage.newFasterThanReminded) add("Warning: new work items arrive faster than they are reminded: raise --max-reminders.")
}

/**
 * The reminders on [tracker] (ci-robot R8, R14, R16, R17): [plan] reads the comments and the links it needs and writes
 * nothing; [apply] sends one action. [categorisation] holds the reminder settings, [dependencies] the themes and the section, in which
 * [elsewhere] tells the work items of other projects (R18).
 */
class ReminderRun(
    private val tracker: DeliveryTracker, categorisation: CategorisationSettings, dependencies: DependencySettings, workItemLink: Regex, requestLink: Regex,
    elsewhere: FarReader? = null,
) {
    private val settings = requireNotNull(categorisation.reminders) { "the profile has no reminder settings" }
    private val criteria = categorisation.criteria()
    private val themes = dependencies.themes
    private val preciseThemes = themes.takeIf { categorisation.preciseThemes }
    private val section = dependencies.sectionFormat(workItemLink, requestLink, elsewhere)

    /**
     * Plans the reminders of [items] at [now]: [cap] first reminders and follow-ups at most, all of them with [force];
     * [engineWritesPostponed] is what the dependency run left for the next run, for the coverage.
     */
    suspend fun plan(items: List<WorkItem>, now: Instant, cap: Int, force: Boolean, engineWritesPostponed: Int): ReminderJournal {
        if (Capability.LABELS !in tracker.capabilities || Capability.COMMENTS !in tracker.capabilities) {
            return ReminderJournal(listOf("Reminders: none, the tracker does not support labels and comments."))
        }
        val plan = reminderPlan(items, criteria, preciseThemes, settings, now)
        val problems = mutableListOf<String>()
        val ready = mutableListOf<Reminder>()
        val exhausted = mutableListOf<WorkItem>()
        for (candidate in plan.followUps) {
            if (!force && ready.size >= cap) break
            val count = try {
                tracker.comments(candidate.item.number).count { !it.system && settings.commentMarker in it.body }
            } catch (e: TrackerException) {
                problems += "#${candidate.item.number}: comments unreadable: ${e.message}; follow-up postponed"
                continue
            }
            if (count > settings.maxFollowUps) exhausted += candidate.item else ready += candidate.copy(followUp = count)
        }
        val (kept, followUps) = if (force) plan.reminders to ready.toList() else reminderShare(plan.reminders, ready, cap, settings.startDate)
        // The candidates not read, those that could not be read and those ready but not kept: all come back at the next run.
        val postponed = plan.followUps.size - followUps.size - exhausted.size
        val lines = mutableListOf(
            "Reminders: ${plan.reminders.size} work item(s) to remind, ${plan.followUps.size} possible follow-up(s), ${plan.lifts.size} marker(s) to lift " +
                "(criteria: ${criteria.joinToString { it.name }}; reminder after ${settings.delayDays} day(s), to the author since ${settings.startDate}, " +
                "to the assignees before).",
        )
        if (kept.size < plan.reminders.size || postponed > 0) {
            lines += "Slice of this run: ${kept.size} reminder(s), ${plan.reminders.size - kept.size} postponed to the next run; " +
                "${followUps.size} follow-up(s), $postponed postponed."
        }
        val byNumber = items.associateBy { it.number }
        val actions = (kept + followUps).map { send(it, byNumber) } +
            exhausted.map {
                val text = "${settings.maxFollowUps} follow-up(s) without answer: label \"${settings.noAnswer}\" set, nobody notified"
                ReminderAction(it.number, text, addLabels = listOf(settings.noAnswer))
            } +
            plan.lifts.map { ReminderAction(it.number, "marker lifted: the work item is complete", removeLabels = listOf(settings.marker, settings.noAnswer)) }
        val coverage = reminderCoverage(plan.reminders, kept, postponed, engineWritesPostponed, cap, settings.startDate)
        return ReminderJournal(lines, problems, actions, coverageLines(coverage, cap, settings.startDate))
    }

    /** Sends [action] (R16): the labels first, so that a comment that fails is never posted twice; answers the error, `null` when sent. */
    suspend fun apply(action: ReminderAction): String? = try {
        if (action.addLabels.isNotEmpty() || action.removeLabels.isNotEmpty()) {
            tracker.update(action.item, WorkItemChange(addLabels = action.addLabels, removeLabels = action.removeLabels))
        }
        action.comment?.let { tracker.addComment(action.item, it) }
        null
    } catch (e: TrackerException) {
        e.message
    }

    private suspend fun send(reminder: Reminder, byNumber: Map<Long, WorkItem>): ReminderAction {
        val item = reminder.item
        val recipients = reminderRecipients(item, settings.startDate)
        val suggestions = if (themes == null) emptyList() else suggestedThemes(item, byNumber, linked(item), themes, section)
        val number = reminder.followUp
        val what = if (number == null || number == 0) "reminder" else "follow-up $number/${settings.maxFollowUps}"
        val who = if (recipients.isEmpty()) "without recipient" else "to " + recipients.joinToString { "@$it" }
        val text = "$what $who: missing ${reminder.missing.joinToString { it.name }}" +
            if (suggestions.isEmpty()) "" else "; suggested themes: ${suggestions.joinToString { it.theme }}"
        val label = when {
            number == null -> settings.marker
            number > 0 && number >= settings.maxFollowUps -> settings.noAnswer
            else -> null
        }
        return ReminderAction(item.number, text, addLabels = listOfNotNull(label), comment = reminderText(reminder, recipients, suggestions, settings))
    }

    /** The items of the project that the links of [item] name; none when they cannot be read (R12). */
    private suspend fun linked(item: WorkItem): List<Long> = try {
        tracker.links(item.number).filter { it.projectId == item.projectId }.map { it.number }
    } catch (e: TrackerException) {
        emptyList()
    }
}
