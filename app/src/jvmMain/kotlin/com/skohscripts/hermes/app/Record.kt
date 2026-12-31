package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.HeldTracker
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.RecentComments
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.backlog.Hierarchy
import com.skohscripts.hermes.core.backlog.projectHierarchy
import com.skohscripts.hermes.core.forecast.FORECAST_SEED
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.learning.ADDITIONS
import com.skohscripts.hermes.core.learning.BaseProject
import com.skohscripts.hermes.core.learning.CLOSING
import com.skohscripts.hermes.core.learning.NOT_BEFORE
import com.skohscripts.hermes.core.learning.NotBeforeTrial
import com.skohscripts.hermes.core.learning.CriterionTrial
import com.skohscripts.hermes.core.learning.DatedLink
import com.skohscripts.hermes.core.learning.EventKind
import com.skohscripts.hermes.core.learning.FEWEST_CASES
import com.skohscripts.hermes.core.learning.LEAVING
import com.skohscripts.hermes.core.learning.LearnedCriterion
import com.skohscripts.hermes.core.learning.Made
import com.skohscripts.hermes.core.learning.Measure
import com.skohscripts.hermes.core.learning.MentionKind
import com.skohscripts.hermes.core.learning.OwnWriting
import com.skohscripts.hermes.core.learning.Past
import com.skohscripts.hermes.core.learning.PastRelease
import com.skohscripts.hermes.core.learning.REPLAYED_KINDS
import com.skohscripts.hermes.core.learning.Reading
import com.skohscripts.hermes.core.learning.RecordedEvent
import com.skohscripts.hermes.core.learning.RecordedItem
import com.skohscripts.hermes.core.learning.SUGGESTIONS
import com.skohscripts.hermes.core.learning.Selection
import com.skohscripts.hermes.core.learning.StayTrial
import com.skohscripts.hermes.core.learning.Stays
import com.skohscripts.hermes.core.learning.Suggestion
import com.skohscripts.hermes.core.learning.SuggestionTrials
import com.skohscripts.hermes.core.learning.TEXTS
import com.skohscripts.hermes.core.learning.TextTrials
import com.skohscripts.hermes.core.learning.Timeline
import com.skohscripts.hermes.core.learning.TrainedTexts
import com.skohscripts.hermes.core.learning.Trial
import com.skohscripts.hermes.core.learning.additionsTrial
import com.skohscripts.hermes.core.learning.closingTrial
import com.skohscripts.hermes.core.learning.notBeforeTrials
import com.skohscripts.hermes.core.learning.contributions
import com.skohscripts.hermes.core.learning.copiesToKeep
import com.skohscripts.hermes.core.learning.copyIsDue
import com.skohscripts.hermes.core.learning.forecastsOf
import com.skohscripts.hermes.core.learning.latest
import com.skohscripts.hermes.core.learning.leavingTrial
import com.skohscripts.hermes.core.learning.mentionRules
import com.skohscripts.hermes.core.learning.pastReleases
import com.skohscripts.hermes.core.learning.recording
import com.skohscripts.hermes.core.learning.selection
import com.skohscripts.hermes.core.learning.stays
import com.skohscripts.hermes.core.learning.suggestions
import com.skohscripts.hermes.core.learning.textsDue
import com.skohscripts.hermes.core.learning.toRead
import com.skohscripts.hermes.core.learning.trainTexts
import com.skohscripts.hermes.core.learning.trackerHistory
import com.skohscripts.hermes.core.product.FarReader
import com.skohscripts.hermes.core.product.PartKind
import com.skohscripts.hermes.core.product.PastPart
import com.skohscripts.hermes.core.product.ReleaseCount
import com.skohscripts.hermes.core.product.pastRelease
import com.skohscripts.hermes.core.product.pastTitle
import com.skohscripts.hermes.core.product.productPast
import com.skohscripts.hermes.core.profile.ForecastSettings
import com.skohscripts.hermes.core.profile.LearningSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.BaseContent
import com.skohscripts.hermes.storage.BaseCopy
import com.skohscripts.hermes.storage.BaseCounts
import com.skohscripts.hermes.storage.CopyKeys
import com.skohscripts.hermes.storage.InstallationKey
import com.skohscripts.hermes.storage.KeptTexts
import com.skohscripts.hermes.storage.KeyUse
import com.skohscripts.hermes.storage.LearningCopies
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.NewerStoreException
import com.skohscripts.hermes.storage.NotUpgradedException
import com.skohscripts.hermes.storage.Prediction
import com.skohscripts.hermes.storage.ProjectCounts
import com.skohscripts.hermes.storage.RecordCounts
import com.skohscripts.hermes.storage.SavedBase
import com.skohscripts.hermes.storage.SavedForm
import com.skohscripts.hermes.storage.Sealed
import com.skohscripts.hermes.storage.StoreFiles
import com.skohscripts.hermes.storage.TrainingRun
import com.skohscripts.hermes.storage.notInClear
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** The file of the learning base in the data directory, apart from the cache (machine-learning R41). */
internal const val LEARNING_FILE = StoreFiles.LEARNING

/** The directory of the automatic copies of the learning base, in the data directory (machine-learning R42). */
internal const val COPIES_DIRECTORY = StoreFiles.COPIES

/** The work items whose history is read from the tracker after each refresh, at most (machine-learning R57). */
internal const val FIRST_READING_LIMIT = 500

/** The work items whose comments are read from the base in one turn. */
private const val COMMENTS_AT_ONCE = 500

/**
 * What a first reading did (machine-learning R57): the work items whose history it [read], and what the tracker
 * [refused], which stopped it until the next refresh.
 */
internal data class FirstReading(val read: Int, val refused: String? = null)

/**
 * The label and milestone events of a work item, as the tracker gives them (providers R8), and the instant just
 * before it was asked for them, [askedAt], on the clock of the record ([Record.now]).
 */
internal data class ItemEvents(
    val number: Long, val milestoneEvents: List<HistoryEvent>, val labelEvents: List<HistoryEvent>, val askedAt: Instant,
    /** Those that came with the events (providers R55), `null` when they are still to ask for. */
    val comments: List<HumanComment>? = null,
)

/** What the base holds, for the learning page (machine-learning R35): in all, project by project, and what a copy of it would hold. */
internal class BaseState(val counts: BaseCounts, val projects: List<ProjectCounts>, val content: BaseContent)

/**
 * The connectors of the learning sources (machine-learning R7), from what gives the connector of a project of the
 * tracker: each refuses every write before anything is sent, whatever the dry run says.
 */
internal fun sourceConnector(connect: (String) -> DeliveryTracker): (String) -> DeliveryTracker = { source -> HeldTracker(connect(source)) { true } }

/** What a refresh read of the comments of the project, for the learning base (machine-learning R39). */
internal sealed interface CommentsRead {
    /** The comments people wrote among the last notes of each work item. */
    class Read(val recent: Map<Long, RecentComments>) : CommentsRead

    /** The tracker has no comments. */
    data object None : CommentsRead

    /** The tracker refused them, with what it said. */
    class Refused(val why: String) : CommentsRead

    /** The refresh did not ask: the base does not read them. */
    data object NotAsked : CommentsRead
}

/** The base being restored, in the data directory until it replaces the base or is given up (machine-learning R44). */
internal const val RESTORING_FILE = StoreFiles.LEARNING + ".restoring"

/** The file given to restore, kept in the data directory while its passphrase is asked (encryption R13). */
internal const val GIVEN_FILE = "learning-restore.given"

/** A file given to restore is not read beyond this size. */
internal const val GIVEN_LIMIT = 1L shl 30

/** Where a base to restore comes from (machine-learning R44): an automatic copy, by what names it ([BaseCopy.id]), or a file given, by its name. */
internal sealed interface RestoreSource {
    data class Copy(val id: String) : RestoreSource

    data class File(val name: String) : RestoreSource
}

/**
 * A restore that waits (machine-learning R44): for the passphrase of the file given while [content] is `null`
 * (encryption R13), then for its confirmation, with what the base to restore holds.
 */
internal class WaitingRestore(val from: RestoreSource, val content: BaseContent?)

/** What became of the base that a restore replaced (machine-learning R44). */
internal sealed interface Replaced {
    /** Kept as the automatic copy that [id] names. */
    data class Kept(val id: String) : Replaced

    /** It held nothing, and was not kept. */
    data object Empty : Replaced

    /** The profile keeps no automatic copy, and it was not kept. */
    data object NotKept : Replaced
}

/** What a restore did: where the base came [from], what it [content] holds, and what became of the base [replaced]. */
internal class Restored(val from: RestoreSource, val content: BaseContent, val replaced: Replaced)

/** A file given to restore that holds more than [GIVEN_LIMIT]. */
internal class GivenTooLargeException : java.io.IOException("the file is too large")

/** Deletes what a restore that did not end left in the data [directory]: the base being restored and the file given. */
internal fun deleteRestoreLeftovers(directory: Path) {
    SavedBase.deleteStore(directory.resolve(RESTORING_FILE))
    Files.deleteIfExists(directory.resolve(GIVEN_FILE))
}

/** What starts a training (machine-learning R62), as the base keeps it. */
private const val REFRESHED = "refresh"
private const val SWITCHED_ON = "switch"
private const val RESTORED = "restore"
internal const val STARTED = "start"

/**
 * What the replay of the past of the releases gave (machine-learning R64): their [past], and the projects of the base whose history [waits] to be read in part;
 * [ofProduct] adds the delivered product releases, for the dates of a product release alone (product R35), and [names] are those of the trackers of the product.
 * The past releases of those kept [apart] are not among them (product R37); [read] are the projects that the base held.
 */
internal class Replayed(
    val past: Past, val waits: Set<BaseProject>, val names: Map<BaseProject, String> = emptyMap(), val apart: Set<BaseProject> = emptySet(), val read: Set<BaseProject> = emptySet(), ofProduct: () -> Past = { past },
) {
    // Judged when a page of the product first asks: a product of one tracker never does.
    val ofProduct: Past by lazy(ofProduct)
}

/** The [releases] that a project of the base gave, or a product release with its [milestones], replayed [from] the content that this hash names. */
private class ReplayedProject(val from: Int, val releases: List<PastRelease>, val milestones: Set<Pair<BaseProject, String>> = emptySet())

/**
 * What the records of a product share, one for each tracker (product R8): the base, the turn of its writes, its copies, its
 * restore and the replay of its past, which reads the start dates of the releases in the [milestones] of the cache, and the
 * [selection] of the projects that teach the others (R67), that of the profile until one is saved, and whether learning is on
 * ([learns], R1), as the profile says until it is turned on or off.
 */
private class SharedBase(
    opened: LearningStore, val copies: LearningCopies, @Volatile var selection: Selection, @Volatile var learns: Boolean, val milestones: (apiUrl: String, project: String) -> List<Milestone>,
) {
    // Replaced by a restore, in its turn (machine-learning R44).
    @Volatile
    var base: LearningStore = opened

    // Two pages may refresh at once, and the first reading writes beside them: each write reads the base's copies
    // before it writes, so they take turns.
    val turn = Mutex()
    val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    var copying: Job? = null

    @Volatile
    var copyFailure: String? = null

    // Whether the last refresh could not be recorded: its reason is said, and a copy would only say it again.
    @Volatile
    var failing = false

    /** The profile that each project of the base is followed or read for: its near-final states and its windows are those of the pages. */
    val profiles = ConcurrentHashMap<BaseProject, Profile>()

    /** The followed projects, each with a training of its own, and what the last one of the run gave each (machine-learning R18). */
    val learners: MutableSet<BaseProject> = ConcurrentHashMap.newKeySet()

    /** Those read page after page: the past of their closed work items is never read, so nothing says that it is awaited, and nobody sorts their work items here (storage R38). */
    val paged: MutableSet<BaseProject> = ConcurrentHashMap.newKeySet()

    /** Says of each followed project whether its history is still to be read to its end for the first time (product R37). */
    val unread = ConcurrentHashMap<BaseProject, () -> Boolean>()

    /** Has the base take what it misses of the history of a project from the events that HERMES keeps, before each replay (machine-learning R57). */
    val missed = ConcurrentHashMap<BaseProject, suspend () -> Unit>()
    val trained = ConcurrentHashMap<BaseProject, Trained>()
    val leaving = ConcurrentHashMap<BaseProject, LearnedStays>()
    val closing = ConcurrentHashMap<BaseProject, LearnedStays>()
    val words = ConcurrentHashMap<BaseProject, LearnedWords>()
    val suggested = ConcurrentHashMap<BaseProject, LearnedValues>()

    /** What the base holds of each followed project over time (machine-learning R50), as last read. */
    val timelines = ConcurrentHashMap<BaseProject, Timeline>()

    /** Nothing that a training gave serves any more, once the base is another one. */
    fun untrain() = listOf(trained, leaving, closing, words, suggested).forEach { it.clear() }

    /** The last training of the suggestions, apart from the replay that starts it: it reads every text, and nothing waits for it (machine-learning R18). */
    @Volatile
    var suggesting: Job? = null

    /** The one thread of these trainings, of the lowest priority, which Java does not apply on Linux (machine-learning R60): it is born with the first of them, and ends when nothing came for a minute. */
    val aside = ThreadPoolExecutor(1, 1, 1, TimeUnit.MINUTES, LinkedBlockingQueue()) { Thread(it, "learning").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }.apply { allowCoreThreadTimeOut(true) }.asCoroutineDispatcher()

    /** What the last replay gave, `null` until the first one of the run ends, and the one that runs. */
    @Volatile
    var past: Replayed? = null
    var replaying: Job? = null

    /** What was read before the last selection saved, `null` when none was saved during the run (machine-learning R67). */
    @Volatile
    var former: Reading? = null

    // Read and written by the replay alone, one at a time.
    var replays = emptyMap<BaseProject, ReplayedProject>()

    @Volatile
    var productReplays = emptyMap<Long, ReplayedProject>()

    /** Gives what each product release that is not set aside counts now (product R35); set once the trackers are known. */
    @Volatile
    var products: () -> List<ReleaseCount> = { emptyList() }

    /** What a replay gave, [past] and the product releases, as the selection has them read now (machine-learning R67). */
    fun replayed(past: List<PastRelease>, waits: Set<BaseProject>, unread: Set<BaseProject>, apart: Set<BaseProject>): Replayed {
        val own = learners.toSet()
        val products = productReplays.values.filter { it.releases.isNotEmpty() }
        val read = Past(past, selection, own, unread)
        return Replayed(read, waits, own.associateWith { profiles.getValue(it).deliveryTracker.name.ifEmpty { it.project } }, apart, replays.keys) {
            productPast(past, products.flatMap { it.releases }, products.flatMap { it.milestones }.toSet(), own, read.reading)
        }
    }

    /**
     * Whether the forecasts of [one] know more of it than what was [replayed]: once its work items came for the first time, then once its history was read to its end, until the
     * past is replayed with them. They would be corrected by a past that is not theirs yet: one more date, for some seconds (product R37).
     */
    fun isAhead(one: BaseProject, replayed: Replayed) =
        one in replayed.past.reading.unread && (unread[one]?.invoke() != true || one !in replayed.read && milestones(one.tracker, one.project).isNotEmpty())

    // One restore is prepared at a time.
    val restoring = Mutex()

    @Volatile
    var waiting: WaitingRestore? = null

    /** Stops the first readings, the copy and the replay that run. */
    suspend fun stop() = background.coroutineContext.job.children.toList().forEach { it.cancelAndJoin() }
}

/**
 * The record of the learning base (machine-learning R38): what each refresh of the project of [profile] adds to
 * [base], and the automatic copies of the base, in `backups` of the data [directory] (R42). A demo, a profile that
 * turns the record off and a base that did not open have none.
 */
internal class Record private constructor(
    private val shared: SharedBase,
    private val profile: Profile,
    private val directory: Path,
    private val err: (String) -> Unit,
    private val clock: Clock,
    /** The keys of an encrypted installation, which its base opens with and its copies are written with (encryption R12). */
    private val keys: CopyKeys?,
) : AutoCloseable {
    constructor(
        opened: LearningStore, profile: Profile, directory: Path, err: (String) -> Unit, clock: Clock = Clock.systemUTC(), keys: CopyKeys? = null,
        milestones: (apiUrl: String, project: String) -> List<Milestone> = { _, _ -> emptyList() },
    ) : this(SharedBase(opened, LearningCopies(directory.resolve(COPIES_DIRECTORY), keys), profile.learning.selection(), profile.learning?.enabled == true, milestones), profile, directory, err, clock, keys) {
        // What a copy or a file on request left when HERMES stopped: nothing is being written at a start.
        runCatching { copies.tidy() }
    }

    /** The record of another tracker of the product, that of [profile], in the same base (product R8); closing one closes them all. */
    fun of(profile: Profile): Record = Record(shared, profile, directory, err, clock, keys)

    private var base by shared::base
    private val turn get() = shared.turn
    private val background get() = shared.background
    private var reading: Job? = null
    private val copies get() = shared.copies
    private val keeps = profile.learning ?: LearningSettings()

    /** Why the last automatic copy failed, for the learning page; `null` once a copy went well (machine-learning R42). */
    var copyFailure by shared::copyFailure
        private set
    private var failing by shared::failing
    private val delivery = profile.deliveryTracker
    private val excluded = profile.learning?.excluded.orEmpty()
    private val states = profile.dependencies?.workflowStates.orEmpty()
    private val blockedLabel = profile.dependencies?.blockedLabel?.ifEmpty { null }

    /**
     * The learning sources of the profile (machine-learning R7), in its order: other projects of its tracker, read
     * for the base only. The project of the profile and an excluded one are none.
     */
    val sources: List<String> = profile.learning?.sources.orEmpty().distinct().filter { it != delivery.project && it !in excluded }

    /** The project of the profile in the base; `null` when the profile excludes it, as the base then knows nothing of it (machine-learning R8). */
    val project: BaseProject? = BaseProject(delivery.apiUrl, delivery.project).takeUnless { delivery.project in excluded }

    init {
        for (path in sources) shared.profiles.putIfAbsent(BaseProject(delivery.apiUrl, path), profile)
        project?.let {
            shared.profiles[it] = profile
            shared.learners += it
        }
    }

    /** What the last replay of the past of the releases gave (machine-learning R64); `null` until the first one of the run ends, and while the forecasts of the project know more than it does. */
    val past: Replayed? get() = shared.past?.takeUnless { project != null && shared.isAhead(project, it) }

    /** The projects that teach the others, and what was read before the last change of the run, `null` without one (machine-learning R67). */
    val selection: Selection get() = shared.selection
    val former: Reading? get() = shared.former

    /** Has the past read by another [selection] from now on (machine-learning R67): on the releases already replayed, so that no page waits. */
    fun select(selection: Selection) = synchronized(shared) {
        if (selection != shared.selection) {
            shared.former = shared.past?.past?.reading ?: Reading(shared.selection, shared.learners.toSet())
            shared.selection = selection
            shared.past = shared.past?.let { shared.replayed(it.past.releases, it.waits, it.past.reading.unread, it.apart) }
            background.launch { noteAlone() }
        }
    }

    /** Notes since when each tracker of the product learns alone, or that it does no more (product R39). */
    private suspend fun noteAlone() = written {
        val alone = shared.past?.past?.reading?.alone
        if (alone != null) for (one in shared.learners) if (base.holds(one)) base.learnsAlone(one.tracker, one.project, one in alone, today())
    }

    /** The day since when the project learns alone (product R39): today when nothing noted it yet. */
    suspend fun aloneSince(): String = project?.let { own -> turn.withLock { io { base.aloneSince(own.tracker, own.project) } } } ?: today()

    /** Whether learning is on (machine-learning R1), and then what the last training of the run gave the project, `null` before it. */
    val learns: Boolean get() = shared.learns
    val trained: Trained? get() = if (learns) project?.let(shared.trained::get) else null
    val remaining: Pair<LearnedStays?, LearnedStays?>? get() = if (learns) project?.let { shared.leaving[it] to shared.closing[it] } else null

    /** What the last training of the word on the closing gave (machine-learning R71), beside [remaining], whose curve it reads. */
    val words: LearnedWords? get() = if (learns) project?.let(shared.words::get) else null

    /** What the base holds of the project over time (machine-learning R50), with learning on or off; `null` until it was read, and when it has no forecast. */
    val timeline: Timeline? get() = project?.let(shared.timelines::get)

    /** Reads again what moved in a followed project, in the turn of the caller: no page waits for the base. */
    private fun follow(one: BaseProject) {
        base.timeline(one.tracker, one.project)?.let { shared.timelines[one] = it } ?: shared.timelines.remove(one)
    }

    /** What HERMES suggests for what the work items of the project lack (machine-learning R29), `null` without learning or before a training of the run; and the job of the last training. */
    val suggested: LearnedValues? get() = if (learns) project?.let(shared.suggested::get) else null
    val suggesting: Job? get() = shared.suggesting

    /** Notes that a person refused these suggestions, by subject (machine-learning R47): they are not made again. */
    suspend fun refused(suggested: Map<String, Suggestion>) = writing {
        val own = project!!
        val made = base.predictions(own.tracker, own.project, SUGGESTIONS).filter { it.outcome == null }.associateBy { it.subject }
        for ((subject, one) in suggested) base.recordPrediction(own.tracker, own.project, SUGGESTIONS, subject, made[subject]?.day ?: today(), Json.encodeToString(Suggestion.serializer(), one))
        base.settle(own.tracker, own.project, SUGGESTIONS, suggested.map { (subject, one) -> Prediction(subject, made[subject]?.day ?: today(), "", REFUSED) }, today())
        shared.suggested.computeIfPresent(own) { _, learned -> learned.without(suggested.keys) }
    }

    /** Has learning [on] or off from now on (machine-learning R1): the job of the training that starts at once, on the releases already replayed, `null` without one. */
    fun learn(on: Boolean): Job? = synchronized(shared) {
        if (on == shared.learns) return null
        shared.learns = on
        if (on) replay(SWITCHED_ON) else null
    }

    /** Has the pages follow the [settings] that were saved, without a restart (machine-learning R1, R67). */
    fun serve(settings: LearningSettings?) {
        select(settings.selection())
        learn(settings?.enabled == true)
    }

    /** Records in the background what a page [said] today by a learned [use], by subject (machine-learning R19): no page waits for it. */
    fun showed(use: String, said: Map<String, String>) {
        val own = project ?: return
        if (said.isEmpty()) return
        val day = today()
        background.launch { writing { if (base.holds(own)) for ((subject, one) in said) base.recordPrediction(own.tracker, own.project, use, subject, day, one) } }
    }

    /** The trainings of a [use] for the project that the base keeps, the last first (machine-learning R62). */
    suspend fun trainings(use: String): List<TrainingRun> = project?.let { own -> turn.withLock { io { base.trainings(own.tracker, own.project, use) } } }.orEmpty()

    /** Gives the connector of a learning source, which reads and never writes (R7); set once the trackers are known. */
    @Volatile
    var connect: ((String) -> DeliveryTracker)? = null

    /** Takes note that its tracker is read page after page (storage R38); said with [connect]. */
    fun isPaged() {
        project?.let(shared.paged::add)
    }

    /**
     * Has the base take what it misses of the history (machine-learning R57) from the events that HERMES keeps, which [kept] gives for some work items, as they stand
     * at an instant: before each replay, or, where [tracker] has comments to read too, in the first reading, which asks for them.
     */
    fun keepsHistory(tracker: DeliveryTracker, kept: (Set<Long>, Instant) -> List<ItemEvents>) {
        this.kept = kept
        if (!readsOlderComments(tracker)) project?.let { shared.missed[it] = { histories(waiting(it.project, Int.MAX_VALUE).second) } }
    }

    @Volatile
    private var kept: (Set<Long>, Instant) -> List<ItemEvents> = { _, _ -> emptyList() }

    /** The work items of [project] that wait for their history, [limit] at most, and what HERMES keeps of it. */
    private suspend fun waiting(project: String, limit: Int): Pair<List<Long>, List<ItemEvents>> {
        val at = now()
        val waiting = turn.withLock { io { base.waiting(delivery.apiUrl, project, limit) } }
        return waiting to if (project == delivery.project) io { kept(waiting.toSet(), at) } else emptyList()
    }

    /** Has the past of its tracker wait until its history was read to its end once (product R37), as long as [unread] says that it was not; said with [connect]. */
    fun waitsForHistory(unread: () -> Boolean) {
        project?.let { shared.unread[it] = unread }
    }

    /** Takes note that its tracker refuses its history: what the base knows of its past counts from now on (product R37). */
    fun historyRefused() {
        if (project?.let(shared.unread::remove) != null) replay()
    }

    /** Gives what reads the work items of other projects in the texts of the project, or of a learning source (product R18); set with [connect]. */
    @Volatile
    var elsewhere: (source: String?) -> FarReader? = { null }

    /** Gives those of the cached work items that the pages read, and so the forecasts of a release (product R71); set with [connect]. */
    @Volatile
    var counted: (List<WorkItem>) -> List<WorkItem> = { it }

    /** Gives what the product releases count, for all the records of the product (product R35); set with [connect]. */
    var products by shared::products

    /** Why a learning source could not be read during this run, by path, for the learning page (R7, R35). */
    val sourceFailures: MutableMap<String, String> = ConcurrentHashMap()

    private val requestLink = profile.requestLink

    // What a text of a work item names (R40): the work items of the projects the base follows for this profile, its
    // own and its sources, and the requests, when the profile has the settings of the dependencies.
    private fun rules(project: String) =
        mentionRules(project, (sources + delivery.project).toSet() - project, delivery.workItemLink(sources + delivery.project), requestLink.takeIf { profile.dependencies != null })
    private val mentions = rules(delivery.project)

    /** Whether the profile has the comments read into the base, which it has without the key (machine-learning R39). */
    val wantsComments: Boolean = profile.learning?.comments != false

    /** Whether a refresh reads the comments for the base: the profile has them read, and the project is recorded. */
    val readsComments: Boolean get() = wantsComments && delivery.project !in excluded

    /** What the last refresh of this run read of the comments, for the learning page; `null` before the first one. */
    @Volatile
    var commentsRead: CommentsRead? = null
        private set

    private fun today() = LocalDate.now(clock.withZone(ZoneId.systemDefault())).toString()

    /** The instant on the clock of the record: the one to note before asking the tracker for a history. */
    fun now(): Instant = clock.instant()

    /**
     * Records what a refresh read (machine-learning R6): the projects that the profile excludes leave the base (R8),
     * and the [items] of the project, open and closed, enter it as they are, with the parents of the [hierarchy]
     * when the refresh read one, and the mentions of their descriptions (R40). The [comments] people wrote among
     * the last notes of each work item follow (R39); a profile that has none read takes those of the project out
     * of the base. A base that fails stops nothing (R41): the reason goes to the error output.
     */
    suspend fun refreshed(items: List<WorkItem>, hierarchy: Hierarchy?, comments: CommentsRead = CommentsRead.NotAsked): RecordCounts? = turn.withLock {
        withContext(Dispatchers.IO) {
            try {
                // What left the base leaves its file too (R8): the excluded projects, and the sources no longer listed.
                val unlisted = base.sources(delivery.apiUrl, delivery.project).keys - sources.toSet()
                val left = excluded.sumOf { base.removeProject(delivery.apiUrl, it) } + unlisted.sumOf { base.removeSource(delivery.apiUrl, delivery.project, it) }
                if (left > 0) base.compact()
                failing = false
                if (delivery.project in excluded) return@withContext null
                val parents = hierarchy?.takeIf { it.failure == null }?.parents
                val kept = items.map(recording(profile.dependencies, delivery.workItemLink, requestLink, parents.orEmpty(), profile.notDelivered, elsewhere(null)))
                val counts = base.recordRefresh(delivery.apiUrl, delivery.project, kept, today(), now().toString(), parentsRead = parents != null, mentions = mentions)
                if (!wantsComments) {
                    // What left the base leaves its file too, as an excluded project does; the comments of the
                    // learning sources leave with those of the project.
                    if ((sources + delivery.project).sumOf { base.removeComments(delivery.apiUrl, it) } > 0) base.compact()
                } else if (comments is CommentsRead.Read) {
                    base.recordComments(delivery.apiUrl, delivery.project, comments.recent, today(), mentions)
                }
                commentsRead = comments
                counts
            } catch (e: Exception) {
                failing = true
                err("learning base: ${e.message}")
                null
            }
        }
    }

    /**
     * Records the forecast of each open release as the pages would give it now, from the cache of [store] that the
     * refresh just replaced, with its corrected dates (machine-learning R19). The forecast of a day replaces the earlier
     * one of that day; a failure is said and stops nothing (R41). A refresh that could not be recorded records no forecast
     * either: what failed is already said.
     */
    suspend fun forecasts(store: LocalStore) {
        if (failing || delivery.project in excluded) return
        val day = today()
        // Without the first replay of the run, the corrected dates that the day may have already would be lost.
        if (past == null) shared.replaying?.join()
        val historyRead = io { store.historyReadAt(delivery.apiUrl, delivery.project) } != null
        val rows = try {
            val releases = releases(store, day)
            withContext(Dispatchers.Default) {
                val replayed = past
                forecastsOf(releases.rows, day) { row -> if (replayed == null || project == null) null else releases.corrected(row, replayed.past, project) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            err("learning base: ${e.message}")
            return
        }
        writing {
            base.recordForecasts(delivery.apiUrl, delivery.project, rows, historyRead)
            project?.let(::follow)
        }
    }

    /**
     * Records the forecasts of the day again (machine-learning R19) once the replay that runs has ended, as what was read since the refresh
     * may date the past otherwise; none for a project that no refresh read today.
     */
    suspend fun forecastsAgain(store: LocalStore) {
        shared.replaying?.join()
        val read = io { store.refreshedAt(delivery.apiUrl, delivery.project) } ?: return
        if ("${LocalDate.ofInstant(read, ZoneId.systemDefault())}" == today()) forecasts(store)
    }

    /**
     * Starts the replay of the past of the releases in the background (machine-learning R64), once the one that runs has
     * ended, and answers its job: no page waits for it. A failure is said and leaves what the last one gave (R41). With learning on,
     * the trainings follow, which bear the [cause] (R18, R62).
     */
    fun replay(cause: String = REFRESHED): Job = synchronized(shared) {
        val before = shared.replaying
        background.launch {
            before?.join()
            try {
                replayPast(cause)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // What the last refresh failed on is already said.
                if (!failing) err("learning base: the past of the releases was not replayed: ${e.message}")
            }
        }.also { shared.replaying = it }
    }

    /** Replays each project of the base whose content changed since it was last replayed, with the settings of the pages. */
    private suspend fun replayPast(cause: String) {
        for (take in shared.missed.values) take()
        class Held(val project: BaseProject, val waits: Boolean, val items: List<FlowItem>, val events: List<RecordedEvent>, val milestones: List<Milestone>)
        val (held, apart, unread) = turn.withLock {
            io {
                shared.learners.forEach(::follow)
                val held = base.projects().map {
                    Held(BaseProject(it.tracker, it.project), it.waiting > 0, base.flow(it.tracker, it.project), base.events(it.tracker, it.project, REPLAYED_KINDS), shared.milestones(it.tracker, it.project))
                }
                // A tracker teaches what its parts say and no more, also once it is taken out of the profile (product R37); a learning source is there to teach.
                val apart = held.map { it.project }.filterTo(mutableSetOf()) { one ->
                    if (one in shared.learners) base.keepApart(one.tracker, one.project, Part.RELEASES !in shared.profiles.getValue(one).deliveryTracker.parts)
                    (one in shared.learners || !shared.profiles.containsKey(one)) && base.isApart(one.tracker, one.project)
                }
                // One whose releases teach nothing moves no date, read or not, in the base or not yet.
                val teaching = shared.unread.filterKeys { Part.RELEASES in shared.profiles.getValue(it).deliveryTracker.parts }
                Triple(held, apart, teaching.filterValues { it() }.keys.toSet())
            }
        }
        shared.replays = held.associate { one ->
            // A project that no profile follows any more has no near-final state, and the windows of a profile without `forecast`.
            val followed = shared.profiles[one.project]
            val nearFinal = followed?.dependencies?.nearFinalStates.orEmpty()
            val windows = followed?.forecast ?: ForecastSettings()
            val from = listOf(one.items, one.events, one.milestones.map { it.title to it.startDate }, nearFinal, windows.throughputWeeks, windows.sampleWeeks).hashCode()
            // While its history is read, what the first replay found stays: the dates move once, at its end (product R37).
            one.project to (shared.replays[one.project]?.takeIf { it.from == from || one.project in unread } ?: ReplayedProject(
                from,
                if (one.project in apart) emptyList() else buildList {
                    for (release in pastReleases(one.project, one.items, one.events, one.milestones, nearFinal, windows.throughputWeeks, windows.sampleWeeks)) {
                        currentCoroutineContext().ensureActive()
                        add(release)
                    }
                },
            ))
        }
        val past = shared.replays.values.flatMap { it.releases }
        val counts = io { shared.products() }.filter { it.complete && it.items.isNotEmpty() }
        shared.productReplays = counts.mapNotNull { count ->
            val milestones = count.milestones.groupBy { it.source }
            val parents = count.parts.filter { it.part.kind == PartKind.PARENT }.flatMap { part -> part.items.map { it.ref } }.toSet()
            val parts = count.byTracker.map { (source, items) ->
                val one = held.firstOrNull { it.project == BaseProject(source.tracker, source.project) } ?: return@mapNotNull null
                val numbers = items.map { it.item.number }.toSet()
                val starts = milestones[source].orEmpty().associate { it.title to it.release!!.milestone?.startDate }
                Triple(one, starts, numbers to items.filter { it.ref in parents }.map { it.item.number }.toSet())
            }
            val from = parts.map { (one, starts, numbers) -> listOf(shared.replays.getValue(one.project).from, starts, numbers) }.hashCode()
            count.release.id to (shared.productReplays[count.release.id]?.takeIf { it.from == from } ?: run {
                currentCoroutineContext().ensureActive()
                val read = parts.map { (one, starts, numbers) ->
                    val followed = shared.profiles[one.project]
                    PastPart(one.items, one.events, followed?.dependencies?.nearFinalStates.orEmpty(), (followed?.forecast ?: ForecastSettings()).sampleWeeks, starts, numbers.first, numbers.second)
                }
                ReplayedProject(from, listOfNotNull(pastRelease(pastTitle(count.release), read)), parts.flatMap { (one, starts) -> starts.keys.map { one.project to it } }.toSet())
            })
        }.toMap()
        // Under the lock of [select]: a selection saved meanwhile is the one that serves.
        synchronized(shared) {
            shared.past = shared.replayed(past, held.filter { it.waits && it.project !in shared.paged }.map { it.project }.toSet(), unread, apart)
        }
        noteAlone()
        if (shared.learns) for (one in held) if (one.project in shared.learners) {
            val dependencies = shared.profiles[one.project]?.dependencies
            if (one.project !in apart) train(
                one.project, ADDITIONS, cause, Trial.serializer(), { additionsTrial(shared.past!!.past.releases.filter { it.project == one.project }) },
                { outcomes(it, one.items, one.events, one.milestones, dependencies?.nearFinalStates.orEmpty()) },
            ) { trial, said -> shared.trained[one.project] = Trained(today(), trial, worthOf(said)) }
            trainStays(one.project, one.events, one.waits, dependencies?.workflowStates.orEmpty().isNotEmpty(), cause)
        }
        val learning = held.filter { it.project in shared.learners && it.project !in shared.paged && shared.profiles[it.project]?.categorisation != null }
        val before = shared.suggesting
        if (shared.learns && learning.isNotEmpty()) shared.suggesting = background.launch(shared.aside) {
            before?.join()
            for (one in learning) trainSuggestions(one.project, one.items.size, one.waits, cause)
        }
    }

    /**
     * Trains the suggestions of the values that the work items of a [learner], [count] of them, lack (machine-learning R29), unless the last training of the run still
     * serves or nothing that they are read from changed since. While the history of the tracker is half read ([waits]), the day of most labels is not known: the last training serves on.
     */
    private suspend fun trainSuggestions(learner: BaseProject, count: Int, waits: Boolean, cause: String) {
        if (shared.suggested[learner]?.serve(today(), count) == true) return
        val (tracker, path) = learner
        val profile = shared.profiles.getValue(learner)
        val (items, added, said) = turn.withLock { io { Triple(base.items(tracker, path), base.events(tracker, path, listOf(EventKind.LABEL_ADDED)), base.predictions(tracker, path, SUGGESTIONS)) } }
        if (waits && added.any { it.fromTracker }) return
        val from = listOf(items.map { listOf(it.number, it.title, it.description, it.state, it.labels, it.createdAt) }, added, said.filter { it.outcome != null }, profile.categorisation, profile.dependencies).hashCode()
        if (shared.suggested[learner]?.from == from) return
        val context = currentCoroutineContext()
        val alive = { context.ensureActive() }
        val made = said.map { it.made() }
        var learned = emptyList<LearnedCriterion>()
        suspend fun suggest(by: TrainedTexts?) = train(
            learner, SUGGESTIONS, cause, SuggestionTrials.serializer(), { learned = suggestions(items, added, profile, made, by, alive); SuggestionTrials(learned.map { it.trial }) },
            { answered(it, learned) },
        ) { _, now -> shared.suggested[learner] = LearnedValues(from, today(), count, learned, now) }

        val (texts, last) = turn.withLock { io { base.texts(tracker, path) to base.trainings(tracker, path, TEXTS).firstOrNull() } }
        val kept = texts?.let { one -> runCatching { TrainedTexts(one.vectors, Json.decodeFromString(TextTrials.serializer(), one.trials)) }.getOrNull() }
        suggest(kept)
        if (learned.none { it.trial.cases >= FEWEST_CASES } || last?.failure != null && last.at.take(10) == today()) return
        if (kept != null && !textsDue(items.size, kept.trials.read, kotlinx.datetime.LocalDate.parse(texts.day), kotlinx.datetime.LocalDate.parse(today()))) return
        trainTexts(learner, cause, items, added, made, learned.map { it.trial }, alive)?.let { now -> if ((now.trials.criteria + kept?.trials?.criteria.orEmpty()).any { it.wins }) suggest(now) }
    }

    /**
     * Has the project of a [learner] adjust the words of its texts on its own history (machine-learning R60), and keeps what it gave for the trainings of the suggestions to come:
     * the comments are read a few at a time, as every page and every refresh takes its turn at the base between two readings.
     */
    private suspend fun trainTexts(
        learner: BaseProject, cause: String, items: List<RecordedItem>, added: List<RecordedEvent>, made: List<Made>, byWords: List<CriterionTrial>, alive: () -> Unit,
    ): TrainedTexts? {
        val (tracker, path) = learner
        val wrote = OwnWriting(listOf(shared.profiles.getValue(learner)))
        val comments = latest(items).map { it.number }.chunked(COMMENTS_AT_ONCE).flatMap { numbers ->
            turn.withLock { io { base.comments(tracker, path, numbers) } }.mapNotNull { (number, said) -> said.ifEmpty { null }?.let { number to toRead(it, wrote) } }
        }.toMap()
        val links = turn.withLock { io { base.mentions(tracker, path) } }.filter { it.mention.kind == MentionKind.WORK_ITEM && it.mention.project == path }.map { DatedLink(it.number, it.mention.number, it.day.take(10)) }
        var trained: TrainedTexts? = null
        train(
            learner, TEXTS, cause, TextTrials.serializer(),
            { trainTexts(items, added, comments, links, shared.profiles.getValue(learner), made, byWords, alive).also { trained = it }?.trials?.report() }, { emptyList() },
        ) { _, _ -> trained!!.let { base.saveTexts(tracker, path, KeptTexts(today(), it.vectors, Json.encodeToString(TextTrials.serializer(), it.trials))) } }
        return trained
    }

    private fun LearningStore.holds(project: BaseProject): Boolean = projects().any { it.tracker == project.tracker && it.project == project.project }

    /**
     * Trains the time that remains of the work items of a [learner] (machine-learning R20) on its [events]: until they are closed, with the word on it (R71), and with
     * [states] until they leave theirs. While the history of the tracker is half read ([waits]), those that are still in a state are missing: the last
     * training serves on, and none runs before a stay has ended.
     */
    private suspend fun trainStays(learner: BaseProject, events: List<RecordedEvent>, waits: Boolean, states: Boolean, cause: String) {
        val stays = stays(turn.withLock { io { base.flow(learner.tracker, learner.project, refused = true) } }, events)
        val day = kotlinx.datetime.LocalDate.parse(today())
        suspend fun train(use: String, trained: MutableMap<BaseProject, LearnedStays>, replay: (Stays, Long) -> StayTrial) =
            train(learner, use, cause, StayTrial.serializer(), { replay(stays, day.toEpochDays()) }, { whatCame(it, stays, day) }) { trial, said -> trained[learner] = LearnedStays(day, stays, trial, worthOfDays(said)) }
        val halfRead = waits && (events.any { it.fromTracker && it.kind == EventKind.STATE_ENTERED } || stays.states.values.flatten().none { it.end != null })
        if (states && !halfRead) train(LEAVING, shared.leaving, ::leavingTrial)
        train(CLOSING, shared.closing, ::closingTrial)
        train(learner, NOT_BEFORE, cause, ListSerializer(NotBeforeTrial.serializer()), { notBeforeTrials(stays, day.toEpochDays()) }, { whatCame(it, stays, day) }) { trials, said -> shared.words[learner] = LearnedWords(trials, worthOfWords(said)) }
    }

    /**
     * Trains a [use] for a [learner] (machine-learning R11, R18): its [replay] on the past of the project, what became of what the pages
     * said ([came], R19), and the record of the training (R62), of one that fails too. What it gave then [serves], with all that the pages said. A replay that
     * has nothing to judge leaves no record.
     */
    private suspend fun <T : Any> train(learner: BaseProject, use: String, cause: String, report: KSerializer<T>, replay: () -> T?, came: (List<Prediction>) -> List<Prediction>, serves: (T, List<Prediction>) -> Unit) {
        val at = now()
        fun run(report: String?, failure: String? = null) = TrainingRun("$at", Duration.between(at, now()).toMillis(), cause, FORECAST_SEED.toLong(), report, failure)
        val (tracker, path) = learner
        try {
            val trial = replay() ?: return
            val over = came(turn.withLock { io { base.predictions(tracker, path, use) } })
            turn.withLock {
                io {
                    // What was forgotten meanwhile stays so (R8), here and on a failure.
                    if (!base.holds(learner)) return@io
                    base.settle(tracker, path, use, over, today())
                    base.recordTraining(tracker, path, use, run(Json.encodeToString(report, trial)))
                    serves(trial, base.predictions(tracker, path, use))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val failure = e.message ?: e::class.java.simpleName
            err("learning base: the training failed: $failure")
            writing { if (base.holds(learner)) base.recordTraining(tracker, path, use, run(null, failure)) }
        }
    }

    private var measure: Job? = null

    /** Whether what each project brings is being measured (machine-learning R68), and why the last measure of the run failed, `null` when it did not. */
    val measuring: Boolean get() = measure?.isActive == true

    @Volatile
    var measureFailure: String? = null
        private set

    /** Measures in the background what each project brings to the dates of the project (machine-learning R68), unless a measure runs, and answers its job. */
    fun measure(): Job = synchronized(this) {
        measure?.takeIf { it.isActive } ?: background.launch {
            val own = project ?: return@launch
            val past = past?.past ?: return@launch
            try {
                val found = contributions(past, own).onEach { ensureActive() }.toList()
                val text = Json.encodeToString(Measure.serializer(), Measure(today(), past.selection.unselected.sorted(), past.selection.dates, found))
                turn.withLock { io { base.saveMeasure(own.tracker, own.project, text) } }
                measureFailure = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                measureFailure = e.message ?: e::class.java.simpleName
                err("learning base: what each project brings was not measured: $measureFailure")
            }
        }.also { measure = it }
    }

    /** What the last measure gave for the project (machine-learning R68); `null` before the first one, or when a restored base holds one that this version cannot read. */
    suspend fun measured(): Measure? = project?.let { own -> turn.withLock { io { base.measure(own.tracker, own.project) } } }?.let { runCatching { Json.decodeFromString(Measure.serializer(), it) }.getOrNull() }

    /** The projects that the base holds, and those of them that entered since the selection was last saved (machine-learning R67). */
    suspend fun projects(): Pair<List<BaseProject>, Set<BaseProject>> = turn.withLock {
        io {
            val held = base.projects().map { BaseProject(it.tracker, it.project) }
            val seen = base.seen(delivery.apiUrl, delivery.project)
            held to if (seen.isEmpty()) emptySet() else held.toSet() - seen
        }
    }

    /** Notes that the selection was saved among the projects that the base holds now (machine-learning R67). */
    suspend fun selectionSaved() = writing { base.markSeen(delivery.apiUrl, delivery.project, today()) }

    /** The releases of the project on [day] as the pages give them, from the cache of [store] (machine-learning R19, R67). */
    suspend fun releases(store: LocalStore, day: String): Releases {
        val (items, milestones) = withContext(Dispatchers.IO) { counted(store.workItems(delivery.apiUrl, delivery.project)) to store.milestones(delivery.apiUrl, delivery.project) }
        val (durations, historyReadAt) = withContext(Dispatchers.IO) { store.stateDurations(delivery.apiUrl, delivery.project) to store.historyReadAt(delivery.apiUrl, delivery.project) }
        return withContext(Dispatchers.Default) { releases(profile, items, milestones, kotlinx.datetime.LocalDate.parse(day), durations, historyRead = historyReadAt != null) }
    }

    /**
     * Records what the history of the tracker gives for work items (machine-learning R6): each event with its real
     * day, in place of those a refresh dated, up to the last refresh that listed the work item. A work item that
     * the base does not hold is passed over, and so is one that a refresh listed after the tracker was asked: the
     * history read may lack what that refresh recorded, so the work item waits for another reading. Answers those passed over. A base that
     * fails stops nothing (R41).
     */
    suspend fun histories(read: List<ItemEvents>, project: String = delivery.project): List<ItemEvents> = buildList {
        writing {
            base.together {
                for (item in read) {
                    val recorded = base.recordHistory(delivery.apiUrl, project, item.number, today()) { seenAt ->
                        if (Instant.parse(seenAt) > item.askedAt) null else trackerHistory(item.number, item.milestoneEvents, item.labelEvents, states, blockedLabel, seenAt)
                    }
                    if (!recorded) add(item)
                }
            }
        }
    }

    /** Records at once these histories, that the base passed over during a reading that ends (R57) or that HERMES had already, and says how many it still cannot take: what HERMES keeps serves later. */
    suspend fun recordMissed(missed: List<ItemEvents>) {
        val late = record(missed, delivery.project).size
        if (late > 0) err("learning base: the history read of $late work item(s) is kept until a refresh has recorded them")
    }

    /** Runs [write] on the base in its turn, off the caller's thread, unless the project is excluded; a failure is said and stops nothing. */
    private suspend fun writing(write: () -> Unit) {
        if (delivery.project !in excluded) written(write)
    }

    /** Runs [write], which may be about every project of the base, as [writing] does. */
    private suspend fun written(write: () -> Unit) {
        turn.withLock {
            withContext(Dispatchers.IO) {
                try {
                    write()
                } catch (e: Exception) {
                    err("learning base: ${e.message}")
                }
            }
        }
    }

    /**
     * The first reading (machine-learning R57): reads from [tracker], by reads only, the history of the work items
     * that wait for it, [limit] at most, the closed ones first, and records each as it is read. What the tracker
     * refuses stops the reading until the next refresh, and is said on the error output; so does, without a word, what the reading leaves of
     * the limit of the tracker to the other tools (storage R32). A work item that the tracker no longer has stops waiting, with the events it had.
     * A tracker without history is not asked.
     */
    suspend fun readWaiting(tracker: DeliveryTracker, limit: Int = FIRST_READING_LIMIT): FirstReading = readWaiting(tracker, delivery.project, limit)

    /** The first reading of [project], the one of the profile or one of its sources, whose connector is [tracker]. */
    private suspend fun readWaiting(tracker: DeliveryTracker, project: String, limit: Int): FirstReading {
        if (Capability.HISTORY !in tracker.capabilities || delivery.project in excluded || limit <= 0) return FirstReading(0)
        val (waiting, kept) = try {
            waiting(project, limit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            err("learning base: ${e.message}")
            return FirstReading(0)
        }
        var held = kept.associateBy { it.number }
        var read = 0
        for (number in waiting) {
            if (tracker.sparedUntil(now()) != null) break
            try {
                val asked = now()
                val passed = recordHistory(tracker, held[number] ?: ItemEvents(number, tracker.milestoneEvents(number), tracker.labelEvents(number), asked), project)
                if (passed != null && number in held) {
                    // A refresh was recorded since HERMES looked at what it keeps: it looks again, and the comments are not asked for twice.
                    held = waiting(project, limit).second.associateBy { it.number }
                    held[number]?.let { record(it.copy(comments = passed.comments), project) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if ((e as? TrackerException)?.reason !is TrackerError.WorkItemNotFound) {
                    val where = if (project == delivery.project) "" else " of the source $project"
                    err("learning base: the reading of the history$where stopped at work item #$number: ${e.message}")
                    return FirstReading(read, e.message)
                }
                writing { base.skipHistory(delivery.apiUrl, project, number, today()) }
            }
            read++
        }
        return FirstReading(read)
    }

    /**
     * Records the [history] of a work item of [project] with its older comments (machine-learning R39), which come with it, by the
     * request that reads a work item with its comments. Answers both when the base passed the work item over, `null` once they are recorded.
     */
    suspend fun recordHistory(tracker: DeliveryTracker, history: ItemEvents, project: String = delivery.project): ItemEvents? =
        // Asked before the history is recorded: a refusal leaves the work item waiting for both.
        record(history.copy(comments = if (readsOlderComments(tracker)) history.comments ?: olderComments(tracker, history.number) else null), project)

    private fun readsOlderComments(tracker: DeliveryTracker) = readsComments && Capability.COMMENTS in tracker.capabilities && Capability.HIERARCHY in tracker.capabilities

    private suspend fun record(history: ItemEvents, project: String): ItemEvents? = record(listOf(history), project).firstOrNull()

    /** Records these histories with their comments, and answers those that the base passed over. */
    private suspend fun record(read: List<ItemEvents>, project: String): List<ItemEvents> {
        val passed = histories(read, project)
        val named = if (project == delivery.project) mentions else rules(project)
        val commented = read.filter { it.comments != null }
        if (commented.isNotEmpty()) writing { base.together { for (one in commented) base.recordOlderComments(delivery.apiUrl, project, one.number, one.comments!!, today(), named) } }
        return passed
    }

    /**
     * Reads the learning sources of the profile (machine-learning R7), in its order and by reads only: the work
     * items of each source that was not read today, with their parents and their recent comments when the tracker
     * gives them, then the history of those that wait (R57), [limit] work items at most for all the sources. A
     * source that the tracker refuses is skipped, said on the error output and kept for the learning page; the
     * others are read. The sources whose work items were read.
     */
    suspend fun readSources(limit: Int = FIRST_READING_LIMIT): Int {
        val connect = connect ?: return 0
        if (sources.isEmpty() || delivery.project in excluded || failing) return 0
        val day = today()
        val readOn = try {
            turn.withLock { io { base.sources(delivery.apiUrl, delivery.project) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            err("learning base: ${e.message}")
            return 0
        }
        var left = limit
        var read = 0
        for (source in sources) {
            val tracker = connect(source)
            try {
                if (readOn[source] != day) {
                    readSource(tracker, source, day)
                    read++
                }
                sourceFailures.remove(source)
            } catch (e: CancellationException) {
                throw e
            } catch (e: TrackerException) {
                sourceFailures[source] = e.message.orEmpty()
                err("learning base: the source $source could not be read: ${e.message}")
                continue
            }
            val history = readWaiting(tracker, source, left)
            left -= history.read
            history.refused?.let { sourceFailures[source] = it }
        }
        return read
    }

    /** Reads the work items of a learning source from its connector and records them (machine-learning R7). */
    private suspend fun readSource(tracker: DeliveryTracker, source: String, day: String) {
        val items = tracker.workItems()
        // What the tracker refuses beside the work items stops nothing: the parents and the comments stay as they are.
        suspend fun <T> beside(what: String, read: suspend () -> T): T? = try {
            read()
        } catch (e: TrackerException) {
            err("learning base: the $what of the source $source could not be read: ${e.message}")
            null
        }
        val parents = if (Capability.HIERARCHY in tracker.capabilities) beside("hierarchy") { projectHierarchy(items.map { it.number }.toSet(), tracker.hierarchy(), emptyMap()).parents } else null
        val comments = if (wantsComments && Capability.COMMENTS in tracker.capabilities) beside("comments") { tracker.recentComments() } else null
        val named = rules(source)
        writing {
            val kept = items.map(recording(profile.dependencies, delivery.workItemLink, requestLink, parents.orEmpty(), profile.notDelivered, elsewhere(source)))
            base.recordRefresh(delivery.apiUrl, source, kept, day, now().toString(), parentsRead = parents != null, mentions = named, followed = false)
            if (comments != null) base.recordComments(delivery.apiUrl, source, comments, day, named)
            base.markSource(delivery.apiUrl, delivery.project, source, day)
        }
    }

    /** The day each learning source of the profile was last read, by path, for the learning page (machine-learning R35). */
    suspend fun sourcesRead(): Map<String, String> = turn.withLock { io { base.sources(delivery.apiUrl, delivery.project) } }

    /**
     * The comments people wrote on a work item, as the tracker gives them with the work item (providers R28). A work
     * item with more children than that request reads gives none: its history is recorded without them.
     */
    private suspend fun olderComments(tracker: DeliveryTracker, number: Long): List<HumanComment>? = try {
        tracker.family(number).parent.comments
    } catch (e: TrackerException) {
        if (e.reason is TrackerError.TooMany) null else throw e
    }

    /**
     * Starts the first reading in the background, unless one is running, and answers its job: no page waits for it
     * (machine-learning R57). The learning sources follow (R7), within what the reading of the project left of
     * its limit. Until the whole history of the project was read once, which [store] knows, that reading gives the
     * base the same events (storage R30), and this one asks for the sources only, as it does for a project read page after page (storage R38). The past of the releases is then
     * replayed with what was read (R64), and the forecasts of the day follow it (R19).
     */
    fun catchUp(tracker: DeliveryTracker, store: LocalStore): Job = synchronized(this) {
        reading?.takeIf { it.isActive } ?: background.launch {
            // Of a project read page after page, only the history of the open work items is read, with that of the project (storage R38).
            val waits = tracker.pages == null && io { store.historyReadAt(delivery.apiUrl, delivery.project) } != null
            readSources(FIRST_READING_LIMIT - if (waits) readWaiting(tracker).read else 0)
            replay()
            forecastsAgain(store)
        }.also { reading = it }
    }

    /**
     * The automatic copy of the day (machine-learning R42): written when the day has none, the profile would keep
     * it and the base changed since its last copy; the base is read between two writes, and compressed and checked
     * beside them. The copies that the profile does not keep are then deleted, unless a base set aside waits
     * (R43). A copy that fails is said, leaves no
     * file and deletes no other; the record goes on (R41). A base whose last refresh could not be recorded is not
     * copied, and no copy is deleted: what failed is already said.
     */
    suspend fun copyOfTheDay(): BaseCopy? {
        if (failing) return null
        val day = today()
        return try {
            var written: BaseCopy? = null
            if (copyIsDue(io { copies.list() }.map { it.day }, day, keeps.backupDays, keeps.backupWeeks)) {
                val snapshot = turn.withLock { io { if (base.changedSinceCopy()) base.snapshot(copies.snapshotFile(day)) else null } }
                if (snapshot != null) {
                    // A copy stopped before it is written leaves no snapshot behind.
                    written = try {
                        io { copies.write(day, snapshot) }
                    } catch (e: CancellationException) {
                        Files.deleteIfExists(snapshot.file)
                        throw e
                    }
                    turn.withLock { io { base.copied(snapshot.revision) } }
                }
            }
            // A base set aside waits: its copies are what it can be restored from, and none is deleted (R43).
            io { if (basesSetAside(directory).isEmpty()) copies.prune(copiesToKeep(copies.list().map { it.day }, keeps.backupDays, keeps.backupWeeks)) }
            copyFailure = null
            written
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            copyFailure = "the copy of $day failed: ${e.message}"
            err("learning base: $copyFailure")
            null
        }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    /** Starts the automatic copy of the day in the background, unless one is running, and answers its job: no page waits for it. */
    fun backUp(): Job = synchronized(shared) {
        shared.copying?.takeIf { it.isActive } ?: background.launch { copyOfTheDay() }.also { shared.copying = it }
    }

    /** What the base holds now (machine-learning R35); a base that cannot be read throws. */
    suspend fun state(): BaseState = turn.withLock { io { BaseState(base.counts(), base.projects(), base.content()) } }

    private val restoring get() = shared.restoring
    private val candidate = directory.resolve(RESTORING_FILE)
    private val given = directory.resolve(GIVEN_FILE)

    /** The restore that waits for the passphrase of its file or for its confirmation, if any (machine-learning R44). */
    var waiting by shared::waiting
        private set

    /** Whether the installation is encrypted: its file on request then has a passphrase of its own (encryption R13). */
    val encrypted: Boolean get() = keys != null

    /** The day whose automatic copy a restore keeps the base replaced as (machine-learning R44). */
    fun day(): String = today()

    /** Whether the profile keeps automatic copies (machine-learning R42): with none, a restore keeps no copy of the base it replaces. */
    val keepsCopies: Boolean get() = keeps.backupDays > 0 || keeps.backupWeeks > 0

    /** The name of the file on request saved today (machine-learning R44, encryption R13). */
    fun savedName(): String = "hermes-learning-${today()}" + if (keys != null) StoreFiles.SEALED_COPY else ".db.gz"

    /**
     * Saves the base to a file (machine-learning R44): a copy as the automatic ones, taken between two writes. On
     * an encrypted installation the file is encrypted under [passphrase], which is the file's alone (encryption
     * R13). The file, in the directory of the copies, which the caller deletes once it is sent.
     */
    suspend fun save(passphrase: CharArray?): Path {
        val (snapshot, file) = io { copies.savingFiles() }
        val taken = turn.withLock { io { base.snapshot(snapshot) } }
        io { SavedBase.save(taken, file, keys?.base, passphrase) }
        return file
    }

    /** What the file given holds, as it was given: an encrypted installation keeps it encrypted (encryption R7). */
    private fun givenFile(): InputStream {
        val file = Files.newInputStream(given)
        if (keys == null) return file
        return try {
            Sealed.input(file, Sealed.head(file), keys.copies)
        } catch (e: Throwable) {
            file.close()
            throw e
        }
    }

    /**
     * Takes the file [name] to restore, which [write] writes (machine-learning R44): a file under a passphrase
     * waits for it ([open]); any other is read at once, and waits for its confirmation. What is no base, or holds
     * more than [GIVEN_LIMIT], is refused and nothing of it is kept.
     */
    suspend fun given(name: String, write: suspend (OutputStream) -> Unit): WaitingRestore = restoring.withLock {
        drop()
        try {
            withContext(Dispatchers.IO) {
                val out = Files.newOutputStream(given).let { file -> if (keys != null) Sealed.output(file, keys.copies) else file }
                out.use { write(it) }
            }
            val from = RestoreSource.File(name)
            if (io { SavedBase.form(::givenFile) } == SavedForm.PASSPHRASE) WaitingRestore(from, null).also { waiting = it } else prepare(from, ::givenFile, null)
        } catch (e: Throwable) {
            drop()
            throw e
        }
    }

    /** Opens the file given with its [passphrase] (encryption R13); `null` when no file waits for one. A wrong passphrase throws, and the file still waits. */
    suspend fun open(passphrase: CharArray): WaitingRestore? = restoring.withLock {
        val from = waiting?.takeIf { it.content == null }?.from ?: return@withLock null
        prepare(from, ::givenFile, passphrase)
    }

    /** Takes the automatic copy that [id] names to restore (machine-learning R43); `null` when there is none. */
    suspend fun copy(id: String): WaitingRestore? = restoring.withLock {
        val copy = io { copies.list() }.firstOrNull { it.id == id } ?: return@withLock null
        drop()
        prepare(RestoreSource.Copy(copy.id), { Files.newInputStream(copy.file) }, null)
    }

    /** Writes the base that [source] saved beside the base, as the installation keeps it, and counts what it holds. */
    private suspend fun prepare(from: RestoreSource, source: () -> InputStream, passphrase: CharArray?): WaitingRestore {
        val content = io {
            SavedBase.deleteStore(candidate)
            SavedBase.restore(source, candidate, keys?.base, passphrase, keys?.copies).use { it.content() }
        }
        io { Files.deleteIfExists(given) }
        return WaitingRestore(from, content).also { waiting = it }
    }

    private suspend fun drop() {
        waiting = null
        io { deleteRestoreLeftovers(directory) }
    }

    /** Gives up the restore that waits, and deletes what it wrote. */
    suspend fun giveUp() = restoring.withLock { drop() }

    /**
     * Replaces the base with the one that waits (machine-learning R44); `null` when none does. The base replaced is
     * first kept as an automatic copy of the day, beside the one the day has, which it never replaces; unless it
     * holds nothing, or the profile keeps no copy. A copy that fails stops the restore, and nothing is replaced.
     * The first reading and the copy that run are stopped first. A restore replaces: it never merges two bases.
     */
    suspend fun restore(): Restored? = restoring.withLock {
        val ready = waiting ?: return@withLock null
        val content = ready.content ?: return@withLock null
        shared.stop()
        val kept = turn.withLock {
            io {
                val day = today()
                val held = base.content()
                val kept = when {
                    held.items + held.events + held.forecasts == 0L -> Replaced.Empty
                    // The next refresh would delete it: a profile that keeps no copy is told so before it confirms.
                    !keepsCopies -> Replaced.NotKept
                    else -> Replaced.Kept(copies.write(day, base.snapshot(copies.snapshotFile(day)), beside = true).id)
                }
                val file = directory.resolve(LEARNING_FILE)
                base.close()
                try {
                    // What SQLite left beside the base replaced would be replayed into the one that takes its place.
                    for (suffix in StoreFiles.BESIDE) Files.deleteIfExists(directory.resolve(LEARNING_FILE + suffix))
                    SavedBase.replace(candidate, file)
                } finally {
                    // Whatever happened, the record holds the base that the file now is.
                    base = LearningStore.open(file, keys?.base)
                }
                kept
            }
        }
        waiting = null
        failing = false
        copyFailure = null
        shared.past = null
        shared.untrain()
        replay(RESTORED)
        Restored(ready.from, content, kept)
    }

    /**
     * Forgets what was learned (machine-learning R8): the base is emptied and its file written again without its
     * texts, and the automatic copies are deleted with what an unfinished copy left, a base set aside or not; the
     * number of copies deleted. The first reading and the copy that run are stopped first, so that neither writes
     * again what is forgotten. The record goes on: the next refresh starts the base again.
     */
    suspend fun forget(): Int {
        shared.stop()
        // A base that waits to be restored holds what is forgotten too.
        giveUp()
        val deleted = turn.withLock {
            io {
                base.forget()
                copies.clear()
            }
        }
        copyFailure = null
        shared.past = null
        shared.untrain()
        replay()
        return deleted
    }

    /** Stops the first reading, the copy and the replay, closes the base, and deletes what a restore that waits wrote. */
    override fun close() {
        runBlocking { background.coroutineContext.job.cancelAndJoin() }
        shared.aside.close()
        base.close()
        runCatching { deleteRestoreLeftovers(directory) }
    }
}

/** The name a damaged base is set aside under, with its day, in the data directory (machine-learning R43). */
internal const val DAMAGED_PREFIX = StoreFiles.ASIDE

/**
 * The bases set aside in the data [directory], which wait for the administrator (machine-learning R43): as they
 * were, or sealed when the installation was encrypted after them (encryption R8).
 */
internal fun basesSetAside(directory: Path): List<Path> {
    if (!Files.isDirectory(directory)) return emptyList()
    return Files.list(directory).use { files -> files.toList() }
        .filter { it.fileName.toString().let { name -> name.startsWith(DAMAGED_PREFIX) && (name.endsWith(".db") || name.endsWith(".db" + StoreFiles.SEALED)) } }.sorted()
}

/**
 * Sets the base [file] aside under a name of the [day] that no file bears; the new name (machine-learning R43). A
 * journal or a write-ahead log that SQLite left beside it goes with it: SQLite deletes the stale ones itself, and
 * one it kept would be replayed into the base that replaces this one. On an encrypted installation, a file that is
 * in clear, put there from outside HERMES, is sealed with the key [seal] of the copies, so that nothing of it stays
 * readable (encryption R7); the base that HERMES encrypted is kept as it is.
 */
private fun setAside(file: Path, day: String, seal: ByteArray? = null): Path {
    val directory = file.parent
    val sealed = seal != null && !notInClear(file)
    val end = if (sealed) ".db" + StoreFiles.SEALED else ".db"
    val aside = generateSequence(1) { it + 1 }.map { directory.resolve(DAMAGED_PREFIX + day + (if (it == 1) "" else "-$it") + end) }.first { !Files.exists(it) }
    fun put(from: Path, to: Path) {
        if (sealed) {
            Sealed.output(Files.newOutputStream(to), seal!!).use { Files.copy(from, it) }
            Files.delete(from)
        } else {
            Files.move(from, to)
        }
    }
    put(file, aside)
    for (suffix in StoreFiles.BESIDE) {
        val beside = directory.resolve(file.fileName.toString() + suffix)
        if (Files.exists(beside)) put(beside, directory.resolve(aside.fileName.toString().removeSuffix(end) + ".db" + suffix + if (sealed) StoreFiles.SEALED else ""))
    }
    return aside
}

/**
 * Opens the record of [profile] in the data [directory] (machine-learning R38, R41, R43): `null` for a profile that
 * turns the record off, whose base is then left as it is. A base that a newer HERMES wrote is left as it is too,
 * and nothing is recorded during the run; so is a sound base of an older version that cannot be copied or upgraded (R41). A base
 * that does not open otherwise, or that fails its check, is set aside, unchanged, and an empty one records in its place. Each case is said on the error output. On an encrypted
 * installation the base opens with its key, drawn from the [key] of the installation, and a base set aside stays
 * encrypted as it was (encryption R7). The [milestones] of the cache say when the releases of the past started (R64).
 */
internal fun openRecord(
    profile: Profile, directory: Path, err: (String) -> Unit, clock: Clock = Clock.systemUTC(), key: InstallationKey? = null,
    milestones: (apiUrl: String, project: String) -> List<Milestone> = { _, _ -> emptyList() },
): Record? {
    // What a restore left when HERMES stopped before its confirmation is no base of this run.
    runCatching { deleteRestoreLeftovers(directory) }
    if (profile.learning?.record == false) return null
    val file = directory.resolve(LEARNING_FILE)
    fun notRecorded(e: Exception): Record? {
        err("learning base $file: ${e.message}")
        err("The history of the work items is not recorded during this run.")
        return null
    }
    val baseKey = key?.of(KeyUse.LEARNING)
    val today = LocalDate.now(clock.withZone(ZoneId.systemDefault()))
    val base = try {
        createDataDirectory(directory)
        LearningStore.open(file, baseKey, keeps = today)
    } catch (e: NewerStoreException) {
        return notRecorded(e).also { LearningStore.copyBefore(file, baseKey)?.let { err("To go back to this HERMES, put the copy $it in the place of that file: what was recorded since that copy is lost.") } }
    } catch (e: NotUpgradedException) {
        return notRecorded(e)
    } catch (e: Exception) {
        if (!Files.isRegularFile(file)) return notRecorded(e)
        try {
            val aside = setAside(file, "$today", key?.of(KeyUse.COPIES))
            err("learning base $file: ${e.message}")
            err("The base was set aside as ${aside.fileName}, and an empty one records again; the copies of $COPIES_DIRECTORY/ are kept until it is dealt with.")
            LearningStore.open(file, baseKey)
        } catch (second: Exception) {
            return notRecorded(e)
        }
    }
    return Record(base, profile, directory, err, clock, key?.let { CopyKeys(it.of(KeyUse.LEARNING), it.of(KeyUse.COPIES)) }, milestones)
}
