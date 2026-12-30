package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.product.PRODUCT
import com.skohscripts.hermes.core.product.productPast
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

    /**
     * machine-learning R67: the reach says where a project looks for the past of the others: nowhere, in its product, which a project alone has not, in its
     * tracker, or in every selected project, which is the default.
     */
    @Test
    fun readsWithinItsReach() {
        val releases = delivered(app, 3, 2.0) + delivered(lib, 4, 2.0) + delivered(far, 5, 2.0)
        assertEquals(listOf(3, 3, 7, 12), Reach.entries.map { Past(releases, Selection(dates = it), setOf(app)).readBy(app).size })
        assertEquals(12, Past(releases).readBy(app).size)
        // The corrected dates of a past release are judged with what its project reads.
        val alone = Past(releases, Selection(dates = Reach.PROJECT))
        assertEquals(Past(delivered(app, 3, 2.0)).worth(app) { it.correctedP85 }, alone.worth(app) { it.correctedP85 })
    }

    /** product R38: "the projects of the product" are its trackers, whatever their address, but for those that are not selected; one that is no tracker of it reads its own past alone. */
    @Test
    fun reachesTheProduct() {
        val releases = delivered(app, 3, 2.0) + delivered(lib, 4, 2.0) + delivered(far, 5, 2.0)
        fun read(by: BaseProject, vararg unselected: String) = Past(releases, Selection(unselected.toSet(), Reach.PRODUCT), setOf(app, far)).readBy(by).size
        assertEquals(listOf(8, 8, 4, 3), listOf(read(app), read(far), read(lib), read(app, far.id)))
    }

    /**
     * product R37: the past of a tracker is completed by the rest of its product, then by the others in what is left of their bound, 5 releases
     * for a date and 30 examples for a duration, then by the public releases. Without a product, nothing changes.
     */
    @Test
    fun theProductComesFirst() {
        assertEquals(listOf(listOf(1.0, 0.75, 0.0), listOf(0.25, 0.0), listOf(1.0, 0.5)), listOf(boundedWeights(5, 2, 4, 9), boundedWeights(5, 20, 3), boundedWeights(5, 0, 10)))
        assertEquals(listOf(0.75, 0.0), boundedWeights(30, 40, 10))
        val day = LocalDate(2026, 1, 1)
        fun corrected(near: Int, elsewhere: Int, product: Set<BaseProject> = setOf(app, lib)) =
            Past(delivered(app, 4, 1.0) + delivered(lib, near, 4.0) + delivered(far, elsewhere, 9.0), product = product).run { reading.correction(releases, app, day) }
        fun said(of: Correction) = listOf(of.own, of.product, of.others, of.projects, of.trackers, of.shippedReleases)
        assertEquals(listOf(4, mapOf(lib to 2), 10, 1, 1, 0), said(corrected(2, 10)))
        assertEquals(listOf(4, mapOf(lib to 2), 1, 1, 1, 2), said(corrected(2, 1)))
        // The product fills the bound: the others teach nothing, and are not counted.
        assertEquals(listOf(4, mapOf(lib to 20), 0, 0, 0, 0), said(corrected(20, 10)))
        assertEquals(corrected(20, 0).chance { it < 5 }, corrected(20, 10).chance { it < 5 })
        // Four of nine took the usual time and five four times that, then two four times and three nine times that.
        assertEquals(listOf(44, 100, 66), listOf(corrected(20, 10).chance { it < 2 }, corrected(20, 10).chance { it < 5 }, corrected(2, 10).chance { it < 5 }))
        fun same(product: Set<BaseProject>) = corrected(3, 9, product).run { listOf(half, cautious, early, chance { it < 5 }, beside, projects, trackers) }
        assertEquals(same(emptySet()), same(setOf(app)))
    }

    /**
     * product R37, R39: a product of three trackers. The first delivered 20 releases; the young one, with 2, reads them, and is not checked yet; the last one,
     * whose releases took twenty times as long, is harmed by them and learns alone. It goes on teaching the others, comes back once the
     * first no longer teaches, and what each project brings to it is still measured. A profile of one tracker leaves nothing out.
     */
    @Test
    fun goesBackToItsOwnPast() {
        val slow = BaseProject(far.tracker, "group/slow")
        val later = LocalDate(2024, 11, 1)
        val releases = delivered(app, 20, 1.0) + (1..2).map { past(lib, it, 1.0, LocalDate(2027, 1, 1)) } + (1..20).map { past(slow, it, 20.0, later) }
        val product = setOf(app, lib, slow)
        val past = Past(releases, product = product)
        assertEquals(setOf(slow), past.reading.alone)
        assertEquals(listOf(20, Brings.HARMS), past.brought.getValue(slow).let { listOf(it.releases, it.brings) })
        assertTrue(past.brought.getValue(slow).scores!!.closer < 0)
        assertEquals(listOf(null, Brings.TOO_FEW), listOf(past.brought[app]?.brings, past.brought[lib]?.brings))
        fun read(of: Past, by: BaseProject) = of.reading.correction(of.releases, by, LocalDate(2028, 1, 1)).let { listOf(it.own, it.product, it.shippedReleases) }
        assertEquals(listOf(2, mapOf(app to 20, slow to 20), 0), read(past, lib))
        assertEquals(listOf(20, emptyMap<BaseProject, Int>(), 5), read(past, slow))
        // What its dates were worth is that of the dates shown.
        assertEquals(Past(releases, Selection(dates = Reach.PROJECT)).worth(slow) { it.correctedP85 }, past.worth(slow) { it.correctedP85 })
        assertEquals(past.brought, Past(releases, product = product).brought)
        assertEquals(listOf(app.id to Brings.HARMS), contributions(past, slow).map { it.project to it.brings }.toList().filter { it.first == app.id })
        assertEquals(listOf(20, mapOf(lib to 2), 3), read(Past(releases, Selection(setOf(app.id)), product), slow))
        // The others took as long as it did: nothing harms it.
        assertEquals(emptySet(), Past(releases.filter { it.project == slow } + delivered(app, 20, 20.0), product = product).reading.alone)
        assertEquals(emptySet(), Past(releases, Selection(dates = Reach.PROJECT), product).reading.alone)
        // Fourteen releases are too few to decide, and without a product nothing is.
        assertEquals(emptySet(), Past(releases.filterNot { it.project == slow && it.title.toInt() > 14 }, product = product).reading.alone)
        for (one in listOf(emptySet(), setOf(slow))) assertEquals(emptyMap<BaseProject, Contribution>() to emptySet(), Past(releases, product = one).run { brought to reading.alone })
    }

    /**
     * product R37: a tracker whose history is still to be read teaches nothing yet, neither to the other trackers nor to the product releases, and goes on
     * learning from its own past and from theirs. The dates that will move once it is read are those of whoever would learn from it, and its own.
     */
    @Test
    fun waitsForAWholePast() {
        val releases = delivered(app, 3, 2.0) + delivered(lib, 4, 2.0) + delivered(far, 5, 2.0)
        fun past(vararg unread: BaseProject, selection: Selection = Selection()) = Past(releases, selection, setOf(app, lib), unread.toSet())
        fun read(of: Past) = listOf(app, lib, PRODUCT).map { by -> (if (by == PRODUCT) productPast(releases, emptyList(), emptySet(), setOf(app, lib), of.reading) else of).readBy(by).groupingBy { it.project }.eachCount() }
        val all = mapOf(app to 3, lib to 4, far to 5)
        assertEquals(listOf(all, all, all), read(past()))
        assertEquals(listOf(all - lib, all, all - lib), read(past(lib)))
        assertEquals(listOf(emptySet(), setOf(lib), setOf(lib)), listOf(past(), past(lib)).map { it.reading.awaited(app) } + listOf(past(lib).reading.awaited(lib)))
        assertEquals(emptySet(), past(lib, selection = Selection(setOf(lib.id))).reading.awaited(app))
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
