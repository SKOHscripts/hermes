package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.forecast.releaseReadiness
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

class OriginTest {
    private val project = BaseProject("https://tracker.example/api/v4", "group/app")
    private val today = LocalDate(2026, 3, 2)
    private val samples = List(26) { 2 }

    private fun row(open: Int, due: String? = "2026-12-31") = releaseReadiness(
        (1..open).map { FlowItem(it.toLong(), release = "0.9") }, listOf(Milestone(1, "0.9", open = true, dueDate = due)), emptyList(), emptyList(), today, 2.0, samples = samples,
    ).single()

    /** Releases whose P50 gave 7 days and whose P85 gave 14, and that took 12, 13, and so on. */
    private fun past(count: Int) = Past((1..count).map { PastRelease(project, "0.$it", LocalDate(2025, 1, it), listOf(PastCase(LocalDate(2024, 12, 20), 7, 14, 6, 11 + it, Standing(8, 0, 1)))) })

    /** machine-learning R66: every figure that a page shows for a release has its origin, and a figure it does not have has none. */
    @Test
    fun everyFigureHasItsOrigin() {
        fun figures(open: Int, due: String? = "2026-12-31", past: Past? = null): List<ReleaseFigure> {
            val row = row(open, due)
            val figures = figuresOf(row, past?.let { correctedDates(row, Standing(open, 0, 1), correction(it.releases, project, today)) })
            assertEquals(figures, origins(figures, past, project, noPast = false).map { it.figure })
            return figures
        }
        assertEquals(ReleaseFigure.entries, figures(8, past = past(5)))
        assertEquals(ReleaseFigure.entries - ReleaseFigure.CORRECTED_CHANCE, figures(8, past = past(0)))
        assertEquals(listOf(ReleaseFigure.PROJECTED_END, ReleaseFigure.FORECAST, ReleaseFigure.CORRECTED_DATES), figures(8, due = null, past = past(5)))
        assertEquals(listOf(ReleaseFigure.PROJECTED_END, ReleaseFigure.FORECAST, ReleaseFigure.CHANCE), figures(8))
        assertEquals(emptyList(), figures(0, past = past(5)))
    }

    /**
     * machine-learning R66: beside the numbers of the figure itself, its origin says how often it was right on the past
     * releases of the project, and the first thing it does not know: the past of a project that has none, fewer than 10 past
     * releases, a history that is still to be read, else a change to come.
     */
    @Test
    fun givesWhatAFigureWasWorth() {
        fun of(figure: ReleaseFigure, past: Past?, waiting: Boolean = false, noPast: Boolean = false, chance: ChanceWorth? = null) =
            origins(listOf(figure), past, project, noPast, waiting, chance).single()
        // The P50 gave 7 days and the P85 14, to twelve releases that took 12 to 23.
        val forecast = of(ReleaseFigure.FORECAST, past(12))
        assertEquals(listOf(Worth(0, 12, 59, 68), Worth(3, 12, 18, 36)), forecast.dates)
        assertEquals(NotKnown.CHANGES, forecast.notKnown)
        assertEquals(NotKnown.HISTORY_WAITS, of(ReleaseFigure.FORECAST, past(12), waiting = true).notKnown)
        assertEquals(NotKnown.FEW_RELEASES, of(ReleaseFigure.FORECAST, past(9), waiting = true).notKnown)
        // The current chance is read on the same trials: it is worth what they are.
        assertEquals(forecast.dates, of(ReleaseFigure.CHANCE, past(12)).dates)
        assertEquals(NotKnown.NO_PAST, of(ReleaseFigure.CORRECTED_DATES, past(0), noPast = true).notKnown)
        val worth = ChanceWorth(9, 12, 2)
        val chance = of(ReleaseFigure.CORRECTED_CHANCE, past(12), chance = worth)
        assertEquals(worth to NotKnown.CHANGES, chance.chance to chance.notKnown)
        assertEquals(NotKnown.FEW_RELEASES, of(ReleaseFigure.CORRECTED_CHANCE, past(12), chance = ChanceWorth(3, 4, 2)).notKnown)
        val alone = of(ReleaseFigure.FORECAST, null)
        assertEquals(emptyList<Worth>() to NotKnown.CHANGES, alone.dates to alone.notKnown)
    }
}
