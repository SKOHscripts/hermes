package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.insights.InsightAnswer.AGAIN
import com.skohscripts.hermes.core.insights.InsightAnswer.APPLIED
import com.skohscripts.hermes.core.insights.InsightAnswer.LATER
import com.skohscripts.hermes.core.insights.InsightAnswer.USELESS
import com.skohscripts.hermes.core.product.ItemRef
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InsightAnswerTest {
    private fun answer(answer: InsightAnswer, kind: InsightKind = InsightKind.K1) = Answered(kind, "HOLDS #8", answer, "2026-12-01", figure = 4)

    /** insights R11: "Later" puts an insight aside for 4 weeks, whatever its figure becomes; a suggestion applied puts nothing aside. */
    @Test
    fun comesBackAfterFourWeeks() {
        assertTrue(answer(LATER).putsAside(4, "2026-12-01"))
        assertTrue(answer(LATER).putsAside(40, "2026-12-28"))
        assertFalse(answer(LATER).putsAside(4, "2026-12-29"))
        assertFalse(answer(APPLIED).putsAside(4, "2026-12-01"))
    }

    /** insights R11: "Not useful" puts an insight aside for good, until its figure has grown by half. */
    @Test
    fun neverRepeatsADismissal() {
        assertTrue(answer(USELESS).putsAside(4, "2026-12-01"))
        assertTrue(answer(USELESS).putsAside(5, "2036-12-01"))
        assertFalse(answer(USELESS).putsAside(6, "2026-12-02"))
        // Half of 3 is not a whole number: 4 is a third more, 5 is more than half.
        assertTrue(answer(USELESS).copy(figure = 3).putsAside(4, "2026-12-02"))
        assertFalse(answer(USELESS).copy(figure = 3).putsAside(5, "2026-12-02"))
    }

    /** insights R12: a kind is rarely followed when fewer than 4 of its last 20 answers applied it; not before 20, and "Show again" starts again. */
    @Test
    fun foldsAKindRarelyFollowed() {
        fun answers(applied: Int, other: Int) = List(applied) { answer(APPLIED) } + List(other) { answer(if (it % 2 == 0) LATER else USELESS) }
        assertEquals(null, rarelyFollowed(InsightKind.K1, answers(0, 19)))
        assertEquals(0, rarelyFollowed(InsightKind.K1, answers(0, 20)))
        assertEquals(3, rarelyFollowed(InsightKind.K1, answers(3, 17)))
        assertEquals(null, rarelyFollowed(InsightKind.K1, answers(4, 16)))
        // The last 20 only, those of the kind only.
        assertEquals(0, rarelyFollowed(InsightKind.K1, answers(4, 20)))
        assertEquals(null, rarelyFollowed(InsightKind.K2, answers(0, 20)))
        assertEquals(null, rarelyFollowed(InsightKind.K1, answers(0, 10) + List(10) { answer(LATER, InsightKind.K2) }))
        // Shown again, it is folded again after 20 more.
        assertEquals(null, rarelyFollowed(InsightKind.K1, answers(0, 20) + answer(AGAIN) + answers(0, 19)))
        assertEquals(0, rarelyFollowed(InsightKind.K1, answers(0, 20) + answer(AGAIN) + answers(0, 20)))
    }

    /** An insight of that [fact] about #8, or [about] others, answered on 2026-12-01: 4 weeks later is 2026-12-29, and 90 days later 2027-03-01. */
    private fun case(fact: Fact, answer: InsightAnswer = APPLIED, about: List<Long> = listOf(8), others: List<Long> = listOf(9, 10), release: OutcomeRelease? = null, key: String? = null) =
        InsightOutcome(fact, "$fact #8", answer, "2026-12-01", "What it said.", about.map { "#$it" }, others.map { "#$it" }, release, key = key)

    /** This case once the trackers, on that [day], hold these [items], and its [release] too. */
    private fun InsightOutcome.on(day: String, vararg items: InsightItem, release: ReleaseRead? = null, linked: Boolean = true): InsightOutcome {
        val known = items.associateBy { "${it.ref}" }
        return read(OutcomeRead(LocalDate.parse(day), about.mapNotNull(known::get), others.mapNotNull(known::get), linked, release, items.toList()))
    }

    private fun InsightOutcome.ended() = end?.let { Triple(it.came, it.count, it.of) }

    /** insights R13: for a fact, the change that the tracker shows within 4 weeks makes it followed, whatever was answered, and the work that waited says 90 days later whether what was hoped for came. */
    @Test
    fun saysWhatCameOfIt() {
        val waiting = arrayOf(item(9, 8), item(10, 9))
        // K1: started, done, or its link removed.
        val holds = case(Fact.HOLDS)
        assertEquals(Way.OPENED, holds.on("2026-12-10", item(8), *waiting).way)
        val started = holds.on("2026-12-10", item(8, inProgress = true), *waiting)
        assertEquals(Way.FOLLOWED to SeenChange("2026-12-10"), started.way to started.change)
        assertEquals(Way.FOLLOWED, case(Fact.HOLDS, LATER).on("2026-12-29", item(8, closed = "2026-12-28"), *waiting).way)
        assertEquals(Way.ASIDE, case(Fact.HOLDS, LATER).on("2026-12-30", item(8, closed = "2026-12-28"), *waiting).way)
        assertEquals(Way.OPENED, holds.on("2026-12-10", item(8, closed = "2026-12-09", notDelivered = true), *waiting).way)
        assertEquals(Way.FOLLOWED, holds.on("2026-12-10", item(8), item(9), item(10, 9)).way)
        assertEquals(Way.OPENED, holds.on("2026-12-10", item(8), item(9), item(10, 9), linked = false).way, "the links are not known")
        // The change is that of its first day, and the outcome is read once, after 90 days.
        assertEquals(started, started.on("2027-03-01", item(8, closed = "2026-12-12"), item(9, 8, closed = "2026-12-20"), item(10, 9)))
        val ended = started.on("2027-03-02", item(8, closed = "2026-12-12"), item(9, 8, closed = "2026-12-20"), item(10, 9))
        assertEquals(Triple(Came.AS_HOPED, 1, 2), ended.ended())
        assertEquals(ended, ended.on("2027-04-02", item(8), *waiting))
        assertEquals(Triple(Came.OTHERWISE, 0, 2), started.on("2027-03-10", item(8, closed = "2026-12-12"), item(9, 8, closed = "2027-03-05"), item(10, 9)).ended())

        // K2: the plan no longer contradicts itself, while both sides are still to do.
        val before = case(Fact.RELEASE_ENDS_BEFORE, others = listOf(9))
        assertEquals(Way.OPENED, before.on("2026-12-10", item(8, due = "2027-02-01"), item(9, 8, due = "2027-01-01")).way)
        assertEquals(Way.FOLLOWED, before.on("2026-12-10", item(8, due = "2027-02-01"), item(9, 8, due = "2027-02-01")).way)
        assertEquals(Way.OPENED, before.on("2026-12-10", item(8, due = "2027-02-01", closed = "2026-12-09"), item(9, 8, due = "2027-01-01")).way)
        assertEquals(Way.FOLLOWED, case(Fact.BLOCKER_NOT_DONE, others = listOf(9)).on("2026-12-10", item(8, closed = "2026-11-01", notDelivered = true), item(9)).way)
        val circle = case(Fact.CIRCLE, USELESS, about = listOf(8, 9), others = emptyList())
        assertEquals(Way.ASIDE, circle.on("2026-12-10", item(8, 9), item(9, 8)).way)
        assertEquals(Triple(Came.AS_HOPED, 1, 2), circle.on("2026-12-10", item(8), item(9, 8)).on("2027-03-02", item(8, closed = "2027-01-01"), item(9, 8)).ended())

        // K3: closing the copy is both the change and what was hoped for.
        val twin = case(Fact.DONE_ELSEWHERE, others = listOf(7))
        val closed = item(8, closed = "2026-12-05")
        val followed = twin.on("2026-12-06", closed).on("2027-03-02", closed)
        assertEquals(Triple(Way.FOLLOWED, Triple(Came.AS_HOPED, 1, 1), false), Triple(followed.way, followed.ended(), followed.counts))
        assertTrue(twin.copy(answer = USELESS).on("2027-03-02", item(8)).let { it.counts && it.ended() == Triple(Came.OTHERWISE, 0, 1) })

        // K6: one of them decided, then half of them.
        val old = case(Fact.NEVER_DONE, about = emptyList(), others = listOf(1, 2, 3))
        val sorted = old.on("2026-12-06", item(1, closed = "2026-12-05", notDelivered = true), item(2), item(3))
        assertEquals(SeenChange("2026-12-06", 1), sorted.change)
        assertEquals(null, sorted.on("2027-05-30", item(1, closed = "2026-12-05"), item(2), item(3)).end)
        assertEquals(Triple(Came.OTHERWISE, 1, 3), sorted.on("2027-05-31", item(1, closed = "2026-12-05"), item(2), item(3)).ended())
        assertEquals(Triple(Came.AS_HOPED, 2, 3), sorted.on("2027-05-31", item(1, closed = "2026-12-05"), item(2, due = "2027-09-01"), item(3)).ended())
    }

    private val late = OutcomeRelease("Release of 2027-01-15", "2027-01-15", "tracker project")
    private fun inIt(number: Long, closed: String? = null) = item(number, due = "2027-01-15", closed = closed)
    private fun now(vararg items: InsightItem, due: String = "2027-01-15", closed: Boolean = false, chance: Int? = null) = ReleaseRead(LocalDate.parse(due), items.toList(), closed, chance)

    /** insights R13: a K4 is followed once work left its release or its due date is later, with the chance of the end of that day; what is left on its due date says whether it was held, whatever leaves it afterwards. */
    @Test
    fun seesThatAReleaseIsFollowed() {
        val case = case(Fact.TOO_MUCH, about = emptyList(), others = listOf(1, 2, 3), release = late)
        val all = arrayOf(inIt(1), inIt(2), inIt(3))
        assertEquals(null, case.on("2026-12-02", *all, release = now(*all, chance = 24)).change)
        val moved = arrayOf(inIt(1), inIt(2), item(3))
        val first = case.on("2026-12-12", *moved, release = now(inIt(1), inIt(2), chance = 58))
        assertEquals(SeenChange("2026-12-12", 1, chance = 58), first.change)
        // The figures are those of the end of the day.
        assertEquals(SeenChange("2026-12-12", 2, chance = 71), first.on("2026-12-12", inIt(1), item(2), item(3), release = now(inIt(1), chance = 71)).change)
        assertEquals(first.change, first.on("2026-12-13", inIt(1), item(2), item(3), release = now(inIt(1), chance = 71)).change)

        val done = arrayOf(inIt(1, "2027-01-10"), inIt(2, "2027-01-14"))
        assertEquals(null, first.on("2027-01-15", *done, release = now(*done)).end)
        assertEquals(OutcomeEnd("2027-01-16", Came.AS_HOPED, on = "2027-01-14"), first.on("2027-01-16", *done, release = now(*done)).end)
        assertEquals(OutcomeEnd("2027-01-14", Came.AS_HOPED, on = "2027-01-14"), first.on("2027-01-14", *done, release = now(*done, closed = true)).end, "its milestone is closed")
        // One done after the due date was left on it; so was one that is still to do.
        assertEquals(OutcomeEnd("2027-02-01", Came.OTHERWISE, 2, on = "2027-01-20"), case.copy(answer = LATER).on("2027-02-01", release = now(inIt(1, "2027-01-20"), inIt(2), inIt(3, "2027-01-10"))).end)
        val missed = first.on("2027-01-16", *moved, release = now(inIt(1, "2027-01-10"), inIt(2)))
        assertEquals(Triple(Came.OTHERWISE, 1, 0), missed.ended())
        assertEquals(missed, missed.on("2027-01-17", *done, release = now(*done)))
    }

    /** insights R13: a release put off is judged on the due date it had when that was seen, not on a later one; after the first due date, nothing is following any more, and one put aside is judged on the first. */
    @Test
    fun keepsTheDueDateOfTheChange() {
        val aside = case(Fact.TOO_MUCH, LATER, about = emptyList(), others = listOf(1), release = late)
        val putOff = aside.on("2026-12-12", inIt(1), release = now(inIt(1), due = "2027-02-15", chance = 85))
        assertEquals(Way.FOLLOWED to SeenChange("2026-12-12", 0, "2027-02-15", 85), putOff.way to putOff.change)
        assertEquals("2027-02-15", "${putOff.until}")
        assertEquals(null, putOff.on("2027-02-15", inIt(1), release = now(inIt(1), due = "2027-06-30")).end)
        assertEquals(Came.OTHERWISE, putOff.on("2027-02-16", inIt(1), release = now(inIt(1), due = "2027-06-30")).end!!.came)
        // Put off after 4 weeks, it was put aside.
        val slipped = aside.on("2027-01-14", inIt(1), release = now(inIt(1), due = "2027-02-15"))
        assertEquals(Way.ASIDE, slipped.way)
        assertEquals(Triple(Came.OTHERWISE, 1, 0), slipped.on("2027-01-16", inIt(1), release = now(inIt(1), due = "2027-02-15")).ended())
        // An answer of 10 days before the due date: nothing follows it after that date.
        val soon = aside.copy(release = late.copy(due = "2026-12-11"))
        assertEquals(Way.FOLLOWED, soon.on("2026-12-11", inIt(1), release = now(inIt(1), due = "2027-02-15")).way)
        assertEquals(Way.ASIDE, soon.on("2026-12-12", inIt(1), release = now(inIt(1), due = "2027-02-15")).way)
    }

    /** insights R13: the statement of a K5, a K7, a K8 or a K10 is read again as its replay does, over the weeks that followed the answer, and what was hoped for is that it did not come true; its list was opened, never followed. */
    @Test
    fun saysWhatCameOfATrend() {
        var number = 100L
        fun opened(day: String, closed: String? = null, about: String = "login") =
            item(++number, created = "${day}T08:00:00Z", closed = closed).copy(subjects = listOf(InsightSubject(themeKey(about), about, "theme: $about", theme = true)))
        val before = (0 until 14).map { opened("${LocalDate.fromEpochDays(LocalDate(2026, 5, 8).toEpochDays() + 13 * it)}", closed = "2026-11-20") }
        val some = before + opened("2026-12-10") + opened("2026-12-20", "2026-12-22")

        val grows = case(Fact.GROWS, about = emptyList(), others = emptyList())
        assertEquals(null, grows.on("2027-02-23", *some.toTypedArray()).end)
        val more = grows.on("2027-02-24", *some.toTypedArray())
        assertEquals(Triple(Way.OPENED, Triple(Came.OTHERWISE, 2, 1), true), Triple(more.way, more.ended(), more.counts))
        assertEquals(Triple(Came.AS_HOPED, 2, 2), grows.on("2027-02-24", *(some + item(1, created = "2026-01-01", closed = "2027-01-05")).toTypedArray()).ended())

        val rises = case(Fact.RISES, USELESS, about = emptyList(), others = emptyList(), key = themeKey("login"))
        assertEquals(null, rises.on("2026-12-29", *some.toTypedArray()).end)
        val usual = rises.on("2026-12-30", *some.toTypedArray()).end!!
        assertEquals(Came.AS_HOPED to 2, usual.came to usual.count)
        assertEquals(14 * 28 / 182.0, usual.usual!!, 0.001)
        assertEquals(Came.OTHERWISE, rises.on("2026-12-30", *(some + opened("2026-12-21")).toTypedArray()).end!!.came)
        assertEquals(null, rises.copy(key = themeKey("other")).on("2026-12-30", *some.toTypedArray()).end)

        // 3 work items a week, and the 3 weeks before the answer without any: 12 in 4 weeks are the usual number.
        val paced = (4..40).flatMap { week -> (0..2).map { one -> LocalDate.fromEpochDays(LocalDate(2026, 12, 1).toEpochDays() - 7 * week + 1 + one) } }.map { opened("$it", closed = "$it") }
        val drops = case(Fact.DROPS, about = emptyList(), others = emptyList())
        fun after(times: Int) = paced + List(times) { opened("2026-12-10", closed = "2026-12-29") }
        assertEquals(null, drops.on("2026-12-29", *after(11).toTypedArray()).end)
        assertEquals(Triple(Came.OTHERWISE, 11, 12), drops.on("2026-12-30", *after(11).toTypedArray()).ended())
        assertEquals(Triple(Came.AS_HOPED, 12, 12), drops.on("2026-12-30", *after(12).toTypedArray()).ended())
        assertEquals(Way.OPENED, drops.on("2026-12-30", *after(12).toTypedArray()).way)

        // A year and 90 days: 2028-02-29.
        val slow = case(Fact.SLOW, about = emptyList(), others = emptyList(), key = themeKey("login"))
        val year = (1..5).map { opened("2027-0$it-01", if (it < 3) "2027-0${it + 1}-01" else "2028-01-01") } + (1..5).map { opened("2027-0$it-02", if (it < 5) "2027-0${it + 1}-01" else null, "reports") }
        assertEquals(null, slow.on("2028-02-29", *year.toTypedArray()).end)
        assertEquals(Triple(Came.OTHERWISE, 40, 80), slow.on("2028-03-01", *year.toTypedArray()).ended())
        assertEquals(Triple(Came.AS_HOPED, 80, 40), slow.copy(key = themeKey("reports")).on("2028-03-01", *year.toTypedArray()).ended())
    }

    /** insights R13: a button whose change is not seen within 4 weeks, a work that waited put off too, and what is no longer there count on neither side; the others are counted by kind and by what was made of the suggestion. */
    @Test
    fun countsOnNeitherSide() {
        val pressed = case(Fact.HOLDS)
        assertEquals(null, pressed.on("2026-12-29", item(8), item(9, 8)).end)
        val unseen = pressed.on("2026-12-30", item(8), item(9, 8))
        assertEquals(Came.UNSEEN, unseen.end!!.came)
        val put = case(Fact.BLOCKER_POSTPONED, others = listOf(9)).on("2026-12-10", item(8, postponed = "later"), item(9, 8, postponed = "later"))
        assertEquals(Way.FOLLOWED to Came.PUT_OFF, put.way to put.end!!.came)
        val gone = case(Fact.HOLDS, USELESS)
        assertEquals(null, gone.on("2027-03-29").end, "a tracker that is not read today may be tomorrow")
        val unknown = gone.on("2027-03-30")
        assertEquals(Came.UNKNOWN, unknown.end!!.came)
        val release = case(Fact.TOO_MUCH, LATER, about = emptyList(), others = listOf(1), release = late)
        assertEquals(null, release.on("2027-02-12").end)
        assertEquals(Came.UNKNOWN, release.on("2027-02-13").end!!.came)
        assertEquals(Came.UNKNOWN, release.on("2027-01-16", item(1), release = now()).end!!.came, "nothing was done in it")

        val held = case(Fact.HOLDS, LATER).on("2027-03-02", item(8), item(9, 8, closed = "2027-01-01"), item(10))
        val missed = held.copy(answer = APPLIED, change = SeenChange("2026-12-10"), end = held.end!!.copy(came = Came.OTHERWISE))
        val all = listOf(unseen, put, unknown, held, missed, missed.copy(end = held.end), missed)
        assertEquals(mapOf(Way.ASIDE to Right(1, 1), Way.FOLLOWED to Right(1, 3)), tally(all, InsightKind.K1))
        assertEquals(emptyMap(), tally(all, InsightKind.K2))
    }
}
