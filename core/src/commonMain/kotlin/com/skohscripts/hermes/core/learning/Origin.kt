package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.forecast.Readiness
import kotlinx.datetime.daysUntil

/** A figure of a release whose origin a page gives (machine-learning R66), in the order of the pages. */
enum class ReleaseFigure { PROJECTED_END, FORECAST, CHANCE, CORRECTED_DATES, CORRECTED_CHANCE }

/** What a figure of a release does not know (machine-learning R66): the first of these that applies. */
enum class NotKnown { SHIPPED_FACTORS, FEW_RELEASES, HISTORY_WAITS, CHANGES }

/** Under this many past releases, what a figure was worth says little (machine-learning R66). */
const val FEW_RELEASES = 10

/**
 * Where a [figure] comes from (machine-learning R66). Its method and its data are the numbers of the figure itself; here
 * is what it was worth: for the dates, on the past releases of their project, [dates] (one for each date it rests on, none
 * when nothing measured it yet); for the corrected chance, on those of the base, [chance]; and what it does [notKnown].
 */
class Origin(val figure: ReleaseFigure, val dates: List<Worth>, val chance: ChanceWorth?, val notKnown: NotKnown)

/** The figures that a page shows for the release of [row] with its [corrected] dates, and no other (machine-learning R66). */
fun figuresOf(row: Readiness, corrected: CorrectedDates?): List<ReleaseFigure> = listOfNotNull(
    ReleaseFigure.PROJECTED_END.takeIf { row.projectedEnd != null },
    ReleaseFigure.FORECAST.takeIf { row.forecastP50 != null },
    ReleaseFigure.CHANCE.takeIf { row.onTimeChance != null },
    ReleaseFigure.CORRECTED_DATES.takeIf { corrected != null },
    ReleaseFigure.CORRECTED_CHANCE.takeIf { corrected?.chance != null },
)

/** What the corrected chance of the release of [row] is worth (machine-learning R65); `null` without one, or when its due date is not to come. */
fun chanceWorth(row: Readiness, corrected: CorrectedDates?, past: Past): ChanceWorth? {
    val said = corrected?.chance ?: return null
    return row.dueDate?.let { row.projectedFrom.daysUntil(it) }?.takeIf { it > 0 }?.let { past.worth(said, it) }
}

/**
 * The origin of each of the [figures] of a page (machine-learning R66), the corrected ones being [shipped] when the past
 * is too short. The [past] is `null` when nothing measures the forecasts of the [project]; [waiting] says that the history
 * of some of its work items is not read yet; [chance] is what the corrected chance of the page was worth. The current
 * chance is read on the trials of the current dates, and is judged by them.
 */
fun origins(figures: List<ReleaseFigure>, past: Past?, project: BaseProject, shipped: Boolean, waiting: Boolean = false, chance: ChanceWorth? = null): List<Origin> {
    fun dates(vararg gave: (Judged) -> Int?) = gave.mapNotNull { past?.worth(project, it) }
    return figures.map { figure ->
        val worth = when (figure) {
            ReleaseFigure.PROJECTED_END -> dates({ it.case.projected })
            ReleaseFigure.FORECAST, ReleaseFigure.CHANCE -> dates({ it.case.p50 }, { it.case.p85 })
            ReleaseFigure.CORRECTED_DATES -> dates({ it.correctedP50 }, { it.correctedP85 })
            ReleaseFigure.CORRECTED_CHANCE -> emptyList()
        }
        val corrected = figure == ReleaseFigure.CORRECTED_DATES || figure == ReleaseFigure.CORRECTED_CHANCE
        val measured = if (figure == ReleaseFigure.CORRECTED_CHANCE) chance?.releases ?: 0 else worth.firstOrNull()?.releases
        Origin(
            figure, worth, chance.takeIf { figure == ReleaseFigure.CORRECTED_CHANCE },
            when {
                corrected && shipped -> NotKnown.SHIPPED_FACTORS
                measured != null && measured < FEW_RELEASES -> NotKnown.FEW_RELEASES
                waiting -> NotKnown.HISTORY_WAITS
                else -> NotKnown.CHANGES
            },
        )
    }
}
