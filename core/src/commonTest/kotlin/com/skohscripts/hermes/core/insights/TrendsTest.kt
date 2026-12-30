package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.profile.parseProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.DateTimeUnit

private val DAY = LocalDate(2026, 12, 28)
private val TRENDS = setOf(InsightKind.K5, InsightKind.K6, InsightKind.K7, InsightKind.K8)

class TrendsTest {
    private var number = 0L

    private fun ago(days: Int) = "${DAY.minus(days, DateTimeUnit.DAY)}"

    /** A work item opened so many days [before] the check, closed after some [days] when they are given, about the [subjects]. */
    private fun work(
        before: Int, days: Int? = null, vararg subjects: String, tracker: String? = null, release: String? = null, notDelivered: Boolean = false, inProgress: Boolean = false, postponed: String? = null,
        hour: String = "08:00:00", author: String? = "ana",
    ): InsightItem {
        val one = ++number
        val item = WorkItem(
            one, "Work $one", if (days == null) WorkItemState.OPEN else WorkItemState.CLOSED, "https://tracker.example/$one", labels = subjects.toList(), milestone = release, author = author,
            createdAt = "${ago(before)}T${hour}Z", closedAt = days?.let { "${ago(before - it)}T12:00:00Z" }, notDelivered = notDelivered,
        )
        return InsightItem(ItemRef(tracker, one), item, inProgress = inProgress, postponed = postponed, subjects = subjects.map { InsightSubject(themeKey(it), it, "theme: $it", theme = true) })
    }

    /** `times` work items made alike. */
    private fun many(times: Int, one: (Int) -> InsightItem) = (0 until times).map(one)

    /** A past that shows no sign: one work item every four days for two years and a half, done in ten days. */
    private fun quiet(tracker: String? = null) = many(225) { work(12 + 4 * it, 10, tracker = tracker) }

    private fun signs(items: List<InsightItem>, vararg kinds: InsightKind) = trends(items, DAY, if (kinds.isEmpty()) TRENDS else kinds.toSet())

    private fun cases(items: List<InsightItem>, kind: InsightKind) = trendReplays(items, DAY, setOf(kind)).getValue(kind).let { all -> all.partition { it.sign }.toList().map { some -> some.count { it.came } to some.size } }

    /** Every week of the last 12, [each] more work items opened that stay open. */
    private fun growing(each: Int, weeks: IntRange = 0..11, tracker: String? = null) = weeks.flatMap { week -> many(each) { work(1 + 7 * week, tracker = tracker) } }

    /** insights R18: K5 says that more is opened than closed for 12 weeks, beyond chance, with both numbers and what is open; not when a week alone made it, nor in a project of less than 12 weeks. */
    @Test
    fun saysThatTheOpenWorkGrows() {
        assertEquals(emptyList(), signs(quiet()))
        val one = signs(quiet() + growing(1)).single()
        assertEquals(Fact.GROWS, one.fact)
        // Of the quiet ones, 18 were opened and 21 closed in these 84 days.
        assertEquals(Growth(mapOf(null to 9), opened = 30, closed = 21, open = 12, bursts = emptyList()), one.trend)
        assertEquals(9, one.figure)
        assertEquals(emptyList(), signs(quiet() + many(12) { work(3) }, InsightKind.K5))
        assertEquals(emptyList(), signs(many(12) { week -> work(1 + 7 * week) }.flatMap { listOf(it, it, it, it, it, it) }, InsightKind.K5))
        assertEquals(emptyList(), signs((quiet() + growing(1)).take(59), InsightKind.K5))
    }

    /** insights R7: K5 is replayed every 12 weeks, and came true when the open work grew over the 12 weeks that followed. */
    @Test
    fun replaysWhatGrows() {
        assertEquals(listOf(0 to 0, 0 to 8), cases(quiet(), InsightKind.K5).let { (sign, control) -> listOf(sign, 0 to control.second) })
        val (sign) = cases(quiet() + growing(1, 0..47), InsightKind.K5)
        assertEquals(3 to 3, sign)
        // The growth stopped 24 weeks ago: the sign of that day was wrong.
        assertEquals(1 to 2, cases(quiet() + growing(1, 24..47), InsightKind.K5).first())
    }

    /** Work items as old as they need to be: 40 opened over two years ago, of which so many were [done] late, each after 200 days, then [open] ones of more than a year. */
    private fun old(done: Int, open: Int) = many(40) { work(800 + it, 10) } + many(done) { work(700 + it, 200) } + many(open) { work(400 + it) }

    /** insights R18: K6 says how many open work items have an age at which few were done within 180 days here, once for all, the oldest first; not 9 of them, nor where such work gets done. */
    @Test
    fun saysWhatWillNotBeDone() {
        val one = signs(old(2, 30), InsightKind.K6).single()
        assertEquals(NeverDone(mapOf(null to 30), 30, 180, 32, 2, 30), one.trend)
        assertEquals(one.others.map { it.item.createdAt }.sortedBy { it }, one.others.map { it.item.createdAt })
        assertEquals(emptyList(), signs(old(2, 9) + quiet(), InsightKind.K6))
        // 8 of 38 were done after 180 days: the age where it becomes rare is higher.
        assertEquals(210, (signs(old(8, 30), InsightKind.K6).single().trend as NeverDone).days)
        assertEquals(emptyList(), signs(quiet() + many(30) { work(20 + it) }, InsightKind.K6))
    }

    /** insights R18: K6 leaves out what somebody decided, a release, a start or a "postponed" label; a work item closed without being done counts as not done. */
    @Test
    fun leavesOutWhatIsPlanned() {
        val decided = listOf(work(500, release = "1.0"), work(500, inProgress = true), work(500, postponed = "deferred"))
        assertEquals(30, signs(old(2, 30) + decided, InsightKind.K6).single().figure)
        val cleaned = old(0, 30) + many(20) { work(700 + it, 200, notDelivered = true) }
        assertEquals(0, (signs(cleaned, InsightKind.K6).single().trend as NeverDone).done)
    }

    /** insights R18: K6 leaves out what another work item still to do waits for, in any tracker of the product, as K1 may say to take it first; one that is finished, or that waits for itself, waits for nothing. */
    @Test
    fun leavesOutWhatOthersWaitFor() {
        fun waiting(vararg on: InsightItem, tracker: String? = null) = work(20, tracker = tracker).copy(blockers = on.map { it.ref })
        fun counted(items: List<InsightItem>) = signs(items, InsightKind.K6).map { it.figure }
        val items = quiet() + many(10) { work(700 + it, 200, notDelivered = true) } + old(2, 11)
        val (one, other) = items.takeLast(2)
        assertEquals(listOf(11), counted(items + waiting(one).copy(lifted = true)))
        assertEquals(listOf(11), counted(items - one + one.copy(blockers = listOf(one.ref))))
        assertEquals(listOf(10), counted(items + waiting(one)))
        assertEquals(emptyList(), counted(items + waiting(one, other)))
        // The whole does not show the sign, as lib finishes its old work: app shows it alone, less what lib waits for.
        val app = items.map { it.copy(ref = ItemRef("app", it.ref.number)) }
        val lib = many(150) { work(1000, 190 + 4 * it, tracker = "lib") }
        assertEquals(listOf(11), counted(app + lib))
        assertEquals(listOf(10), counted(app + lib + waiting(app.first { it.ref.number == one.ref.number }, tracker = "lib")))
    }

    /** insights R7: K6 is replayed once, 180 days ago, on every work item open that day: the old ones have the sign, the others are the control, with those that another one waited for by then. */
    @Test
    fun replaysWhatIsNotDone() {
        val open = many(30) { work(700 + it) } + many(5) { work(700 + it, 600) } + many(6) { work(300 + it, 200) } + many(4) { work(200 + it) } + many(3) { work(690 + it, 600, notDelivered = true) }
        val items = many(40) { work(900 + it, 10) } + open
        assertEquals(listOf(33 to 38, 4 to 10), cases(items, InsightKind.K6))
        assertEquals(listOf(33 to 38, 4 to 10), cases(items + work(100).copy(blockers = listOf(open.first().ref)), InsightKind.K6))
        assertEquals(listOf(32 to 37, 6 to 12), cases(items + work(190).copy(blockers = listOf(open.first().ref)), InsightKind.K6))
    }

    /** A subject with one work item every four weeks for 26 weeks, done soon, then so many [new] ones in the last 4 weeks. */
    private fun rising(new: Int, name: String = "login", tracker: String? = null) = many(6) { work(40 + 28 * it, 5, name, tracker = tracker) } + many(new) { work(2 + 3 * it, 1, name, tracker = tracker) }

    /** insights R18: K7 says that a subject has 4 new work items or more in 4 weeks, far above its usual number; not 3 of them, nor for a subject that had none before, nor where many are usual. */
    @Test
    fun saysThatASubjectRises() {
        val one = signs(quiet() + rising(6), InsightKind.K7).single()
        val rise = one.trend as Rise
        assertEquals(listOf("login", "6", "0.92"), listOf(rise.subject.name, "${rise.count}", "${rise.usual}".take(4)))
        assertEquals(6, one.others.size)
        assertEquals(emptyList(), signs(quiet() + rising(3), InsightKind.K7))
        assertEquals(emptyList(), signs(quiet() + many(6) { work(2 + it, 1, "new") }, InsightKind.K7))
        assertEquals(emptyList(), signs(quiet() + many(40) { work(30 + 4 * it, 5, "login") } + many(9) { work(2 + it, 1, "login") }, InsightKind.K7))
    }

    /** insights R7: K7 is replayed every 4 weeks, against the subjects that had 4 new work items or more without the sign. */
    @Test
    fun replaysWhatRises() {
        // "login" rises 8 weeks ago, and still has as many 4 weeks later, no longer beyond chance; "search" rises 4 weeks ago, then stops.
        val login = many(6) { work(90 + 28 * it, 5, "login") } + many(5) { work(58 + it, 1, "login") } + many(5) { work(30 + it, 1, "login") }
        val search = many(6) { work(60 + 28 * it, 5, "search") } + many(5) { work(30 + it, 1, "search") }
        assertEquals(listOf(1 to 2, 0 to 1), cases(quiet() + login + search, InsightKind.K7))
        // Every 4 weeks 7 new ones, as usual: a case each time, without the sign, and never above.
        val steady = cases(quiet() + many(200) { work(1 + 4 * it, 1, "steady") }, InsightKind.K7)
        assertEquals(0 to 0, steady.first())
        assertTrue(steady.last().second > CASES_HERE && steady.last().first < steady.last().second / 2, "$steady")
    }

    /** insights R18: a theme whose work items are all in another subject is not said beside it; with the same ones, the more precise is. */
    @Test
    fun saysTheMostPreciseSubject() {
        fun both(new: Int, vararg names: String) = many(6) { work(40 + 28 * it, 5, *names) } + many(new) { work(2 + 3 * it, 1, *names) }
        fun said(items: List<InsightItem>) = signs(quiet() + items, InsightKind.K7).map { it.trend!!.subject!!.name }
        assertEquals(listOf("app:login"), said(both(6, "app", "app:login")))
        assertEquals(listOf("app"), said(both(6, "app", "app:login") + many(2) { work(3 + it, 1, "app") }))
    }

    /** The work items of two years: `reports` with so many [soon] of 30 done in 10 days, the others with 60 of 90. */
    private fun paces(soon: Int, tracker: String? = null) = many(30) { work(100 + 20 * it, if (it < soon) 10 else null, "reports", tracker = tracker) } + many(90) { work(100 + 7 * it, if (it % 3 < 2) 10 else 200, tracker = tracker) }

    /** insights R18: K8 says that the share of a subject done within 90 days is beyond chance under that of the others; not with a smaller gap, nor for 19 work items, nor when none is open. */
    @Test
    fun saysThatASubjectTakesLonger() {
        val one = signs(paces(8), InsightKind.K8).single()
        assertEquals(Slow(mapOf(null to 26), InsightSubject("theme reports", "reports", "theme: reports", true), 8, 30, 60, 90, 22), one.trend)
        assertEquals(listOf(22, 40, 12), listOf(one.concerned, one.figure, (one.trend as Slow).lost))
        assertEquals(22, one.others.size)
        assertEquals(emptyList(), signs(paces(14), InsightKind.K8))
        assertEquals(emptyList(), signs(paces(0).drop(11), InsightKind.K8))
        assertEquals(emptyList(), signs(paces(8).map { if (it.item.state == WorkItemState.OPEN) it.copy(item = it.item.copy(state = WorkItemState.CLOSED, closedAt = "${ago(1)}T08:00:00Z")) else it }, InsightKind.K8))
        // Closed without being done, they count nowhere: 8 of 8 is not slower.
        assertEquals(emptyList(), signs(paces(8).map { if (it.item.state == WorkItemState.OPEN) it.copy(item = it.item.copy(state = WorkItemState.CLOSED, closedAt = "${ago(1)}T08:00:00Z", notDelivered = true)) else it }, InsightKind.K8))
    }

    /** insights R7: K8 is replayed every year, against the subjects that were slower without being it beyond chance. */
    @Test
    fun replaysWhatTakesLonger() {
        fun years(slow: (Int) -> Boolean) = many(150) { work(100 + 10 * it, if (slow(it)) 200 else 10, "reports") } + many(300) { work(100 + 5 * it, if (it % 3 < 2) 10 else 200) }
        // 455, 820 and 1,185 days ago; 1,550 days ago, the first work item was not 90 days old.
        assertEquals(listOf(3 to 3, 0 to 0), cases(years { it % 4 != 0 }, InsightKind.K8))
        assertEquals(listOf(0 to 0, 3 to 3), cases(years { it % 5 < 2 }, InsightKind.K8))
    }

    /** insights R17: where the past is too short for a sign, HERMES knows it, and the first day on which it may be checked, when the work items known today give one. */
    @Test
    fun saysFromWhichDayItCanBeChecked() {
        fun from(items: List<InsightItem>) = tooShort(items, DAY, TRENDS).mapValues { (_, day) -> day?.let { DAY.daysUntil(it) } }
        // The first work item is 60 days old, and one in two bears the subject.
        val young = many(60) { if (it % 2 == 0) work(it + 1, 1, "reports") else work(it + 1, 1) }
        assertEquals(mapOf(InsightKind.K5 to 24, InsightKind.K6 to 300, InsightKind.K7 to 150, InsightKind.K8 to 69), from(young))
        assertEquals(mapOf(InsightKind.K8 to null), from(quiet()))
        // 9 work items of that age are too few to point out; from 10, it takes 20 to say what became of them.
        assertEquals(listOf(null, null, 160), listOf(9, 10, 20).map { open -> from(quiet() + many(open) { work(200 + it) })[InsightKind.K6] })
        assertEquals(listOf(false, true, true), listOf(9, 10, 20).map { open -> InsightKind.K6 in from(quiet() + many(open) { work(200 + it) }) })
        assertEquals(emptyMap(), from(quiet() + old(1, 9) + paces(8)))
    }

    /** insights R18: what one account opens in a burst counts neither in K5 nor in K7, and the day is said; 29 work items, or 30 in two hours, are no burst. */
    @Test
    fun leavesOutABurst() {
        val base = quiet() + growing(1)
        val minutes = many(30) { work(10, hour = "09:${10 + it}:00") }
        assertEquals(listOf(LocalDate.parse(ago(10))), (signs(base + minutes, InsightKind.K5).single().trend as Growth).bursts)
        assertEquals(signs(base, InsightKind.K5).single().figure, signs(base + minutes, InsightKind.K5).single().figure)
        fun rises(new: List<InsightItem>) = signs(quiet() + many(6) { work(40 + 28 * it, 5, "login") } + new, InsightKind.K7).map { it.figure }
        assertEquals(emptyList(), rises(many(30) { work(10, null, "login", hour = "09:${10 + it}:00") }))
        assertEquals(listOf(29), rises(many(29) { work(10, null, "login", hour = "09:${10 + it}:00") }))
        assertEquals(listOf(30), rises(many(30) { work(10, null, "login", hour = "${10 + it / 3}:${10 + it}:00") }))
        assertEquals(listOf(30), rises(many(30) { work(10, null, "login", hour = "09:${10 + it}:00", author = "person ${it % 2}") }))
    }

    /** insights R15: a sign of the whole product is one insight with the figure of each tracker; one that the whole hides is said of the trackers that show it, together. */
    @Test
    fun readsTheProductThenItsTrackers() {
        val whole = signs(quiet("app") + growing(1, tracker = "app") + quiet("lib") + growing(2, tracker = "lib"), InsightKind.K5).single()
        assertEquals(setOf<String?>("app", "lib"), whole.trackers)
        assertTrue(whole.byTracker.getValue("app") < whole.byTracker.getValue("lib"))
        // web closes more than the two others open.
        val web = many(300) { work(400 + it % 7, 316 + it, tracker = "web") }.map { one -> one.copy(item = one.item.copy(closedAt = "${ago(1 + (one.ref.number % 84).toInt())}T08:00:00Z")) }
        val alone = signs(quiet("app") + growing(1, tracker = "app") + quiet("lib") + growing(2, tracker = "lib") + web, InsightKind.K5).single()
        assertEquals(whole.trackers, alone.trackers)
        assertEquals(whole.figure, alone.figure)
        // The same theme rises in both: one insight.
        val rise = signs(quiet("app") + rising(6, tracker = "app") + quiet("lib") + rising(5, tracker = "lib"), InsightKind.K7).single()
        assertEquals(mapOf<String?, Int>("app" to 6, "lib" to 5), rise.byTracker)
    }

    /**
     * insights R15: of a tracker that is only followed, K7 alone is looked for, by what comes in there. What its team opens, closes or leaves is no sign, and hides none of the others; a work item that
     * one of theirs waits for is still waited for.
     */
    @Test
    fun readsOnlyWhatComesInWhereItFollows() {
        val followed = setOf<String?>("web")
        fun signs(items: List<InsightItem>, vararg kinds: InsightKind) = trends(items, DAY, kinds.toSet(), followed)
        fun List<InsightItem>.of(tracker: String) = map { it.copy(ref = ItemRef(tracker, it.ref.number)) }
        val growth = quiet("app") + growing(1, tracker = "app")
        // web closes more than app opens: together, nothing would grow.
        val web = many(300) { work(400 + it % 7, 316 + it, tracker = "web") }.map { one -> one.copy(item = one.item.copy(closedAt = "${ago(1 + (one.ref.number % 84).toInt())}T08:00:00Z")) }
        val alone = signs(growth + web, InsightKind.K5).single()
        assertEquals(trends(growth, DAY, setOf(InsightKind.K5)).single().trend, alone.trend)
        val theirs = (growing(3) + old(2, 30) + paces(8)).of("web")
        assertEquals(3, trends(theirs, DAY, TRENDS - InsightKind.K7).map { it.fact }.distinct().size)
        assertEquals(emptyList(), signs(quiet("app") + theirs, *(TRENDS - InsightKind.K7).toTypedArray()))
        assertEquals(mapOf<String?, Int>("app" to 6, "web" to 5), signs(quiet("app") + rising(6, tracker = "app") + quiet("web") + rising(5, tracker = "web"), InsightKind.K7).single().byTracker)
        // Of ours, one that theirs waits for is not one that nobody waits for.
        val ours = old(2, 30).of("app")
        val waits = work(20, tracker = "web").copy(blockers = listOf(ours.last().ref))
        assertEquals(listOf(30, 29), listOf(ours, ours + waits).map { signs(it, InsightKind.K6).single().figure })
        // The past cases and the time that is missing are those of ours too.
        assertEquals(trendReplays(growth, DAY, TRENDS - InsightKind.K7), trendReplays(growth + theirs, DAY, TRENDS - InsightKind.K7, followed))
        val young = many(60) { work(1 + it % 20, 1, tracker = "app") }
        assertTrue(InsightKind.K5 in tooShort(young + quiet("web"), DAY, TRENDS, followed) && InsightKind.K5 !in tooShort(young + quiet("web"), DAY, TRENDS))
        assertTrue(InsightKind.K7 !in tooShort(young + quiet("web"), DAY, TRENDS, followed))
    }

    /** insights R18: a subject is a theme or a value of a criterion that says neither a state nor a priority, written and compared as the product does; what a person said of a label wins. */
    @Test
    fun readsTheSubjectsOfAWorkItem() {
        val profile = parseProfile(PROFILE.replace("\"nearFinalStates\"", "\"themes\": {\"prefix\": \"theme::\", \"separator\": \"/\"}, \"nearFinalStates\"").replace("\"insights\"", "\"categorisation\": {\"criteria\": [\"Type=bug, enhancement\", \"State=state::\", \"Priority=priority::\"]}, \"insights\""))
        fun subjects(said: Map<String, String>, vararg labels: String) =
            insightItems(listOf(WorkItem(1, "One", WorkItemState.OPEN, "", labels = labels.toList())), profile, null, Regex("a"), Regex("b"), said = said).single().subjects.map { "${it.key}|${it.name}" }
        assertEquals(listOf("theme app:login|app:Login", "type bug|bug"), subjects(emptyMap(), "theme::app/Login", "bug", "state::ready", "priority::1", "other"))
        assertEquals(listOf("type bug|bug", "theme access|Access"), subjects(mapOf("theme::app" to "", "other" to "Access"), "theme::app", "bug", "other"))
        assertTrue(profile.namesSubjects())
        assertEquals(false, parseProfile(PROFILE).namesSubjects())
    }
}
