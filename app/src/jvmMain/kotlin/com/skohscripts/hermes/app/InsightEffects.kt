package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.insights.BY_EFFECT
import com.skohscripts.hermes.core.insights.Effect
import com.skohscripts.hermes.core.insights.Insight
import com.skohscripts.hermes.core.insights.InsightItem
import com.skohscripts.hermes.core.learning.Change
import com.skohscripts.hermes.core.learning.releaseEnd
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.storage.LocalStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.time.Duration
import kotlin.time.TimeSource

/** The work items [out] that a suggestion takes out of a [release] of its [tracker]. */
private data class Leaving(val tracker: String?, val release: String, val out: Set<ItemRef>)

private fun Insight.leavings(): Map<Leaving, List<InsightItem>> = leaving.entries.associate { (release, items) -> Leaving(release.first, release.second, items.map { it.ref }.toSet()) to items }

/**
 * What the suggestions of the facts change to the releases of the [trackers] (insights § What a suggestion changes to a release), by the trials that "What if" of the
 * page of a release runs. They are computed in the background, in [limit] at most, on what [read] gives, and kept until the cache of [store], the day or the past of
 * the releases changes (insights R5).
 */
internal class Effects(private val trackers: List<Reached>, private val store: LocalStore, private val limit: Duration, private val today: () -> LocalDate, private val read: suspend () -> ItemsRead) {
    private val computing = Mutex()

    /** What the last computation was asked, and what it gave: `null` for what the trials could not say, nothing for a release without a date to come. */
    @Volatile
    private var last: Pair<List<Any?>, Map<Leaving, Effect?>>? = null

    /** What the last computation gave, to be told from the next one. */
    fun now(): Any? = last

    /** Computes what the suggestions of these [insights] change, when something has changed since. */
    suspend fun compute(insights: List<Insight>) = computing.withLock {
        val asking = insights.flatMap { it.leavings().entries }.associate { it.key to it.value }
        val asked = listOf(store.changes, today(), asking.keys) + trackers.map { it.record?.past }
        if (last?.first == asked) return@withLock
        val effects = mutableMapOf<Leaving, Effect?>()
        val start = TimeSource.Monotonic.markNow()
        val day = kotlinx.datetime.LocalDate.parse("${today()}")
        val items = if (asking.isEmpty()) emptyMap() else read().items
        var failure: Throwable? = null
        for (of in trackers) {
            val those = asking.filterKeys { it.tracker == of.name }.takeIf { it.isNotEmpty() && Part.RELEASES in of.profile.deliveryTracker.parts } ?: continue
            runCatching {
                val known = items.getValue(of)
                val releases by lazy { store.releasesOf(of, known.map { it.item }, day) }
                val learned = Learned(of.record?.project, of.record?.past)
                withContext(Dispatchers.Default) {
                    for ((one, out) in those) {
                        effects[one] = null
                        if (start.elapsedNow() >= limit) continue
                        val row = releases.rows.firstOrNull { it.release == one.release && it.milestone?.open != false }
                        val dates = row?.let { learned.corrected(releases, it) }
                        val end = row?.let { releaseEnd(it, dates) }
                        if (end == null) effects -= one
                        else effects[one] = Effect(
                            of.name, one.release, row.dueDate, known.leftIn(one.release).map { it.ref }.toSet(), out, end,
                            releases.scenario(row, end, dates?.correction, Change(one.out.map { it.number }.toSet())).end, day, of.profile.holidays(day),
                        )
                    }
                }
            }.onFailure { if (it is CancellationException) throw it else failure = it }
        }
        last = asked to effects
        failure?.let { throw it }
    }

    /** This insight with what its suggestion changes, of several releases the heaviest one, as long as it [stands]. */
    suspend fun weigh(one: Insight, stands: suspend (Effect) -> Boolean): Insight {
        val known = last?.second.orEmpty()
        val own = one.leavings().keys.filter { it in known }
        val effect = own.mapNotNull { known[it] }.filter { stands(it) }.minWithOrNull(BY_EFFECT)
        return if (own.isEmpty()) one else one.copy(effect = effect, unweighed = effect == null && own.any { known[it] == null })
    }
}
