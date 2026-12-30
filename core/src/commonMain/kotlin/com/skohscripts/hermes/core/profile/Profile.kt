package com.skohscripts.hermes.core.profile

import com.skohscripts.hermes.core.categorisation.criteria
import com.skohscripts.hermes.core.forecast.HORIZON_WEEKS
import com.skohscripts.hermes.core.forecast.SAMPLE_WEEKS
import com.skohscripts.hermes.core.forecast.STUCK_LISTED
import com.skohscripts.hermes.core.forecast.THROUGHPUT_WEEKS
import com.skohscripts.hermes.core.insights.InsightKind
import com.skohscripts.hermes.core.learning.Reach
import com.skohscripts.hermes.core.priorities.DEFAULT_STAKEHOLDERS
import com.skohscripts.hermes.core.priorities.Stakeholder
import com.skohscripts.hermes.core.priorities.WEIGHT_SUFFIX
import com.skohscripts.hermes.core.priorities.stakeholderOf
import com.skohscripts.hermes.core.priorities.stakeholders
import com.skohscripts.wip.holidays.PublicHolidays
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * A profile: which tracker the application reads, never its token (skeleton R6, decision 0006), the settings of the
 * dependency run when it has them (dependencies R25), those of the work queues (work-queues R21), and its request
 * tracker (providers R24).
 */
@Serializable
data class Profile(
    val name: String,
    /** The language of the pages (work-queues R35). */
    val language: String = "en",
    val deliveryTracker: DeliveryTrackerSettings,
    val dependencies: DependencySettings? = null,
    val workQueues: WorkQueueSettings? = null,
    val requestTracker: RequestTrackerSettings? = null,
    val categorisation: CategorisationSettings? = null,
    val forecast: ForecastSettings = ForecastSettings(),
    val backlog: BacklogSettings = BacklogSettings(),
    val insights: InsightSettings = InsightSettings(),
    val weeklyReport: WeeklyReportSettings? = null,
    val priorities: PrioritySettings? = null,
    val learning: LearningSettings? = null,
    /** The labels of a closed work item that was not done (product R12). */
    val notDelivered: List<String> = emptyList(),
    /** The rank of each priority of the scale among those of the other trackers (product R15); none when its tracker gives none. */
    @Transient
    val priorityRanks: List<Int> = emptyList(),
    /** What the values of its criteria count as over the product, by criterion (product R16); none when its context says none. */
    @Transient
    val equivalents: Map<String, Map<String, String>> = emptyMap(),
    /** The unit of the weights of its work items, "points", "hours" or "none" (product R17); `null` when its context does not say. */
    @Transient
    val weightUnit: String? = null,
    /** Those of [RETIRED_KEYS] that the file still holds, for the application and WALL-E to say (skeleton R6). */
    @Transient
    val retired: List<String> = emptyList(),
    /** The example profile, to tell its words from those of the project (skeleton R25); `null` in the demo, which runs on it. */
    @Transient
    val example: Profile? = null,
) {
    /** The stakeholders who rate the requests, the owner marked (collaborative-priorities R2, R3). */
    val stakeholders: List<Stakeholder> get() = stakeholders(priorities?.stakeholders.orEmpty().mapNotNull(::stakeholderOf), priorities?.owner)
}

/** What the priorities read of a profile: the stakeholders, each "<ID>=<name>" or "<ID>=<name>*<weight>", and their owner (collaborative-priorities R1). */
@Serializable
data class PrioritySettings(
    val stakeholders: List<String> = emptyList(),
    val owner: String? = null,
    /** The age, in days, from which the links page asks for a new import of the workbooks; 5 without it (collaborative-priorities R14). */
    val reimportAfterDays: Int? = null,
    /** The label of the work items whose stakeholders disagree, and the spread from which they do; 2 without it (links R23). */
    val arbitrateLabel: String? = null,
    val divergenceThreshold: Int? = null,
    /** The steering block of the work items: written when present, in these words (links R21, R22). */
    val steeringBlock: SteeringBlockSettings? = null,
)

/** The words of the steering block (links R21): a profile gives those its tracker already holds. */
@Serializable
data class SteeringBlockSettings(
    val title: String = "Steering (synchronised - do not edit by hand)",
    val severalRequests: String = "This work item covers **{count} requests**: {ids}.",
    val requestHeading: String = "Request #{id}",
    val field: String = "Field",
    val value: String = "Value",
    val request: String = "Request",
    val subject: String = "Subject",
    val status: String = "Status",
    val version: String = "Target version",
    val batch: String = "Batch",
    val finalPriority: String = "Final priority",
    val modified: String = "Modified in the request tracker",
    val stakeholder: String = "Stakeholder",
    val priority: String = "Priority",
    val comment: String = "Comment",
    val syncLine: String = "Last synchronised:",
)

/** What the weekly report reads of a profile: the label of the work items to raise at another meeting (weekly-report R9). */
@Serializable
data class WeeklyReportSettings(val flagLabel: String? = null)

/**
 * What the learning base reads of a profile (machine-learning R36, R38, R42): whether the history of the project is
 * recorded, which it is without the key, whether learning is [enabled] (R1), which it is not without the key, the projects kept out of the base, each by its path, whether the
 * [comments] people wrote are read (R39), which they are without the key, the learning [sources], other projects of
 * the delivery tracker read for the base only (R7), and the automatic copies kept: those of [backupDays] days and
 * the first one of [backupWeeks] weeks; the projects [unselected], which teach nothing to the others, and how far the
 * dates look for their past, [datesReach] (R67); whether the [load] by person is on (R34), the weeks it covers, and the share of
 * full time of those who do not work full time, each "<username>=<share>" (R33).
 */
@Serializable
data class LearningSettings(
    val record: Boolean = true,
    val excluded: List<String> = emptyList(),
    val backupDays: Int = 7,
    val backupWeeks: Int = 4,
    val comments: Boolean = true,
    val sources: List<String> = emptyList(),
    val unselected: List<String> = emptyList(),
    val datesReach: String = Reach.SELECTED.key,
    val enabled: Boolean = false,
    val load: Boolean = false,
    val loadWeeks: Int = 4,
    val loadShares: List<String> = emptyList(),
) {
    /** The share of full time of the person whose [usernames] these are (machine-learning R33): the smallest one that is said, else 1. */
    fun shareOf(usernames: Collection<String>): Double =
        loadShares.filter { said -> usernames.any { it.equals(said.substringBefore('=').trim(), ignoreCase = true) } }.minOfOrNull { it.substringAfter('=').trim().toDouble() } ?: 1.0
}

/**
 * The holidays the projections skip: the national ones of a country of the shared module, and the team's own days (forecast
 * R15); and the weeks that the throughput and the samples of the forecast look back on (forecast R2, R3).
 */
@Serializable
data class ForecastSettings(
    val holidayCountry: String? = null,
    val extraHolidays: List<String> = emptyList(),
    val throughputWeeks: Int = THROUGHPUT_WEEKS,
    val sampleWeeks: Int = SAMPLE_WEEKS,
)

/** The days without update after which an open item is stale (backlog R6), and the length of the lists of stale and of stuck items (forecast R23). */
@Serializable
data class BacklogSettings(val staleDays: Int = 30, val listLength: Int = STUCK_LISTED)

/**
 * What HERMES points out (insights R17): the insights shown on their page and at most on another (R3), the open work items that one must hold to be pointed
 * out (K1), the labels that mean "postponed" (K2), and the kinds never shown.
 */
@Serializable
data class InsightSettings(
    val shown: Int = 5,
    val perPage: Int = 2,
    val holdsAtLeast: Int = 3,
    val postponed: List<String> = emptyList(),
    val hidden: List<String> = emptyList(),
)

/**
 * The criteria asked of each open work item, each "<name>=<prefix>", the rule of the precise themes (categorisation R1, R3),
 * and the author reminders of WALL-E, none without [reminders] (ci-robot R8).
 */
@Serializable
data class CategorisationSettings(val criteria: List<String>, val preciseThemes: Boolean = true, val reminders: ReminderSettings? = null)

/**
 * The author reminders (ci-robot R8): the [marker] label of a reminded item, the day from which the author is the one reminded,
 * the days before the first reminder and before each follow-up, the number of follow-ups, the label left once they are over,
 * and the hidden comment that ends and counts each reminder.
 */
@Serializable
data class ReminderSettings(
    val marker: String,
    val startDate: String,
    val delayDays: Int = 2,
    val followUpDays: Int = 7,
    val maxFollowUps: Int = 3,
    val noAnswerLabel: String? = null,
    val commentMarker: String = "<!-- categorisation-reminder -->",
) {
    /** The "no answer" label: the profile's, else the marker followed by "-no-answer". */
    val noAnswer: String get() = noAnswerLabel ?: "$marker-no-answer"
}

/** What HERMES may do in a tracker (product R7). */
enum class Access { READ, WRITE }

/** A part of the steering that a tracker takes part in, under its [key] of the profile (product R48). */
enum class Part {
    BACKLOG, QUEUES, RELEASES, REPORT, LOAD, LINKS;

    val key: String get() = name.lowercase()
}

/** The age, in hours, from which HERMES refreshes a tracker by itself when the profile does not say (storage R28). */
private const val REFRESH_AFTER_HOURS = 24

/**
 * The delivery tracker of a profile. [access], [name], [parts] and [dates], whether the pages say when its work items will
 * probably end, come from the product that lists it (product R1, R48, R76), as [followed], whether it is a request tracker
 * that is read whole (R77); a profile that names its one tracker may write to it, except to a repository of GitHub, gives it
 * no name, and steers with all of it.
 */
@Serializable
data class DeliveryTrackerSettings(
    val provider: String,
    val apiUrl: String,
    val project: String,
    @Transient val access: Access = Access.WRITE,
    @Transient val name: String = "",
    @Transient val parts: Set<Part> = Part.entries.toSet(),
    @Transient val dates: Boolean = true,
    @Transient val followed: Boolean = false,
    /** The age of its data, in hours, from which HERMES refreshes it by itself; 0 for never (storage R28). */
    val refreshAfterHours: Int = REFRESH_AFTER_HOURS,
)

/** The request tracker of a profile, never its key (providers R24); [name] and [parts] as those of a delivery tracker. */
@Serializable
data class RequestTrackerSettings(
    val provider: String,
    val apiUrl: String,
    /** The names of the custom fields that the sync of the links keeps (links R8). */
    val followedFields: List<String> = emptyList(),
    /** The statuses of a resolved request, by prefix (links R11). */
    val solvableStatuses: List<String> = listOf("Resolved", "Closed"),
    /** The prefix of the version labels; none are written without it (links R12). */
    val versionLabelPrefix: String? = null,
    /** Whether the work items of one request are marked related (links R13). */
    val relatedLinks: Boolean = true,
    /** The section written at the end of the description of a linked request; none is written without it (links R27, R28). */
    val steeringSection: SteeringSectionSettings? = null,
    @Transient val name: String = "",
    @Transient val parts: Set<Part> = setOf(Part.LINKS),
)

/**
 * The steering section of a request (links R27): the [markers] around it, how the [finishedStatuses] of a request that
 * is no longer written to start (guards R10), and its words, a profile giving those its tracker already holds.
 */
@Serializable
data class SteeringSectionSettings(
    val markers: MarkerSettings,
    val finishedStatuses: List<String>,
    val title: String = "Priorities (synchronised - do not edit by hand)",
    val field: String = "Field",
    val value: String = "Value",
    val finalPriority: String = "Final priority",
    val modified: String = "Modified in the request tracker",
    val stakeholder: String = "Stakeholder",
    val priority: String = "Priority",
    val comment: String = "Comment",
    val syncLine: String = "Last synchronised:",
)

/**
 * The texts, markers, states, scale, suffix and switches of the dependency run (dependencies § Interfaces). A key left out has the
 * word of the example, or nothing when it names something of the project, and what rests on it writes nothing (dependencies R46, R47).
 */
@Serializable
data class DependencySettings(
    val headings: List<String> = emptyList(),
    val columns: List<String> = listOf("Blocker", "Source", "Version", "Status", "Blocking"),
    val workItemSource: String = "Tracker",
    val requestSource: String = "Request",
    val liftedWords: List<String> = listOf("lifted"),
    val blockingWord: String = "**blocking**",
    val openWord: String = "open",
    val developmentFinishedWord: String = "development finished",
    val closedWord: String = "closed",
    val help: String = "_Add a work item number or a request link here._",
    val tableMarkers: MarkerSettings = MarkerSettings("<!-- BLOCKERS:START -->", "<!-- BLOCKERS:END -->"),
    val syncMarker: String = "<!-- BLOCKERS:SYNC {ids} -->",
    val contextMarkers: MarkerSettings = MarkerSettings("<!-- BLOCKERS:CONTEXT {id} -->", "<!-- BLOCKERS:CONTEXT:END -->"),
    val steeringMarkers: MarkerSettings = MarkerSettings("<!-- STEERING:START -->", "<!-- STEERING:END -->"),
    val workItemAddress: String? = null,
    val requestAddress: String? = null,
    val nearFinalStates: List<String> = emptyList(),
    val workflowStates: List<String> = emptyList(),
    val blockedLabel: String? = null,
    val fallbackState: String? = null,
    val priorityScale: List<String> = emptyList(),
    val releaseSuffix: String = "",
    val themes: ThemeSettings? = null,
    val mustHave: MustHaveSettings? = null,
    val nativeLinks: Boolean = true,
    val requestContext: RequestContextSettings? = null,
    /** Whether the run creates the milestone of a release that has none, and its due date in working days from the day of the run (dependencies R44). */
    val createMissingReleases: Boolean = false,
    val newReleaseDays: Int = 50,
)

/** The texts of a request's context table (dependencies R27). */
@Serializable
data class RequestContextSettings(val title: String, val columns: List<String>, val fields: List<String>)

@Serializable
data class MarkerSettings(val start: String, val end: String)

/** The theme labels' family: `<prefix>a<separator>b` (dependencies R16). */
@Serializable
data class ThemeSettings(val prefix: String, val separator: String)

/** The label of a must-have item and the milestone it gets (dependencies R16). */
@Serializable
data class MustHaveSettings(val label: String, val milestone: String)

/** The value of `workQueues.withoutState` that takes an item without state for one that is ready (product R14). */
const val NEXT_TO_START = "nextToStart"

/** Whether the pages ask for the state of an open work item that has none: not when the profile takes it for one that is ready (product R14). */
val Profile.asksForState: Boolean get() = workQueues?.withoutState == null

/** The steps of the workflow as the work queues read them (work-queues § Interfaces). */
@Serializable
data class WorkQueueSettings(
    val stateQueues: StateQueueSettings = StateQueueSettings(),
    /** The queue of an open item without state: [NEXT_TO_START], or "to qualify" without the key (product R14). */
    val withoutState: String? = null,
    /** The labels that leave an open work item out of "To do" (work-queues R42). */
    val leftOut: List<String> = emptyList(),
    val solvableState: String? = null,
    val acceptance: AcceptanceSettings? = null,
    val importance: ImportanceSettings? = null,
    /** The days before a due date from which it comes before the priority; 0 switches the rule off (work-queues R6). */
    val dueSoonDays: Int = 30,
)

/** The workflow states that feed each queue fed by a state (work-queues R2). */
@Serializable
data class StateQueueSettings(
    val integrated: List<String> = emptyList(),
    val toIntegrate: List<String> = emptyList(),
    val controlAndMonitoring: List<String> = emptyList(),
    val development: List<String> = emptyList(),
    val nextToStart: List<String> = emptyList(),
    val toSpecify: List<String> = emptyList(),
    val toDraftRequirements: List<String> = emptyList(),
)

/** The prefix of the acceptance labels and the three values that have a queue (work-queues R2). */
@Serializable
data class AcceptanceSettings(val prefix: String, val validated: String, val inProgress: String, val toAssign: String)

/** The two importance labels (work-queues R20). */
@Serializable
data class ImportanceSettings(val mustHave: String? = null, val optional: String? = null)

enum class ValueType(val json: String) { STRING("string"), OBJECT("object"), STRINGS("array"), BOOLEAN("boolean"), INTEGER("integer") }

/** How a text is written: its [regex], which the schema repeats, and what a problem says in its place, [words] and an [example] (skeleton R6). */
data class TextPattern(val regex: String, val words: String, val example: String)

/**
 * One key of the profile table of skeleton.md and of the domain specs it names; [key] is a dotted path.
 * For a list of strings, [minLength], [maxLength] and [pattern] bound each item and [minItems] and [maxItems] the list;
 * [minimum] and [maximum] bound a whole number.
 */
data class ProfileRule(
    val key: String,
    val type: ValueType,
    val required: Boolean,
    val pattern: TextPattern? = null,
    val minLength: Int? = null,
    val maxLength: Int? = null,
    val allowed: List<String>? = null,
    val minItems: Int? = null,
    val maxItems: Int? = null,
    val minimum: Int? = null,
    val maximum: Int? = null,
)

private fun text(key: String, required: Boolean = true, pattern: TextPattern? = null) =
    ProfileRule(key, ValueType.STRING, required, pattern = pattern, minLength = 1)

private fun texts(key: String, minItems: Int = 0, maxItems: Int? = null, required: Boolean = true) =
    ProfileRule(key, ValueType.STRINGS, required, minLength = 1, minItems = minItems, maxItems = maxItems)

private fun markers(key: String, startPattern: TextPattern? = null, required: Boolean = true) = listOf(
    ProfileRule(key, ValueType.OBJECT, required),
    text("$key.start", pattern = startPattern),
    text("$key.end"),
)

/** A text holding `{<name>}` anywhere, as the schema's pattern says it; [what] goes there. */
private fun holding(name: String, example: String, what: String = "the number goes") =
    TextPattern("^[\\s\\S]*\\{$name\\}[\\s\\S]*$", "a text with {$name} where $what", example)

/** An absolute http(s) address with a host, without query or fragment. */
internal val ADDRESS = TextPattern(
    "^https?://[^/?#\\s]+(/[^?#\\s]*)?$", "an address that starts with http:// or https:// and holds no space, ? or #", "https://gitlab.example.org/api/v4",
)

private val DAY = TextPattern("^\\d{4}-\\d{2}-\\d{2}$", "a day", "2027-05-15")

/** The provider of the delivery trackers that are repositories of GitHub (providers R34). */
const val GITHUB = "github"

/** The provider whose requests HERMES reads one at a time, or whole as the work items of a delivery tracker (product R77). */
const val REDMINE = "redmine"

/** What GitHub lets an owner and a repository be called: they are parts of the address of a write (providers R42), so never ".." nor a sign of an address. */
private val GITHUB_PROJECT = Regex("[\\w-]+/(?!\\.{1,2}$)[\\w.-]+")

/** The keys of an earlier release that a profile may still hold, whatever their value, and that nothing reads (skeleton R6). */
val RETIRED_KEYS: Set<String> = setOf("dependencies.requestLink")

/** The addresses that the example gives to a work item, to its request tracker and to a request: the first and the last are replaced (skeleton R25). */
internal const val EXAMPLE_WORK_ITEM = "https://gitlab.example.org/example-group/example-project/-/issues/{id}"
private const val EXAMPLE_REQUESTS = "https://requests.example.org"
private const val EXAMPLE_REQUEST = "$EXAMPLE_REQUESTS/issues/{id}"

/** The profile table as data; profiles/profile.schema.json says the same (ProfileFilesTest). */
val PROFILE_RULES: List<ProfileRule> = listOf(
    ProfileRule("\$schema", ValueType.STRING, required = false),
    ProfileRule(
        "name", ValueType.STRING, required = true,
        pattern = TextPattern("^[a-z0-9][a-z0-9-]*$", "lower-case letters, digits and hyphens only", "my-product"), minLength = 1, maxLength = 64,
    ),
    ProfileRule("language", ValueType.STRING, required = false, allowed = listOf("en", "fr")),
    texts("notDelivered", required = false),
    ProfileRule("deliveryTracker", ValueType.OBJECT, required = true),
    ProfileRule("deliveryTracker.provider", ValueType.STRING, required = true, allowed = listOf("gitlab", GITHUB)),
    ProfileRule("deliveryTracker.apiUrl", ValueType.STRING, required = true, pattern = ADDRESS),
    ProfileRule("deliveryTracker.project", ValueType.STRING, required = true, minLength = 1, maxLength = 255),
    ProfileRule("deliveryTracker.refreshAfterHours", ValueType.INTEGER, required = false, minimum = 0),
    ProfileRule("dependencies", ValueType.OBJECT, required = false),
    texts("dependencies.headings", required = false),
    texts("dependencies.columns", minItems = 5, maxItems = 5, required = false),
    text("dependencies.workItemSource", required = false),
    text("dependencies.requestSource", required = false),
    texts("dependencies.liftedWords", minItems = 1, required = false),
    text("dependencies.blockingWord", required = false),
    text("dependencies.openWord", required = false),
    text("dependencies.developmentFinishedWord", required = false),
    text("dependencies.closedWord", required = false),
    text("dependencies.help", required = false),
) + markers("dependencies.tableMarkers", required = false) + listOf(
    text("dependencies.syncMarker", required = false, pattern = holding("ids", "<!-- BLOCKERS:SYNC {ids} -->", what = "the numbers go")),
) + markers("dependencies.contextMarkers", startPattern = holding("id", "<!-- BLOCKERS:CONTEXT {id} -->"), required = false) +
    markers("dependencies.steeringMarkers", required = false) + listOf(
    text("dependencies.workItemAddress", required = false, pattern = holding("id", EXAMPLE_WORK_ITEM)),
    text("dependencies.requestAddress", required = false, pattern = holding("id", EXAMPLE_REQUEST)),
    texts("dependencies.nearFinalStates", required = false),
    texts("dependencies.workflowStates", required = false),
    text("dependencies.blockedLabel", required = false),
    text("dependencies.fallbackState", required = false),
    texts("dependencies.priorityScale", required = false),
    text("dependencies.releaseSuffix", required = false),
    ProfileRule("dependencies.createMissingReleases", ValueType.BOOLEAN, required = false),
    ProfileRule("dependencies.newReleaseDays", ValueType.INTEGER, required = false, minimum = 1, maximum = 520),
    ProfileRule("dependencies.themes", ValueType.OBJECT, required = false),
    text("dependencies.themes.prefix"),
    text("dependencies.themes.separator"),
    ProfileRule("dependencies.mustHave", ValueType.OBJECT, required = false),
    text("dependencies.mustHave.label"),
    text("dependencies.mustHave.milestone"),
    ProfileRule("dependencies.nativeLinks", ValueType.BOOLEAN, required = false),
    ProfileRule("dependencies.requestContext", ValueType.OBJECT, required = false),
    text("dependencies.requestContext.title", pattern = holding("link", "**Request {link}**", what = "the link goes")),
    texts("dependencies.requestContext.columns", minItems = 2, maxItems = 2),
    texts("dependencies.requestContext.fields", minItems = 4, maxItems = 4),
    ProfileRule("workQueues", ValueType.OBJECT, required = false),
    ProfileRule("workQueues.stateQueues", ValueType.OBJECT, required = false),
) + listOf("integrated", "toIntegrate", "controlAndMonitoring", "development", "nextToStart", "toSpecify", "toDraftRequirements").map {
    texts("workQueues.stateQueues.$it", required = false)
} + listOf(
    ProfileRule("workQueues.withoutState", ValueType.STRING, required = false, allowed = listOf(NEXT_TO_START)),
    texts("workQueues.leftOut", required = false),
    text("workQueues.solvableState", required = false),
    ProfileRule("workQueues.acceptance", ValueType.OBJECT, required = false),
    text("workQueues.acceptance.prefix"),
    text("workQueues.acceptance.validated"),
    text("workQueues.acceptance.inProgress"),
    text("workQueues.acceptance.toAssign"),
    ProfileRule("workQueues.dueSoonDays", ValueType.INTEGER, required = false, minimum = 0),
    ProfileRule("workQueues.importance", ValueType.OBJECT, required = false),
    text("workQueues.importance.mustHave", required = false),
    text("workQueues.importance.optional", required = false),
    ProfileRule("requestTracker", ValueType.OBJECT, required = false),
    ProfileRule("requestTracker.provider", ValueType.STRING, required = true, allowed = listOf("redmine")),
    ProfileRule("requestTracker.apiUrl", ValueType.STRING, required = true, pattern = ADDRESS.copy(example = EXAMPLE_REQUESTS)),
    texts("requestTracker.followedFields", required = false),
    texts("requestTracker.solvableStatuses", minItems = 1, required = false),
    text("requestTracker.versionLabelPrefix", required = false),
    ProfileRule("requestTracker.relatedLinks", ValueType.BOOLEAN, required = false),
    ProfileRule("requestTracker.steeringSection", ValueType.OBJECT, required = false),
) + markers("requestTracker.steeringSection.markers") + listOf(
    texts("requestTracker.steeringSection.finishedStatuses", minItems = 1),
    text("requestTracker.steeringSection.title", required = false),
    text("requestTracker.steeringSection.field", required = false),
    text("requestTracker.steeringSection.value", required = false),
    text("requestTracker.steeringSection.finalPriority", required = false),
    text("requestTracker.steeringSection.modified", required = false),
    text("requestTracker.steeringSection.stakeholder", required = false),
    text("requestTracker.steeringSection.priority", required = false),
    text("requestTracker.steeringSection.comment", required = false),
    text("requestTracker.steeringSection.syncLine", required = false),
    ProfileRule("categorisation", ValueType.OBJECT, required = false),
    ProfileRule(
        "categorisation.criteria", ValueType.STRINGS, required = true,
        pattern = TextPattern(
            "^[^=]*\\S[^=]*=(\\s*\\S+:\\s*|[^,]*[^,\\s][^,]*(,[^,]*[^,\\s][^,]*)+)$",
            "a name, =, then a prefix that ends with a colon, or two labels or more with commas between them", "Theme=theme:",
        ), minLength = 1, minItems = 0,
    ),
    ProfileRule("categorisation.preciseThemes", ValueType.BOOLEAN, required = false),
    ProfileRule("categorisation.reminders", ValueType.OBJECT, required = false),
    text("categorisation.reminders.marker"),
    text("categorisation.reminders.startDate", pattern = DAY),
) + listOf("delayDays", "followUpDays", "maxFollowUps").map {
    ProfileRule("categorisation.reminders.$it", ValueType.INTEGER, required = false, minimum = 0)
} + listOf(
    text("categorisation.reminders.noAnswerLabel", required = false),
    text("categorisation.reminders.commentMarker", required = false, pattern = TextPattern("^<!--[\\s\\S]*-->$", "a hidden comment", "<!-- categorisation-reminder -->")),
    ProfileRule("forecast", ValueType.OBJECT, required = false),
    ProfileRule("forecast.holidayCountry", ValueType.STRING, required = false, pattern = TextPattern("^[A-Z]{2}$", "the two capital letters of a country", "FR")),
    ProfileRule("forecast.extraHolidays", ValueType.STRINGS, required = false, pattern = DAY, minLength = 1, minItems = 0),
    ProfileRule("forecast.throughputWeeks", ValueType.INTEGER, required = false, minimum = 2, maximum = HORIZON_WEEKS),
    ProfileRule("forecast.sampleWeeks", ValueType.INTEGER, required = false, minimum = 2, maximum = HORIZON_WEEKS),
    ProfileRule("backlog", ValueType.OBJECT, required = false),
    ProfileRule("backlog.staleDays", ValueType.INTEGER, required = false, minimum = 2),
    ProfileRule("backlog.listLength", ValueType.INTEGER, required = false, minimum = 1),
    ProfileRule("insights", ValueType.OBJECT, required = false),
    ProfileRule("insights.shown", ValueType.INTEGER, required = false, minimum = 1, maximum = 20),
    ProfileRule("insights.perPage", ValueType.INTEGER, required = false, minimum = 0, maximum = 5),
    ProfileRule("insights.holdsAtLeast", ValueType.INTEGER, required = false, minimum = 2, maximum = 50),
    texts("insights.postponed", required = false),
    ProfileRule("insights.hidden", ValueType.STRINGS, required = false, minLength = 1, minItems = 0, allowed = InsightKind.entries.map { it.name }),
    ProfileRule("learning", ValueType.OBJECT, required = false),
    ProfileRule("learning.record", ValueType.BOOLEAN, required = false),
    ProfileRule("learning.enabled", ValueType.BOOLEAN, required = false),
    ProfileRule("learning.excluded", ValueType.STRINGS, required = false, minLength = 1, minItems = 0),
    ProfileRule("learning.sources", ValueType.STRINGS, required = false, minLength = 1, minItems = 0, maxItems = 50),
    ProfileRule("learning.comments", ValueType.BOOLEAN, required = false),
    ProfileRule("learning.backupDays", ValueType.INTEGER, required = false, minimum = 0, maximum = 30),
    ProfileRule("learning.backupWeeks", ValueType.INTEGER, required = false, minimum = 0, maximum = 52),
    ProfileRule(
        "learning.unselected", ValueType.STRINGS, required = false,
        pattern = TextPattern("^[^/\\s]+/\\S+$", "the host of a tracker, / and the path of a project", "tracker.example.com/group/project"),
        minLength = 1, minItems = 0, maxItems = 200,
    ),
    ProfileRule("learning.datesReach", ValueType.STRING, required = false, allowed = Reach.entries.map { it.key }),
    ProfileRule("learning.load", ValueType.BOOLEAN, required = false),
    ProfileRule("learning.loadWeeks", ValueType.INTEGER, required = false, minimum = 1, maximum = 12),
    ProfileRule(
        "learning.loadShares", ValueType.STRINGS, required = false,
        pattern = TextPattern("^[^=\\s]+\\s*=\\s*(0\\.[1-9][0-9]*|1(\\.0+)?)$", "a username, = and a share of full time from 0.1 to 1", "ana=0.5"),
        minLength = 1, minItems = 0, maxItems = 200,
    ),
    ProfileRule("weeklyReport", ValueType.OBJECT, required = false),
    ProfileRule("weeklyReport.flagLabel", ValueType.STRING, required = false, minLength = 1),
    ProfileRule("priorities", ValueType.OBJECT, required = false),
    ProfileRule(
        "priorities.stakeholders", ValueType.STRINGS, required = false,
        pattern = TextPattern(
            "^\\s*[A-Za-z0-9_]+\\s*=[^=*]*[^=*\\s][^=*]*(\\*\\s*\\d+(\\.\\d+)?\\s*)?$",
            "an ID of letters, digits or _, =, a name and, for a weight, * and a number", "amy=Amy Lind*2",
        ),
        minLength = 1, minItems = 0,
    ),
    ProfileRule("priorities.owner", ValueType.STRING, required = false, pattern = TextPattern("^[A-Za-z0-9_]+$", "an ID of letters, digits or _", "amy"), minLength = 1),
    ProfileRule("priorities.reimportAfterDays", ValueType.INTEGER, required = false, minimum = 1),
    text("priorities.arbitrateLabel", required = false),
    ProfileRule("priorities.divergenceThreshold", ValueType.INTEGER, required = false, minimum = 1),
    ProfileRule("priorities.steeringBlock", ValueType.OBJECT, required = false),
    text("priorities.steeringBlock.title", required = false),
    text("priorities.steeringBlock.severalRequests", required = false),
    text("priorities.steeringBlock.requestHeading", required = false, pattern = holding("id", "Request #{id}")),
    text("priorities.steeringBlock.field", required = false),
    text("priorities.steeringBlock.value", required = false),
    text("priorities.steeringBlock.request", required = false),
    text("priorities.steeringBlock.subject", required = false),
    text("priorities.steeringBlock.status", required = false),
    text("priorities.steeringBlock.version", required = false),
    text("priorities.steeringBlock.batch", required = false),
    text("priorities.steeringBlock.finalPriority", required = false),
    text("priorities.steeringBlock.modified", required = false),
    text("priorities.steeringBlock.stakeholder", required = false),
    text("priorities.steeringBlock.priority", required = false),
    text("priorities.steeringBlock.comment", required = false),
    text("priorities.steeringBlock.syncLine", required = false),
)

/** Every problem of a profile, one `<key>: <problem>` each; `$` is the whole file. */
class ProfileException(val problems: List<String>) : Exception(problems.joinToString("\n"))

private val decoder = Json { ignoreUnknownKeys = true } // `$schema` and the retired keys only: unknown keys are refused before decoding

/** Validates [text] against [PROFILE_RULES], listing every problem, then decodes it (skeleton R6). */
fun parseProfile(text: String): Profile = decodeProfile(parseJson(text))

internal fun parseJson(text: String): JsonElement = try {
    Json.parseToJsonElement(text)
} catch (e: SerializationException) {
    throw ProfileException(listOf("\$: not valid JSON: ${e.message.orEmpty().lineSequence().first()}"))
}

/** [parseProfile], from the parsed file. */
internal fun decodeProfile(root: JsonElement): Profile {
    val problems = mutableListOf<String>()
    checkObject(root, "", problems)
    if (problems.isNotEmpty()) throw ProfileException(problems)
    val profile = decoder.decodeFromJsonElement(Profile.serializer(), root)
    val shared = profile.categorisation?.criteria().orEmpty().groupBy { it.prefix }.filterValues { it.size > 1 }.keys
    if (shared.isNotEmpty()) throw ProfileException(shared.map { "categorisation.criteria: two criteria share the prefix $it" })
    profile.priorities?.let { problems += stakeholderProblems(it) }
    if (profile.deliveryTracker.provider == GITHUB && !GITHUB_PROJECT.matches(profile.deliveryTracker.project)) problems += "deliveryTracker.project: a GitHub project is written owner/repository"
    if (profile.priorities?.steeringBlock != null && profile.dependencies == null) problems += "priorities.steeringBlock: needs dependencies.steeringMarkers"
    if (profile.learning?.enabled == true && !profile.learning.record) problems += "learning.enabled: needs learning.record"
    if (problems.isNotEmpty()) throw ProfileException(problems)
    val country = profile.forecast.holidayCountry
    if (country != null && !PublicHolidays.isSupported(country)) throw ProfileException(listOf("forecast.holidayCountry: no holiday calendar for $country"))
    val tracker = profile.deliveryTracker
    val requests = profile.requestTracker?.let { it.copy(apiUrl = it.apiUrl.removeSuffix("/")) }
    return profile.copy(
        deliveryTracker = tracker.copy(apiUrl = tracker.apiUrl.removeSuffix("/"), access = if (tracker.provider == GITHUB) Access.READ else Access.WRITE),
        dependencies = profile.dependencies?.let {
            it.copy(
                workItemAddress = it.workItemAddress.takeIf { address -> address != EXAMPLE_WORK_ITEM },
                requestAddress = if (requests != null && it.requestAddress == EXAMPLE_REQUEST) it.requestAddress.replace(EXAMPLE_REQUESTS, requests.apiUrl) else it.requestAddress,
            )
        },
        requestTracker = requests,
        retired = RETIRED_KEYS.filter { (root as JsonObject).at(it) != null },
    )
}

/** What this object holds at [key], a dotted path, or `null`. */
fun JsonObject.at(key: String): JsonElement? = key.split('.').fold<String, JsonElement?>(this) { node, part -> (node as? JsonObject)?.get(part) }

/** What the rule table cannot say of the stakeholders (collaborative-priorities R1). */
private fun stakeholderProblems(priorities: PrioritySettings): List<String> {
    val ids = priorities.stakeholders.map { it.substringBefore('=').trim() }
    val known = ids.ifEmpty { DEFAULT_STAKEHOLDERS.map { it.id } }
    return ids.mapIndexedNotNull { index, id -> "priorities.stakeholders[$index]: an ID may not end with $WEIGHT_SUFFIX".takeIf { id.endsWith(WEIGHT_SUFFIX) } } +
        ids.groupBy { it }.filterValues { it.size > 1 }.keys.map { "priorities.stakeholders: two stakeholders share the ID $it" } +
        listOfNotNull(priorities.owner?.takeIf { it !in known }?.let { "priorities.owner: no stakeholder has the ID $it" })
}

/** Checks [element], the object at [path], against the [table] of its keys: every problem goes to [problems]. */
internal fun checkObject(element: JsonElement, path: String, problems: MutableList<String>, table: List<ProfileRule> = PROFILE_RULES) {
    if (element !is JsonObject) {
        problems += "${path.ifEmpty { "$" }}: expected an object"
        return
    }
    val rules = table.filter { it.key.substringBeforeLast('.', "") == path }
    for (key in element.keys) {
        val full = if (path.isEmpty()) key else "$path.$key"
        if (full !in RETIRED_KEYS && rules.none { it.key == full }) problems += "$full: unknown key"
    }
    for (rule in rules) {
        val value = element[rule.key.substringAfterLast('.')]
        when {
            value == null -> if (rule.required) problems += "${rule.key}: required key missing"
            rule.type == ValueType.OBJECT -> checkObject(value, rule.key, problems, table)
            rule.type == ValueType.BOOLEAN ->
                if ((value as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull == null) problems += "${rule.key}: expected true or false"
            rule.type == ValueType.INTEGER -> {
                val number = (value as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
                if (number == null || number < (rule.minimum ?: Int.MIN_VALUE) || number > (rule.maximum ?: Int.MAX_VALUE)) {
                    problems += "${rule.key}: expected a whole number" + when {
                        rule.minimum != null && rule.maximum != null -> " from ${rule.minimum} to ${rule.maximum}"
                        rule.minimum != null -> " of ${rule.minimum} or more"
                        rule.maximum != null -> " of ${rule.maximum} or less"
                        else -> ""
                    }
                }
            }
            rule.type == ValueType.STRINGS -> checkStrings(rule, value, problems)
            value !is JsonPrimitive || !value.isString -> problems += "${rule.key}: expected a string"
            else -> checkString(rule, rule.key, value.content, problems)
        }
    }
}

private fun checkStrings(rule: ProfileRule, value: JsonElement, problems: MutableList<String>) {
    val items = (value as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content }
    if (items == null || null in items) {
        problems += "${rule.key}: expected a list of strings"
        return
    }
    val min = rule.minItems ?: 0
    if (items.size < min || items.size > (rule.maxItems ?: Int.MAX_VALUE)) {
        problems += "${rule.key}: must hold " + if (rule.maxItems == null) "at least $min item(s)" else "from $min to ${rule.maxItems} items"
    }
    items.forEachIndexed { index, item -> checkString(rule, "${rule.key}[$index]", item!!, problems) }
}

private fun checkString(rule: ProfileRule, key: String, value: String, problems: MutableList<String>) {
    val min = rule.minLength ?: 0
    if (rule.maxLength == null && value.length < min) problems += "$key: must have at least $min character(s)"
    if (rule.maxLength != null && value.length !in min..rule.maxLength) problems += "$key: must be from $min to ${rule.maxLength} characters"
    if (rule.pattern != null && !Regex(rule.pattern.regex).matches(value)) problems += "$key: expected ${rule.pattern.words}, as ${rule.pattern.example}"
    if (rule.allowed != null && value !in rule.allowed) problems += "$key: must be one of: ${rule.allowed.joinToString()}"
}
