package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.queues.epochDay

/** What a person answers to an insight (insights R10, R11), and [AGAIN], the "Show again" of a kind (R12). */
enum class InsightAnswer { APPLIED, LATER, USELESS, AGAIN }

/** The last [answer] to an insight (insights R11): its [kind] and its [subject], empty for a kind shown again, its [day], `YYYY-MM-DD`, and the [figure] it had. */
data class Answered(
    val kind: InsightKind,
    val subject: String,
    val answer: InsightAnswer,
    val day: String,
    val figure: Int = 0,
    val reason: String = "",
)

/** The days after which an insight put off comes back (insights R11). */
const val LATER_DAYS = 28

/** The answers that say whether a kind is followed, and the part of them that applied it, one in 5 (insights R12). */
const val ANSWERS_READ = 20
private const val ONE_IN = 5

/** True while this answer puts aside an insight that has this [figure] on [today] (insights R11): 4 weeks, or until the figure has grown by half. */
fun Answered.putsAside(figure: Int, today: String): Boolean = when (answer) {
    InsightAnswer.LATER -> epochDay(today)!! < epochDay(day)!! + LATER_DAYS
    InsightAnswer.USELESS -> figure * 2 < this.figure * 3
    InsightAnswer.APPLIED, InsightAnswer.AGAIN -> false
}

/**
 * How many of the last [ANSWERS_READ] answers applied a suggestion of [kind], when they are too few for it to stay in sight,
 * else `null` (insights R12). The [answers] come in the order they were given; those before "Show again" no longer count.
 */
fun rarelyFollowed(kind: InsightKind, answers: List<Answered>): Int? {
    val last = answers.filter { it.kind == kind }.takeLastWhile { it.answer != InsightAnswer.AGAIN }.takeLast(ANSWERS_READ)
    val applied = last.count { it.answer == InsightAnswer.APPLIED }
    return applied.takeIf { last.size == ANSWERS_READ && it * ONE_IN < ANSWERS_READ }
}
