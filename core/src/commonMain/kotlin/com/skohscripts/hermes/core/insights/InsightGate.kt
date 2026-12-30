package com.skohscripts.hermes.core.insights

import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The past cases from which a project measures a kind, or its control, by itself (insights R8). */
const val CASES_HERE = 20

/** The normal quantile of an interval at 95 %. */
private const val AT_95 = 1.96

/** How often a statement was right (insights R7): [right] times of [cases]. */
data class Right(val right: Int, val cases: Int) {
    /** The same, said for 100 cases (insights R8). */
    val of100: Right get() = Right((right * 100.0 / cases).roundToInt(), 100)

    /** The interval at 95 % of its share (Wilson): it stays between 0 and 1, and holds for few cases. */
    internal val interval: ClosedFloatingPointRange<Double> get() {
        val square = AT_95 * AT_95
        val share = right.toDouble() / cases
        val middle = share + square / (2 * cases)
        val half = AT_95 * sqrt(share * (1 - share) / cases + square / (4.0 * cases * cases))
        return (middle - half) / (1 + square / cases)..(middle + half) / (1 + square / cases)
    }
}

/** A past case on which a kind is replayed (insights R7): whether its [sign] was there, and whether what it says [came] true. */
data class Replay(val sign: Boolean, val came: Boolean)

/**
 * What a kind that predicts was worth (insights R7, R8): how often it was right with its [sign], and how often the same statement was
 * without it, its [control]. Each was measured on the past of the project, [signHere] and [controlHere], or on public projects.
 */
data class Reliability(val sign: Right, val control: Right, val signHere: Boolean = false, val controlHere: Boolean = false) {
    val oftenRight: Boolean get() = 2 * sign.right >= sign.cases

    /** The gate (insights R7): right once in two or more, and more often than the control, the whole interval at 95 % of the difference being above 0 (Newcombe). */
    val passes: Boolean get() {
        val (with, without) = sign.right.toDouble() / sign.cases to control.right.toDouble() / control.cases
        val (down, up) = with - sign.interval.start to control.interval.endInclusive - without
        return oftenRight && with - without - sqrt(down * down + up * up) > 0
    }
}

/** What a kind was worth on the [past] of a project (insights R8): from [CASES_HERE] cases with the sign, then as many without; else what the [public] projects say. */
fun reliability(past: List<Replay>, public: Reliability): Reliability {
    val (with, without) = past.partition { it.sign }.toList().map { cases -> Right(cases.count { it.came }, cases.size) }
    if (with.cases < CASES_HERE) return public
    return if (without.cases < CASES_HERE) Reliability(with, public.control, signHere = true) else Reliability(with, without, signHere = true, controlHere = true)
}
