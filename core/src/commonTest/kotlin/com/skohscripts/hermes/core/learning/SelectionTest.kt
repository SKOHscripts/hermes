package com.skohscripts.hermes.core.learning

import kotlin.math.round
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

class SelectionTest {
    private val app = BaseProject("https://tracker.example/api/v4", "group/app")
    private val lib = BaseProject("https://tracker.example/api/v4", "group/lib")
    private val far = BaseProject("https://other.example:8443/api/v4", "group/app")
    private val start = LocalDate(2024, 1, 1)

    /** The release [number] of [project], ten days after the one before, which took [miss] times 28 days, about what such a release usually takes. */
    private fun past(project: BaseProject, number: Int, miss: Double, from: LocalDate = start): PastRelease {
        val day = from.plus(10 * number, DateTimeUnit.DAY)
        val took = round(28 * miss).toInt()
        return PastRelease(project, "$number", day.plus(took, DateTimeUnit.DAY), listOf(PastCase(day, 28, 42, 22, took, Standing(8, 0, 1))))
    }

    private fun delivered(project: BaseProject, count: Int, miss: Double): List<PastRelease> = (1..count).map { past(project, it, miss) }

    /**
     * machine-learning R67: an unselected project teaches nothing to the others, neither for the correction nor for what a chance
     * was worth (R65), and goes on learning from its own past and from theirs. It is named by the host of its tracker, with its
     * port, and its path, as two trackers may hold the same one.
     */
    @Test
    fun anUnselectedProjectTeachesNothing() {
        val releases = delivered(app, 8, 2.0) + delivered(lib, 9, 2.0) + delivered(far, 10, 2.0)
        val past = Past(releases, Selection(setOf("tracker.example/group/lib")))
        fun read(project: BaseProject) = past.readBy(project).groupingBy { it.project }.eachCount()
        assertEquals(mapOf(app to 8, far to 10), read(app))
        assertEquals(mapOf(app to 8, lib to 9, far to 10), read(lib))
        assertEquals(listOf("tracker.example/group/app", "other.example:8443/group/app"), listOf(app, far).map { it.id })
        // Those that started once a release of their project had ended, the only ones with a chance: from the seventh on.
        fun chances(selection: Selection) = Past(releases, selection).worth(app, 100, 10_000).releases
        assertEquals(listOf(9, 6), listOf(chances(Selection()), chances(past.selection)))
    }

    /** machine-learning R67: the reach says where a project looks for the past of the others: nowhere, in its tracker, or in every selected project, which is the default. */
    @Test
    fun readsWithinItsReach() {
        val releases = delivered(app, 3, 2.0) + delivered(lib, 4, 2.0) + delivered(far, 5, 2.0)
        assertEquals(listOf(3, 7, 12), Reach.entries.map { Past(releases, Selection(dates = it)).readBy(app).size })
        assertEquals(12, Past(releases).readBy(app).size)
        // The corrected dates of a past release are judged with what its project reads.
        val alone = Past(releases, Selection(dates = Reach.PROJECT))
        assertEquals(Past(delivered(app, 3, 2.0)).worth(app) { it.correctedP85 }, alone.worth(app) { it.correctedP85 })
    }

    /**
     * machine-learning R68: a project whose releases went as far beyond their forecasts as those of the project makes its dates
     * closer and helps; one that went twenty times as far harms. The same past gives the same figures. The projects are the 10 with
     * the most delivered releases.
     */
    @Test
    fun saysWhatAProjectBrings() {
        val before = LocalDate(2019, 1, 1)
        fun taught(by: BaseProject, miss: Double, count: Int = 6) = (1..count).map { past(by, it, miss, before) }
        fun measured(others: List<PastRelease>, own: Int = 20) = contributions(Past(delivered(app, own, 2.0) + others), app).toList()
        val alike = measured(taught(lib, 2.0)).single()
        assertEquals(listOf(lib.id, 20, Brings.HELPS), listOf(alike.project, alike.releases, alike.brings))
        assertTrue(alike.scores!!.run { with < without && low <= with - without && with - without <= high && closer > 0 }, "$alike")
        val noise = measured(taught(far, 40.0)).single()
        assertEquals(Brings.HARMS, noise.brings, "$noise")
        assertTrue(noise.scores!!.closer < 0)
        assertEquals(noise, measured(taught(far, 40.0)).single())
        assertEquals(Brings.NOTHING, Contribution("x", 20, Scores(0.5, 0.5, -0.1, 0.1)).brings)
        val many = (1..12).flatMap { taught(BaseProject(lib.tracker, "group/$it"), 2.0, it) }
        assertEquals((12 downTo 3).map { "tracker.example/group/$it" }, measured(many).map { it.project })
        // Ten projects compared share the chance to be wrong that one has alone: the interval of the first is wider among them.
        fun width(others: List<PastRelease>) = contributions(Past((1..20).map { past(app, it, if (it % 3 == 0) 4.0 else 1.0) } + others), app).first().scores!!.run { high - low }
        val first = BaseProject(lib.tracker, "group/12")
        val silent = (1..9).map { past(BaseProject(far.tracker, "group/$it"), 400, 1.0) }
        assertTrue(width(taught(first, 40.0, 12) + silent) > width(taught(first, 40.0, 12)))
        // Without the project itself, nor what is out of its reach.
        assertEquals(emptyList(), contributions(Past(delivered(app, 20, 2.0) + taught(lib, 2.0), Selection(setOf(lib.id))), app).toList())
    }

    /**
     * machine-learning R68: a release counts from the day when the other project had delivered one; under 15 of them, there are too
     * few cases to give a score.
     */
    @Test
    fun countsTheReleasesThatAProjectCouldTeach() {
        // Known from the end of its release, 56 days after the 10th of the project started.
        val late = past(lib, 10, 2.0)
        fun measured(own: Int) = contributions(Past(delivered(app, own, 2.0) + late), app).single()
        assertEquals(listOf(14, 15), listOf(29, 30).map { measured(it).releases })
        assertNull(measured(29).scores)
        assertEquals(Brings.TOO_FEW, measured(29).brings)
        assertTrue(measured(30).scores != null)
    }
}
