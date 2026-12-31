package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.FamilyItem
import com.skohscripts.hermes.core.HierarchyItem
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.priorities.Review
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.io.encoding.Base64
import kotlin.math.pow

/**
 * City Library, the invented project of the demo (demo R1), as it stands on the day [start]: the online service of a network of
 * libraries, its website and its app, the card service of another team, and what the libraries ask for. What the work items say is
 * in [CityLibraryTexts]; here are the days they went through, all counted back from [start] in working days (R4), below 0 for the
 * days to come. The state, the labels and the history of a work item come from these days, so that they never disagree.
 */
class CityLibrary(val start: LocalDate) {
    /** The day that is [back] working days before [start], or after it below 0. */
    fun day(back: Int): LocalDate {
        var day = start
        var left = if (back < 0) -back else back
        while (left > 0) {
            day = if (back > 0) day.minus(1, DateTimeUnit.DAY) else day.plus(1, DateTimeUnit.DAY)
            if (day.dayOfWeek.isoDayNumber <= FRIDAY) left--
        }
        return day
    }

    /** How many working days back [date] is, a day that [day] gives. */
    fun back(date: String): Int = (LATER - 5..OLDEST).first { "${day(it)}" == date }

    /** The hour is in the morning of Europe, so that the day is the same in most of the time zones. */
    private fun at(back: Int, hour: Int, minute: Int) = "${day(back)}T${"$hour".padStart(2, '0')}:${"${minute % 60}".padStart(2, '0')}:00Z"

    /** A draw that is the same at each start: the days of City Library are irregular, and never change (R4). */
    private class Draw(private var last: Long) {
        fun below(limit: Int): Int {
            last = (last * 1103515245L + 12345L) and 0x7fffffffL
            return ((last shr 12) % limit).toInt()
        }
    }

    /** A work item as [CityLibraryTexts] tells it. */
    internal class Told(val name: String?, val theme: String, val type: String, val title: String, val text: String)

    /** A work item and its days: [opened], [started], [reviewed], [closed], and [planned], the day it entered its [release]. */
    internal inner class Item(val told: Told, val release: String?, var opened: Int, val closed: Int? = null, var started: Int? = null, var reviewed: Int? = null, var planned: Int = opened) {
        var number = 0L
        var priority: Int? = null
        var assignee: String? = null
        var due: Int? = null
        val blockers = mutableListOf<String>()
        var blockedSince = 0
        val flags = mutableListOf<String>()
        var typed = true

        val state: String?
            get() = when {
                closed != null -> null
                blockers.isNotEmpty() -> "blocked"
                reviewed != null -> "review"
                started != null -> "doing"
                release != null -> "ready"
                else -> null
            }

        // What a work item that the story names has of its own.
        fun priority(value: Int) = apply { priority = value }
        fun given(who: String) = apply { assignee = who }
        fun doing(who: String, since: Int) = given(who).apply { started = since }
        fun review(who: String, since: Int, until: Int) = apply { doing(who, since); reviewed = until }
        fun waitsFor(blocker: String, since: Int) = apply { blockers += blocker; blockedSince = since }
        fun due(day: Int) = apply { due = day }
        fun raised() = apply { flags += "to-raise" }
        fun entered(day: Int) = apply { planned = day }
    }

    /** One tracker of City Library: its [items], the oldest first, and its [milestones]. */
    inner class Side internal constructor(val project: String, private val address: String, seed: Long) {
        private val draw = Draw(seed)
        private val told = mutableListOf<Item>()
        val milestones = mutableListOf<Milestone>()

        /** The numbers of the work items that a text names. */
        val numbers = mutableMapOf<String, Long>()

        /** The work items as the tracker gives them, the oldest first. */
        lateinit var items: List<WorkItem>
            private set

        /** The history of each work item: the events of its labels, then those of its milestone. */
        val histories = mutableMapOf<Long, Pair<List<HistoryEvent>, List<HistoryEvent>>>()

        /** Where the work item [name] is in its tracker. */
        fun addressOf(name: String) = address + numbers.getValue(name)

        private fun entries(text: String, use: (release: Pair<String, String>?, entries: List<Told>) -> Unit) {
            var release: Pair<String, String>? = null
            val entries = mutableListOf<Told>()
            for (line in text.trim().lines() + "#") {
                val cells = line.removePrefix("#").split(" | ").map { it.trim() }
                if (line.startsWith("#")) {
                    if (entries.isNotEmpty()) use(release, entries.toList())
                    entries.clear()
                    release = cells[0] to cells.getOrElse(1) { "" }
                } else {
                    val head = cells[0].split(' ')
                    val theme = head.last()
                    entries += Told(
                        head.first().takeIf { it.startsWith("@") }?.drop(1), theme.trimEnd('!', '~'),
                        when (theme.last()) { '!' -> "bug"; '~' -> "chore"; else -> "feature" }, cells[1], cells.getOrElse(2) { "" },
                    )
                }
            }
        }

        private fun add(item: Item) = item.also { told += it }

        /** A work item closed on a day, with the days before: most of them took a few weeks, those about accessibility several months (R6). */
        private fun closed(told: Told, release: String?, closed: Int, opened: Int, planned: Int? = null): Item {
            val started = minOf(opened, closed + 2 + draw.below(8))
            val reviewed = maxOf(closed, started - 1 - draw.below(5))
            return add(Item(told, release, opened, closed, started, reviewed, minOf(opened, planned ?: opened)))
        }

        /** The releases delivered, one after the other, the last one [LAST] days ago. */
        internal fun delivered(text: String, first: Int) {
            var index = first
            entries(text) { release, entries ->
                val (name, goal) = release!!
                val end = LAST + LASTED.drop(index + 1).sum()
                val begun = end + LASTED[index]
                for ((k, one) in entries.withIndex()) {
                    // Its last work items take longer to come than its first ones.
                    val closed = end + ((LASTED[index] - 4) * ((entries.size - 1.0 - k) / entries.size).pow(SLOWS)).toInt()
                    val age = if (one.theme == "accessibility") 60 + draw.below(70) else 6 + draw.below(38)
                    // One in six came into the release after its start.
                    closed(one, name, closed, minOf(OLDEST, closed + age), if (k % 6 == 5) closed + 5 else begun + 2)
                }
                milestones += Milestone(milestones.size + 1L, name, false, "${day(begun)}", "${day(end + LATE[index % LATE.size])}", goal)
                index++
            }
        }

        /** What is done of the release being prepared, one work item every [pace] working days. */
        internal fun done(text: String, pace: Int) = entries(text) { release, entries ->
            milestones += Milestone(milestones.size + 1L, release!!.first, true, "${day(BEGUN)}", "${day(DUE)}", release.second)
            for ((k, one) in entries.withIndex()) closed(one, release.first, 1 + (entries.size - 1 - k) * pace, 34 + draw.below(30), BEGUN + 2)
        }

        /** The open work items of a release; [due] opens the release. */
        internal fun planned(text: String, opened: IntRange, due: Int? = null) = entries(text) { release, entries ->
            if (due != null) milestones += Milestone(milestones.size + 1L, release!!.first, true, null, "${day(due)}", release.second)
            for (one in entries) (opened.first + draw.below(opened.last - opened.first)).let { add(Item(one, release!!.first, it, planned = minOf(it, if (due == null) BEGUN + 2 else PREPARED))) }
        }

        /** The work items without a release, opened every [step] working days from the day [from] on. */
        internal fun open(text: String, from: Int, step: Int, spread: Int) = entries(text) { _, entries ->
            for ((k, one) in entries.withIndex()) add(Item(one, null, from + k * step + draw.below(spread)))
        }

        /** What was closed outside a release, one every [step] working days. */
        internal fun repaired(text: String, from: Int, step: Int) = entries(text) { _, entries ->
            for ((k, one) in entries.withIndex()) (from + k * step).let { closed(one, null, it, minOf(OLDEST, it + 2 + draw.below(20))) }
        }

        /** The work item that the story names [name]. */
        internal fun named(name: String): Item = told.first { it.told.name == name }

        /** Numbers the work items in the order they were opened, as a tracker does. */
        internal fun number() {
            val inOrder = told.sortedByDescending { it.opened }
            told.clear()
            told += inOrder
            for ((index, item) in told.withIndex()) {
                item.number = index + 1L
                item.told.name?.let { numbers[it] = item.number }
            }
        }

        /** Makes what the tracker answers, with what the texts name read by [reference]. */
        internal fun finish(people: List<String>, reference: (String) -> String) {
            var event = 1L
            items = told.map { item ->
                val (number, theme) = item.number to item.told.theme
                val minute = (number * 7 % 60).toInt()
                val over = item.closed != null
                val planned = item.release != null
                // Who works on it: one of the team for what is started or done; the ideas and what has just come in have nobody.
                // Drawn even when the story says who: the others keep theirs.
                val drawn = people[draw.below(people.size)].takeIf { draw.below(3) > 0 && planned || over }
                val who = item.assignee ?: drawn
                // The ideas have no priority and no type, and what has just come in no priority: "Categorise" has work.
                val priority = item.priority ?: (1 + draw.below(4)).takeIf { over || planned }
                val type = item.told.type.takeIf { over || planned || it != "feature" }
                val labels = listOfNotNull("theme:$theme", type?.let { "type::$it" }, priority?.let { "priority::$it" }, item.state?.let { "state::$it" }) + item.flags
                val events = mutableListOf<HistoryEvent>()
                fun changed(added: Boolean, back: Int, hour: Int, label: String) { events += HistoryEvent(event++, added, at(back, hour, minute), label) }
                changed(true, item.opened, 9, "theme:$theme")
                type?.let { changed(true, item.opened, 9, "type::$it") }
                priority?.let { changed(true, item.opened, 9, "priority::$it") }
                val started = item.started
                val reviewed = item.reviewed
                if (planned || started != null) changed(true, minOf(item.opened, (started ?: item.planned) + 3), 10, "state::ready")
                if (started != null) {
                    changed(false, started, 10, "state::ready")
                    changed(true, started, 10, "state::doing")
                    if (reviewed != null) {
                        changed(false, reviewed, 11, "state::doing")
                        changed(true, reviewed, 11, "state::review")
                    }
                }
                if (item.state == "blocked") {
                    changed(false, item.blockedSince, 11, "state::ready")
                    changed(true, item.blockedSince, 11, "state::blocked")
                }
                histories[number] = events.toList() to listOfNotNull(item.release?.let { HistoryEvent(event++, true, at(item.planned, 9, minute), it) })
                val touched = listOfNotNull(item.opened, item.planned.takeIf { planned }, started, reviewed, item.blockedSince.takeIf { item.state == "blocked" }).min()
                val closedAt = item.closed?.let { at(it, 14, minute) }
                val text = NAMED.replace(item.told.text) { reference(it.groupValues[1]) }
                WorkItem(
                    number, item.told.title, if (over) WorkItemState.CLOSED else WorkItemState.OPEN, address + number,
                    (text + if (item.blockers.isEmpty()) "" else "\n\n## Blocked by\n\n${item.blockers.joinToString("\n")}\n"), labels, item.release,
                    milestones.firstOrNull { it.title == item.release }?.dueDate, listOfNotNull(who), people[(number % people.size).toInt()],
                    at(item.opened, 9, minute), closedAt ?: at(touched, 11, minute), closedAt, item.due?.let { "${day(it)}" },
                )
            }
        }
    }

    val website = Side("city-library/website", "https://gitlab.example.org/city-library/website/-/issues/", 7)
    val mobile = Side("city-library/mobile", "https://gitlab.example.org/city-library/mobile/-/issues/", 11)
    val cards = Side("city-services/cards", "https://github.example.org/city-services/cards/issues/", 13)

    init {
        with(CityLibraryTexts) {
            website.delivered(WEBSITE_DELIVERED, 0)
            website.done(WEBSITE_NEXT, 3)
            website.planned(WEBSITE_NEXT_OPEN, 20..60)
            // Over six months: with more of them in the last 12 weeks, the open work would grow on a start day of a weekend (R6).
            website.planned(WEBSITE_LATER, 21..130, LATER)
            website.open(WEBSITE_RISING, 1, 4, 3)
            website.open(WEBSITE_IDEAS, 272, 11, 9)
            website.repaired(WEBSITE_REPAIRS, 4, 11)
            mobile.delivered(MOBILE_DELIVERED, 3)
            mobile.done(MOBILE_NEXT, 4)
            mobile.planned(MOBILE_NEXT_OPEN, 20..60)
            mobile.planned(MOBILE_LATER, 10..90, LATER)
            mobile.open(MOBILE_RISING, 3, 5, 3)
            mobile.open(MOBILE_IDEAS, 272, 10, 9)
            mobile.repaired(MOBILE_REPAIRS, 5, 11)
            cards.repaired(CARDS_CLOSED, 6, 15)
            cards.planned(CARDS_OPEN, 10..70, CARDS)
        }
        // Asked of both at once: the same work, which the website has done.
        mobile.named("remindapp").opened = website.named("reminder").opened
        val sides = listOf(website, mobile, cards)
        for (side in sides) side.number()
        with(website) {
            fun held(name: String) = "#${numbers.getValue(name)}"
            named("account").priority(3).raised()
            named("signin").waitsFor(held("account"), 24)
            named("childfees").waitsFor(held("account"), 19)
            named("choices").given("dan").waitsFor(held("account"), 12)
            named("erase").given("dan").waitsFor(held("account"), 11)
            named("limit").priority(2).waitsFor(held("limits"), 3)
            named("limits").priority(1)
            named("waive").waitsFor("https://requests.example.org/issues/4025", 8)
            named("family").priority(1).doing("ana", 27)
            named("pay").priority(1).doing("ben", 9).due(-8)
            named("cancel").doing("cleo", 4)
            named("adults").doing("dan", 12)
            named("move").priority(2).doing("eva", 15)
            named("byday").priority(1).review("ana", 8, 2).due(-3)
            named("receipt").entered(4)
            named("group").entered(3)
        }
        with(mobile) {
            named("card").priority(1).waitsFor(cards.addressOf("valid"), 14).raised()
            named("remindapp").priority(2)
            named("payapp").priority(1).doing("eva", 6)
            named("shelf").doing("dan", 10)
            named("upgrade").priority(2).review("cleo", 9, 3)
        }
        for (side in sides) {
            val people = if (side === cards) CARD_TEAM else TEAM
            side.finish(people.map { it.username }) { name -> side.numbers[name]?.let { "#$it" } ?: sides.first { name in it.numbers }.addressOf(name) }
        }
    }

    /** What the libraries ask for (R1): the request and, for a part of another, that one. */
    val requests: List<Pair<Request, Long?>> = listOf(
        asked(4021, "Pay a late fee from home", "In progress", "Riverside", 9),
        asked(4022, "See the loans of my children with mine", "In progress", "Old Mill", 3),
        asked(4023, "One password for the website and the app", "In progress", "Harbour", 24),
        asked(4024, "Let me cancel what my child reserved", "In progress", "Hilltop", 4),
        asked(4025, "Decide who may waive a fee", "New", "Riverside", 8),
        asked(4026, "Keep the notices on paper", "New", "Old Mill", 41, version = null),
        asked(4027, "Lend tools and seeds", "New", "Hilltop", 60, version = null),
        asked(4028, "A higher limit of loans for the big branches", "New", "Harbour", 12, version = "2.1"),
        asked(4029, "Tell the readers before a book is late", "Resolved", "Riverside", 14, closed = 14),
        asked(4030, "Stop asking twenty cents by card", "Resolved", "Harbour", 6, closed = 6),
        asked(4031, "Keep the crime novels away from the children", "Resolved", "Old Mill", 5, closed = 5),
        asked(4032, "The hours are wrong on a public holiday", "In progress", "Hilltop", 7, version = "1.10"),
        asked(4033, "Show what happens in my branch", "Resolved", "Riverside", 33, closed = 33, version = "1.10"),
        asked(4034, "Renew everything in one press", "Resolved", "Old Mill", 20, closed = 20),
        asked(4035, "Make the notice of a late fee clear", "In progress", "Riverside", 2, version = null),
        asked(4036, "Name the book in the notice", "New", "Riverside", 2, version = null, parent = 4035),
        asked(4037, "Write the same amount as in the account", "New", "Riverside", 2, version = null, parent = 4035),
        asked(4038, "Open one branch on Sundays", "New", "Harbour", 30, version = null),
    )

    private fun asked(id: Long, subject: String, status: String, branch: String, changed: Int, closed: Int? = null, version: String? = "2.0", parent: Long? = null) = Request(
        id, subject, status, if (id < 4033) "Spring" else "Autumn", version, closed?.let { at(it, 10, id.toInt()) }, at(changed, 10, id.toInt()), customFields = mapOf("Customer" to branch),
    ) to parent

    private class Rated(val workItems: List<String>, val ratings: Map<String, Int>, val arbitration: Int? = null)

    /** The links between the requests and the work items of the website, with the ratings of the stakeholders, one or more for each state of a link. */
    val links: List<RequestLink> = mapOf(
        4021L to Rated(listOf("Pay a late fee by card on the website", "Send a receipt for each fee paid"), mapOf("amy" to 3, "bo" to 3, "cy" to 2)),
        4022L to Rated(listOf("Show the loans of the family by due day"), mapOf("amy" to 3, "bo" to 2, "cy" to 2)),
        4023L to Rated(listOf("Sign in once for the website and the app"), mapOf("amy" to 2, "bo" to 3)),
        4024L to Rated(listOf("Let a parent cancel the reservation of a child"), mapOf("amy" to 1, "bo" to 2, "cy" to 1)),
        // Ratings far apart and nobody decided: to arbitrate.
        4025L to Rated(listOf("Let a library waive a fee"), mapOf("amy" to 0, "bo" to 3, "cy" to 3)),
        4026L to Rated(listOf("Print the notices on paper for those who ask"), mapOf("amy" to 0, "bo" to 1, "cy" to 3)),
        // Far apart too, and decided.
        4027L to Rated(listOf("Lend tools and garden seeds"), mapOf("amy" to 0, "bo" to 3, "cy" to 1), arbitration = 0),
        4028L to Rated(listOf("Let each branch set its own limit of loans"), mapOf("amy" to 3, "bo" to 0, "cy" to 2), arbitration = 2),
        // Closed, with its work item.
        4029L to Rated(listOf("Send a reminder two days before a loan is due"), mapOf("amy" to 3, "bo" to 2, "cy" to 3)),
        // Resolved while the work item is open: to close.
        4030L to Rated(listOf("Group small fees into one payment"), mapOf("amy" to 1, "bo" to 2)),
        4031L to Rated(listOf("Hide the books for adults from the account of a child"), mapOf("amy" to 2, "bo" to 2, "cy" to 3)),
        // In progress while its work item is closed: reopened.
        4032L to Rated(listOf("Follow the public holidays in the opening hours"), mapOf("amy" to 2, "cy" to 3)),
        4033L to Rated(listOf("List the events of each branch"), mapOf("amy" to 1, "bo" to 2, "cy" to 2)),
        4034L to Rated(listOf("Renew the loans of the whole family at once"), mapOf("amy" to 2, "bo" to 2)),
    ).map { (id, rated) ->
        val request = requests.first { it.first.id == id }.first
        RequestLink(
            id, rated.workItems.map { title -> website.items.first { it.title == title }.number }, subject = request.subject, status = request.status, batch = request.batch, version = request.targetVersion,
            closedAt = request.closedAt, updatedAt = request.updatedAt, followed = request.customFields, syncedAt = at(SYNCED, 9, 0),
            reviews = rated.ratings.mapValues { Review(it.value) }, arbitration = rated.arbitration,
        )
    }

    /** What a release note is made of: a work item of 1.10 with its children, a comment and a picture. */
    val hours: WorkItemFamily = run {
        val parent = website.items.first { it.title == "Show the opening hours of every branch" }
        val children = website.items.filter { it.description.startsWith("Part of #${parent.number}.") }
        fun told(item: WorkItem, comments: List<HumanComment> = emptyList(), more: String = "") = FamilyItem(item.number, item.title, item.description + more, item.state, comments)
        WorkItemFamily(
            told(parent, listOf(HumanComment("Cleo Marsh", "Checked with the desk of Hilltop: the hours of the page are those of the door.", at(35, 10, 12))), "\n\n<img src=\"$PICTURE_AT\" alt=\"The opening hours of a branch, day by day\" width=\"440\" height=\"150\">"),
            children.map { told(it) },
        )
    }

    /** The synthetic GitLab of the website and of the app. */
    fun gitLab(token: String): FakeGitLab = FakeGitLab(token).apply {
        for (side in listOf(website, mobile)) {
            addProject(side.project, side.items, side.milestones, TEAM, listOf("to-arbitrate", "version:1.10", "version:2.0", "version:2.1"))
            for ((number, history) in side.histories) addHistory(side.project, number, history.first, history.second)
        }
        setFamily(website.project, hours)
        for (child in hours.children) setParent(website.project, child.number, hours.parent.number)
        setNotes(website.project, hours.parent.number, *hours.parent.comments.map { it to false }.toTypedArray())
        addUpload(website.project, PICTURE_AT, Base64.decode(PICTURE))
        val families = website.numbers.getValue("family")
        for (name in listOf("childfees", "cancel", "limit", "byday")) setParent(website.project, website.numbers.getValue(name), families)
        for (title in listOf("Switch between the cards of a family in the app", "Stop the notices of a card that left the family")) {
            setParent(mobile.project, mobile.items.first { it.title == title }.number, families, website.addressOf("family"))
        }
        for ((side, name, comment) in said) setNotes(side.project, side.numbers.getValue(name), *comment.map { it to false }.toTypedArray())
    }

    /** What people wrote under the work items of a side, by number. */
    fun comments(side: Side): Map<Long, List<HumanComment>> =
        said.filter { it.first === side }.associate { (_, name, comments) -> side.numbers.getValue(name) to comments } + if (side === website) mapOf(hours.parent.number to hours.parent.comments) else emptyMap()

    /** What the team wrote under some work items. */
    private val said: List<Triple<Side, String, List<HumanComment>>> = listOf(
        Triple(website, "account", listOf(
            HumanComment("Ben Carter", "Who takes this one? The sign-in and the fees of the children wait for it.", at(19, 9, 40)),
            HumanComment("Ana Lopes", "After the page of the family, I think. It is not that big.", at(18, 9, 5)),
        )),
        Triple(website, "waive", listOf(HumanComment("Eva Strand", "Riverside says the desk, Harbour says the director. We cannot guess.", at(8, 10, 30)))),
        Triple(mobile, "card", listOf(
            HumanComment("Dan Novak", "The city answers in a file, once a day. A lost card would open the gate until the evening.", at(14, 9, 20)),
            HumanComment("Cleo Marsh", "They told me that it is planned after our 2.0.", at(6, 9, 45)),
        )),
    )

    /** The synthetic GitHub of the card service. */
    fun gitHub(token: String): FakeGitHub = FakeGitHub(token).apply {
        val names = CARD_TEAM.associate { it.username to it.name }
        addRepository(cards.project, 5000L, cards.items.map { it.copy(assigneeNames = names) }, cards.milestones, CARD_TEAM)
        for ((number, history) in cards.histories) setHistory(GitHubIssue(cards.project, number), history.first, history.second)
    }

    /** The synthetic Redmine of the requests. */
    fun redmine(key: String): FakeRedmine = FakeRedmine(key).apply { for ((request, parent) in requests) addRequest(request, parent) }

    companion object {
        const val TOKEN = "demo-token"
        const val REQUEST_KEY = "demo-key"

        /** The team of the website and of the app, then that of the card service, where Ana has another account. All are invented (R12). */
        val TEAM: List<Member> = listOf(Member(1, "ana", "Ana Lopes"), Member(2, "ben", "Ben Carter"), Member(3, "cleo", "Cleo Marsh"), Member(4, "dan", "Dan Novak"), Member(5, "eva", "Eva Strand"))
        val CARD_TEAM: List<Member> = listOf(Member(1, "ida-w", "Ida Winter"), Member(2, "tomas-b", "Tomas Berg"), Member(3, "ana-lopes", "Ana Lopes"))

        private const val FRIDAY = 5

        /**
         * How long each release delivered lasted, when the last one ended, and by how many days each ended after its due date, or before it.
         * They begin on every day of the week: all on the same one, their past would teach something else to each start day (R6).
         */
        private val LASTED = listOf(39, 40, 39, 41, 39, 42, 42, 41, 38, 40, 42)
        private const val LAST = 32
        private val LATE = listOf(1, 0, -1, 2, 0, 1, -1, 0, 1, 2, -1)

        /** How much longer the last work items of a release take to come: at an even pace this would be 1. */
        private const val SLOWS = 0.65

        /** The first day of the project, when 2.0 began, when the team filled 2.1, when the next releases are due, and the last synchronisation. */
        private const val OLDEST = 518
        private const val BEGUN = 31
        private const val PREPARED = 20
        private const val DUE = -31
        private const val LATER = -83
        private const val CARDS = -45
        const val SYNCED = 5

        private val NAMED = Regex("""\{(\w+)}""")

        private const val PICTURE_AT = "/uploads/5f1c0de5f1c0de5f1c0de5f1c0de5f1c/opening-hours.png"

        /** The opening hours of a branch, drawn for City Library. */
        private const val PICTURE =
            "iVBORw0KGgoAAAANSUhEUgAAAbgAAACWBAMAAABeNYByAAAAMFBMVEX////h6PAvb588RlCqPDIAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABcYZpmAAAC8UlEQVR42u2d" +
            "wW7bMAyG/5m57LYegg7ZMxggyvd/BCEC/BAZ2sN63IXwDnXaNKlZOEWwiPk/5JIqtsSQlvjLNQMQQgghpEm+zTXctW3X+AygCz8is2+aoJuGLRnD8sVzCs1rHACIQeydjaaAGGA6vZqc" +
            "UASAa9XBxd8mFHHI9Fe44KAtx4QyedBbdNurcd4HH/FiKKXha66G60GFNjmbCgB0I7rx6WHbjd24b/iO0e4fx6eH7Wjr3a/1zn7uWjLs721nKIQQQqjEr2oR/MN17oAVABjgNatxpSmp" +
            "tlyJK7RR0faZ5yaBUCSp5wCk9hwKEntOs4blYHDpmaEwQyGEEMJ17hrXuVS5c7cXc5owLFNnKB0ADIBUmEIsoedkAKQM6EvWsEwnxA+VeMl5zXnvfUIhfhCWLj2GXBMKlTghhBAq8WWn" +
            "/PE/DBmfg3Uuo1h9vSeOrMYV8dzbDGKQbE8XvBrnRfN6DpnDksY1bJxn2yK6jQyFEEIIlfiSdY47zleSfolZyifFX+7PFaTcaNiHpSS7HX7gOUPta9LZUhxy/Iw7Z0sqcRp3OeMc8MxL" +
            "ASGEECrxOH28il3kxYfeQPplBiTU4isAkAKtaT0HVDGoZfQczKsXrZ7Rc14GzbiHMoWlZ3uk4M24lMUt99ecG4qYw5J5jxkKIYQQKvH2uJHa6ZMSzxmW4qdK/G5qOPBcsxW4q0KPSqdn" +
            "qZ2uXo9Kp+epne5liNzSeO308M5j47XT5ZP1oNXa6e+U+JHHzAcMVmBepa/WXgkA1k4nhBBCSDtEMkAMQYUw0+BosSiV3QvI5eddVLQsfqpaAJPZfjQ6WgDMD0KjSgPReQXywZDOTb88" +
            "FEnxF1fPbYx7PB3SjHFul6vp3J99PSwd1WrmC/xikfjgH/mlhqeOOo5G9VGPq4s4Jwwuu8QvP3zY47nXnMi5keel1ovE+umQZsY42vr3vGG62T3qds4x3f3TZrObPxRvP5V2euhutuOw" +
            "UTbRkAgh5Mv8A+My7SPzrqo2AAAAAElFTkSuQmCC"
    }
}
