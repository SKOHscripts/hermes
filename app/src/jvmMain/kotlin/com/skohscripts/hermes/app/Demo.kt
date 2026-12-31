package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.CityLibrary
import com.skohscripts.hermes.conformance.FakeGitHubServer
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.conformance.FakeRedmineServer
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.ReadHistory
import com.skohscripts.hermes.core.history.HistoryEntry
import com.skohscripts.hermes.core.history.Outcome
import com.skohscripts.hermes.core.insights.Answered
import com.skohscripts.hermes.core.insights.Came
import com.skohscripts.hermes.core.insights.Fact
import com.skohscripts.hermes.core.insights.InsightAnswer
import com.skohscripts.hermes.core.insights.InsightKind
import com.skohscripts.hermes.core.insights.InsightOutcome
import com.skohscripts.hermes.core.insights.OutcomeEnd
import com.skohscripts.hermes.core.insights.OutcomeRelease
import com.skohscripts.hermes.core.insights.SeenChange
import com.skohscripts.hermes.core.learning.RecordedForecast
import com.skohscripts.hermes.core.product.ItemAddress
import com.skohscripts.hermes.core.product.PartKind
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.ProductRelease
import com.skohscripts.hermes.core.product.ReleasePart
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.queues.TakenItem
import com.skohscripts.hermes.core.releasenotes.ReleaseNote
import com.skohscripts.hermes.core.releasenotes.draftSections
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.StoreFiles
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.toKotlinLocalDate
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate

/**
 * An invented project that a demo shows (demo R1): the [product] that reads its synthetic trackers, which run until [stop], each with its
 * token of [tokens]; what the command line [says] of them; and what HERMES is to [remember] of former days (R8).
 */
internal class Invented(
    val product: Product,
    val tokens: List<String>,
    val requestKey: String,
    /** The synthetic tracker of its first project, for the tests. */
    val gitLab: FakeGitLab,
    val says: List<String>,
    val stop: () -> Unit,
    /** Writes it in the data folder, before HERMES opens its stores. */
    val remember: suspend (Path) -> Unit = {},
    /** The history of each work item, by project: what HERMES read of it on the former days. */
    val histories: Map<String, Map<Long, ReadHistory>> = emptyMap(),
) {
    /**
     * Gives HERMES the history that it knows already, once [trackers] are read: a request for each work item would take seconds, during which
     * the dates of today, counted on less than those that it remembers, would seem to have moved (demo R8).
     */
    suspend fun recall(trackers: List<Reached>, store: LocalStore) {
        for (one in trackers) {
            val known = histories[one.profile.deliveryTracker.project] ?: continue
            val tracker = object : DeliveryTracker by one.tracker {
                override suspend fun histories(numbers: List<Long>, comments: Boolean) = numbers.associateWith(known::getValue)
            }
            backfillHistory(tracker, store, one.profile.deliveryTracker, one.profile.dependencies, one.profile.requestLink, record = null)
            one.record?.let { record -> record.recordMissed(known.map { (number, read) -> ItemEvents(number, read.milestoneEvents, read.labelEvents, record.now(), read.comments.orEmpty()) }) }
        }
        trackers.first().record?.replay()
        for (one in trackers) one.record?.forecastsAgain(store)
    }
}

/** A demo that runs (demo R9): its [project], and the [folder] of everything that it writes, deleted when it stops: its data is not the person's (desktop R19). */
internal class Demo(val project: Invented, val folder: Path) {
    fun stop() {
        project.stop()
        folder.toFile().deleteRecursively()
    }

    companion object {
        /** The variables of a demo: its data goes in its [folder]. */
        fun variables(folder: Path) = mapOf("XDG_DATA_HOME" to "$folder")

        /** Starts the project that [invented] gives, and opens its stores; `null` after saying why it could not, with nothing left of it. */
        suspend fun start(invented: suspend () -> Invented, err: (String) -> Unit): Pair<Demo, Stores>? {
            var demo: Demo? = null
            return try {
                val folder = Files.createTempDirectory("hermes-demo")
                // Ctrl+C ends the process without a stop.
                Runtime.getRuntime().addShutdownHook(Thread { folder.toFile().deleteRecursively() })
                val project = try {
                    invented()
                } catch (e: Exception) {
                    folder.toFile().deleteRecursively()
                    throw e
                }
                demo = Demo(project, folder)
                // What HERMES said is kept in the words of its pages.
                useLanguage(project.product.trackers.first().language)
                val data = dataDirectory(variables(folder)).also(::createDataDirectory)
                project.remember(data)
                // A demo has no door: its data is synthetic (encryption R14).
                openStores(project.product.recorded().first(), variables(folder), data, key = null, err)?.let { demo to it } ?: null.also { demo.stop() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                demo?.stop()
                err("The invented project did not start: ${e.message ?: e}")
                null
            }
        }
    }
}

/** City Library as it stands on the day [start] (demo R1, R4), behind its own servers and read with `profiles/city-library.json`. */
internal suspend fun cityLibrary(start: LocalDate = LocalDate.now()): Invented {
    val library = CityLibrary(start.toKotlinLocalDate())
    val gitLab = library.gitLab(CityLibrary.TOKEN)
    val tracker = FakeGitLabServer.start(gitLab)
    val cards = FakeGitHubServer.start(library.gitHub(CityLibrary.TOKEN))
    val requests = FakeRedmineServer.start(library.redmine(CityLibrary.REQUEST_KEY))
    val text = Invented::class.java.getResource("/profiles/city-library.json")!!.readText()
        .replace("\"https://gitlab.example.org/api/v4\"", "\"${tracker.apiUrl}\"")
        .replace("\"https://github.example.org/api/v3\"", "\"${cards.apiUrl}\"")
        .replace("\"apiUrl\": \"https://requests.example.org\"", "\"apiUrl\": \"${requests.apiUrl}\"")
        // The inventory of the libraries, a day off of their own.
        .replace("\"2027-01-12\"", "\"${library.day(-8)}\"")
    val product = parseProduct(text).served().run {
        // A copy of a base that the stop deletes would serve nobody.
        copy(trackers = trackers.map { it.copy(learning = it.learning?.copy(backupDays = 0, backupWeeks = 0)) })
    }
    return Invented(
        product, List(product.trackers.size) { CityLibrary.TOKEN }, CityLibrary.REQUEST_KEY, gitLab,
        product.trackers.map { it.deliveryTracker.run { "Demo tracker $name at $apiUrl, project $project, token ${CityLibrary.TOKEN}." } } +
            "Demo request tracker at ${requests.apiUrl}, requests ${library.requests.first().first.id} to ${library.requests.last().first.id}, key ${CityLibrary.REQUEST_KEY}.",
        stop = {
            tracker.stop()
            cards.stop()
            requests.stop()
        },
        remember = { folder -> Memory(library, product).write(folder) },
        histories = listOf(library.website, library.mobile, library.cards).associate { side -> side.project to library.comments(side).let { comments -> side.histories.mapValues { (number, events) -> ReadHistory(events.second, events.first, comments[number]) } } },
    )
}

/** The days on which HERMES read City Library before, in working days before its start, and how far after its due date the cautious date of each release was then (demo R8). */
private val READ = listOf(20, 15, 10, 5)
private val CAUTIOUS = mapOf("website 2.0" to listOf(-14, -9, -4, 1), "mobile 2.0" to listOf(-10, -7, -3, 1), "website 2.1" to listOf(2, 6, 10, 13), "mobile 2.1" to listOf(-9, -8, -8, -7))

/** What HERMES remembers of City Library, as if it had been used for some weeks (demo R8): written as data, as playing the former days again would delay the first page. */
private class Memory(private val library: CityLibrary, product: Product) {
    private val website = product.trackers[0].deliveryTracker
    private val mobile = product.trackers[1].deliveryTracker
    private val cards = product.trackers[2].deliveryTracker

    private fun day(back: Int) = "${library.day(back)}"

    suspend fun write(folder: Path) {
        LearningStore.open(folder.resolve(LEARNING_FILE)).use { base ->
            for ((settings, side) in listOf(website to library.website, mobile to library.mobile)) for (back in READ) {
                base.recordForecasts(settings.apiUrl, settings.project, side.milestones.filter { it.open }.map { forecast(settings.name, side, it, back) }, historyRead = true)
            }
        }
        LocalStore.open(folder.resolve(StoreFiles.CACHE)).use { store ->
            LinkStore(store, website).change { library.links }
            store.addHistory(website.apiUrl, website.project, synchronisation())
            // Made in both trackers, and joined in one press; 1.10 is left to join.
            for (title in listOf("2.0") + (3..9).map { "1.$it" }) store.saveProductRelease(ProductRelease(0, title, listOf(website to library.website, mobile to library.mobile).map { (settings, side) ->
                ReleasePart(settings.apiUrl, settings.project, PartKind.MILESTONE, side.milestones.first { it.title == title }.id, title)
            }))
            suggestions(store)
            val awaited = library.cards.items.first { it.number == library.cards.numbers.getValue("valid") }
            store.take(TakenItem(ItemAddress(cards.apiUrl, cards.project, awaited.number), cards.name, awaited.title, role = null, day = day(CityLibrary.SYNCED)))
            store.createReleaseNote(
                website.apiUrl, website.project,
                ReleaseNote(
                    listOf(library.hours.parent.number), "City Library 1.10", draftSections(listOf(library.hours), message("releaseNotes.comments")),
                    intro = "The hours of the twelve branches are on the website and in the app, holidays included.",
                ),
                library.day(29).toEpochDays() * DAY + NINE,
            )
        }
    }

    /** What HERMES said on the day [back] of a release: its cautious date then, and what it held. */
    private fun forecast(tracker: String, side: CityLibrary.Side, release: Milestone, back: Int): RecordedForecast {
        val cautious = CAUTIOUS.getValue("$tracker ${release.title}")[READ.indexOf(back)]
        val (on, held) = day(back) to side.items.filter { it.milestone == release.title }
        val there = held.filter { side.histories.getValue(it.number).second.single().createdAt.take(10) <= on }
        // The dates count from the due date, in working days after it.
        fun after(days: Int) = "${library.day(library.back(release.dueDate!!) - days)}"
        return RecordedForecast(
            release.title, on, after(cautious - 6), after(cautious - 2), after(cautious + 2), there.size, there.count { it.closedAt != null && it.closedAt!!.take(10) <= on }, release.dueDate,
            correctedP50 = after(cautious - 5), correctedP85 = after(cautious),
        )
    }

    /** The last synchronisation: the requests that had changed since the one before. */
    private fun synchronisation(): List<HistoryEntry> {
        val at = "${day(CityLibrary.SYNCED)}T09:00:00Z"
        return listOf(
            4031L to message("history.request.status", "In progress", "Resolved"),
            4030L to message("history.request.status", "In progress", "Resolved"),
            4032L to message("history.request.status", "Resolved", "In progress"),
            4025L to message("history.request.version", "2.1", "2.0"),
            4021L to message("history.request.other"),
        ).map { (request, text) -> HistoryEntry(at, at, "links", Outcome.OK, text, request = request) }
    }

    /** Two suggestions answered: one that was followed, whose release was done in time, and one put aside. */
    private fun suggestions(store: LocalStore) {
        val at = "${website.apiUrl} ${website.project}"
        val release = library.website.milestones.first { it.title == "1.10" }
        val late = "TOO_MUCH $at 1.10"
        store.answerInsight(Answered(InsightKind.K4, late, InsightAnswer.APPLIED, day(42), figure = 31))
        store.keepOutcome(
            InsightOutcome(
                Fact.TOO_MUCH, late, InsightAnswer.APPLIED, day(42), message("insight.TOO_MUCH", "1.10 · website", 31, release.dueDate!!), release = OutcomeRelease("1.10", release.dueDate!!, at),
                change = SeenChange(day(41), items = 3, chance = 64), end = OutcomeEnd(day(30), Came.AS_HOPED, on = day(LAST_RELEASE)),
            ),
        )
        val notices = "RISES $at notices"
        store.answerInsight(Answered(InsightKind.K7, notices, InsightAnswer.USELESS, day(40), figure = 5, reason = "We asked the libraries what to change in the notices: these are their answers."))
        store.keepOutcome(
            InsightOutcome(
                Fact.RISES, notices, InsightAnswer.USELESS, day(40), message("insight.RISES", "notices", 5, "1.2"), trackers = listOf(at), key = "notices",
                end = OutcomeEnd(day(20), Came.AS_HOPED, count = 1, usual = 1.2),
            ),
        )
    }

    private companion object {
        /** 1.10 ended on this day. */
        const val LAST_RELEASE = 32
        const val DAY = 86_400_000L
        const val NINE = 9 * 3_600_000L
    }
}
