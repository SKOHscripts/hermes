package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.dependencies.BlockerStatus
import com.skohscripts.hermes.core.queues.AnomalyKind
import com.skohscripts.hermes.core.queues.Initiative
import com.skohscripts.hermes.core.queues.InitiativePlan
import com.skohscripts.hermes.core.queues.PlanItem
import com.skohscripts.hermes.core.queues.PlanSource
import com.skohscripts.hermes.core.queues.Queue
import com.skohscripts.hermes.core.queues.QueueRules
import com.skohscripts.hermes.core.queues.WaitingKind
import com.skohscripts.hermes.core.queues.initiativePlan
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TODAY = "2026-03-18"

private val APP = QueueRules(mapOf(Queue.DEVELOPMENT to listOf("doing"), Queue.NEXT_TO_START to listOf("ready")), nearFinalStates = listOf("review"))
private val LIB = QueueRules(mapOf(Queue.DEVELOPMENT to listOf("wip"), Queue.NEXT_TO_START to listOf("todo", "review")), nearFinalStates = listOf("merged"), dueSoonDays = 0)

class CommonScaleTest {
    private fun source(name: String, rules: QueueRules, vararg items: PlanItem, ranks: List<Int> = emptyList(), initiatives: List<Initiative> = emptyList(), otherWeight: Int = 1, limit: Int = 0) =
        PlanSource(items.toList(), rules, ":", initiatives, otherWeight, limit, name, ranks)

    private fun plan(vararg sources: PlanSource): InitiativePlan = initiativePlan(onCommonScale(sources.toList()), TODAY)

    private fun far(tracker: String, number: Long, status: BlockerStatus = BlockerStatus.OPEN) = FarItem("https://$tracker.example.org/$number", status = status, ref = ItemRef(tracker, number))

    /** The names of the work items of a plan of app, lib and site. */
    private fun named(keys: Iterable<Long>) = keys.map { "${listOf("app", "lib", "site")[placeOf(it)]}#${numberOf(it)}" }

    private fun InitiativePlan.lines(queue: Queue) = named(queues.firstOrNull { it.queue == queue }?.lines.orEmpty().map { it.line.item })

    /** product R14: each work item is in the queue that its own tracker gives its state, near-final ones first; the same word may say two things, and what a profile cannot tell is missing in its tracker only. */
    @Test
    fun comparesTheQueues() {
        val plan = plan(
            source("app", APP, PlanItem(1, workflowState = "doing"), PlanItem(2, workflowState = "review"), PlanItem(3), PlanItem(4, workflowState = "todo")),
            source(
                "lib", LIB.copy(withoutState = Queue.NEXT_TO_START, untold = setOf(AnomalyKind.NO_PRIORITY)),
                PlanItem(1, workflowState = "wip"), PlanItem(2, workflowState = "review"), PlanItem(3), PlanItem(4, workflowState = "merged"),
            ),
        )
        assertEquals(
            listOf(
                Queue.ALMOST_FINISHED to listOf("app#2", "lib#4"), Queue.DEVELOPMENT to listOf("app#1", "lib#1"), Queue.NEXT_TO_START to listOf("lib#2", "lib#3"),
                Queue.OTHER_STATES to listOf("app#4"), Queue.TO_QUALIFY to listOf("app#3"),
            ),
            plan.queues.map { it.queue to plan.lines(it.queue) },
        )
        assertEquals(
            listOf(AnomalyKind.IN_PROGRESS_WITHOUT_ASSIGNEE to listOf("app#1", "lib#1"), AnomalyKind.NO_STATE to listOf("app#3"), AnomalyKind.NO_PRIORITY to listOf("app#1", "app#2", "app#3", "app#4")),
            plan.anomalies.map { it.kind to named(it.items) },
        )
    }

    /** product R15: the priorities compare by their rank, that of the scale or the one that the profile gives; without priority, whatever the reason, a work item comes last; one tracker alone keeps its own scale. */
    @Test
    fun comparesTheRanks() {
        fun item(number: Long, priority: Int?, due: String? = null) = PlanItem(number, workflowState = "ready", priority = priority, dueDate = due)
        val app = source("app", APP.copy(dueSoonDays = 0), item(1, 1), item(2, 2), item(3, 3), item(4, 4), item(5, null))
        fun lib(ranks: List<Int>) = source("lib", APP.copy(dueSoonDays = 0), item(1, 1), item(2, 2, due = "2026-05-01"), ranks = ranks)
        val site = source("site", APP.copy(dueSoonDays = 0), item(1, null), item(2, null))
        assertEquals(listOf("app#1", "lib#1", "lib#2", "app#2", "app#3", "app#4", "app#5", "site#1", "site#2"), plan(app, lib(emptyList()), site).lines(Queue.NEXT_TO_START))
        assertEquals(listOf("app#1", "lib#1", "app#2", "lib#2", "app#3", "app#4", "app#5", "site#1", "site#2"), plan(app, lib(listOf(1, 3)), site).lines(Queue.NEXT_TO_START))
        // Of one rank, the next rule decides: a due date. Alone, the tracker has two priorities again.
        assertEquals(listOf("lib#2", "app#1", "lib#1"), plan(source("app", APP, item(1, 1)), lib(listOf(1, 1))).lines(Queue.NEXT_TO_START))
        assertEquals(listOf(1L, 2L), plan(lib(listOf(1, 1))).queues.single().lines.map { it.line.item })
    }

    /** product R45: a blocker of another tracker of the list is one like the others: it takes the urgency, it puts what waits for it after unblocking, and it may close a circle; one that the list does not hold stays elsewhere. */
    @Test
    fun waitsForAnotherTracker() {
        val outside = FarItem("https://elsewhere.example.org/9")
        val app = source(
            "app", APP,
            PlanItem(1, workflowState = "ready", priority = 3), PlanItem(2, workflowState = "ready", priority = 2, unblocksElsewhere = listOf(far("lib", 2), far("site", 7))),
            PlanItem(3, blocked = true, blockedElsewhere = listOf(far("lib", 3))), PlanItem(4, blocked = true, blockedElsewhere = listOf(far("site", 40, BlockerStatus.UNREAD), outside)),
        )
        val lib = source(
            "lib", LIB,
            PlanItem(1, workflowState = "todo", priority = 1), PlanItem(2, blocked = true, priority = 1, blockedElsewhere = listOf(far("app", 2))),
            PlanItem(3, blocked = true, blockedElsewhere = listOf(far("app", 3))), PlanItem(4, blocked = true, blockedBy = listOf(2)),
        )
        val plan = plan(app, lib)
        assertEquals(listOf("app#2", "lib#1", "app#1"), plan.lines(Queue.NEXT_TO_START))
        val first = plan.queues.first().lines.first().line
        assertEquals(listOf("lib#2") to listOf("lib#2"), named(first.unblocks) to named(listOfNotNull(first.inheritsFrom)))
        // Named once: the other tracker is not in the list.
        assertEquals(listOf(far("site", 7)), first.unblocksElsewhere)
        assertEquals(listOf("lib#2", "lib#4"), plan.lines(Queue.AFTER_UNBLOCKING))
        assertEquals(listOf(listOf("app#2"), listOf("lib#2")), plan.queues.last().lines.map { named(it.blockedBy) })
        val (circles, others) = plan.waiting.map { it.group }.partition { it.kind == WaitingKind.CIRCLE }
        assertEquals(listOf(listOf("app#3", "lib#3")), circles.map { named(it.items) })
        assertEquals(setOf(far("site", 40, BlockerStatus.UNREAD), outside), others.map { it.elsewhere }.toSet())
        // A blocker that is almost finished in the words of its own tracker blocks nothing.
        val finished = plan(source("app", APP, PlanItem(1, workflowState = "review")), source("lib", LIB, PlanItem(1, blocked = true, blockedElsewhere = listOf(far("app", 1)))))
        assertEquals(listOf("lib#1"), named(finished.anomalies.single { it.kind == AnomalyKind.BLOCKED_STATE_WITHOUT_BLOCKER }.items))
    }

    /** product R45: work items that every rule leaves equal follow the order of the trackers, then their number, also for the one that an urgency comes from; a request that two trackers wait for is one group. */
    @Test
    fun keepsTheOrderOfTheTrackers() {
        val items = listOf(PlanItem(9, workflowState = "ready"), PlanItem(3, workflowState = "ready"), PlanItem(5, blocked = true, requestBlockers = listOf(101))).toTypedArray()
        val plan = plan(source("app", APP, *items), source("lib", APP, *items))
        assertEquals(listOf("app#3", "app#9", "lib#3", "lib#9"), plan.lines(Queue.NEXT_TO_START))
        val group = plan.waiting.single().group
        assertEquals(Triple(WaitingKind.REQUEST, 101L, listOf("app#5", "lib#5")), Triple(group.kind, group.blocker, named(group.items)))
    }

    /** product R45: the list takes the largest limit, or none when one tracker has none; an initiative covers the themes of its tracker only, by its rank then by the order of the trackers, and the other themes have the weights of all. */
    @Test
    fun sharesTheListBetweenTheInitiativesOfEachTracker() {
        fun items(theme: String) = (1L..4L).map { PlanItem(it, workflowState = "ready", themes = listOf(theme)) }.toTypedArray()
        fun app(limit: Int) = source("app", APP, *items("core"), initiatives = listOf(Initiative("Other", listOf("other"), 1), Initiative("Heart", listOf("core"), 2)), otherWeight = 2, limit = limit)
        fun lib(limit: Int) = source("lib", APP, *items("core"), initiatives = listOf(Initiative("Lib", listOf("shapes"), 1)), otherWeight = 1, limit = limit)
        val plan = plan(app(2), lib(3))
        assertEquals(listOf("Other", "Lib", "Heart"), plan.initiatives.map { it.name })
        assertEquals(listOf(1, 1, 2, 3), plan.shares.map { it.weight })
        // The theme "core" of lib is in no initiative.
        val queue = plan.queues.single()
        assertEquals(listOf(2 to 4, null to 4), queue.byInitiative.map { it.initiative to it.count })
        assertEquals(Triple(3, 3, 5), Triple(plan.queueLimit, queue.lines.size, queue.cut.size))
        assertEquals(0 to 8, plan(app(2), lib(0)).let { it.queueLimit to it.queues.single().lines.size })
    }

    /** product R45: an initiative on a subject covers the work items of every tracker that take part in it, whoever's settings hold it; one on a theme of that name stays in its tracker; the first in rank takes a work item of two. */
    @Test
    fun coversASubjectInEveryTracker() {
        fun items(vararg subjects: String?) = subjects.mapIndexed { index, subject -> PlanItem(index + 1L, workflowState = "ready", themes = listOfNotNull(subject), subjects = listOfNotNull(subject)) }.toTypedArray()
        val lib = source("lib", APP, *items("search", "core", null))
        fun covered(vararg initiatives: Initiative) = plan(source("app", APP, *items("search", "core"), initiatives = initiatives.toList()), lib).queues.single().lines
            .groupBy({ it.initiative }, { named(listOf(it.line.item)).single() }).mapValues { it.value.sorted() }
        assertEquals(mapOf(0 to listOf("app#1"), null to listOf("app#2", "lib#1", "lib#2", "lib#3")), covered(Initiative("Find", listOf("search"), 1)))
        assertEquals(mapOf(0 to listOf("app#1", "lib#1"), null to listOf("app#2", "lib#2", "lib#3")), covered(Initiative("Find", emptyList(), 1, listOf(" Sé-arch"))))
        assertEquals(
            mapOf(0 to listOf("app#2", "lib#2"), 1 to listOf("app#1", "lib#1"), null to listOf("lib#3")),
            covered(Initiative("Heart", listOf("core"), 1, listOf("core")), Initiative("All", listOf("core"), 1, listOf("search", "core"))),
        )
    }

    /** product R45, R2: on 500 products of three trackers drawn at random, every open work item is in the list once, a line of "After unblocking" stands under all that it waits for and any other one under what it waits for in its queue but behind a circle, whatever the trackers, and a tracker alone has the plan that it has without a product. */
    @Test
    fun holdsEveryWorkItemOnce() {
        val names = listOf("app", "lib", "site")
        val states = listOf("review", "doing", "ready", "ready", "custom", null)
        var across = 0
        val above = mutableListOf<String>()
        for (seed in 1..500) {
            val random = Random(seed)
            val drawn = names.associateWith { (1L..random.nextLong(3, 9)).toList() }
            val open = names.associateWith { name -> drawn.getValue(name).associateWith { random.nextInt(10) > 0 } }
            val state = names.associateWith { name -> drawn.getValue(name).associateWith { states.random(random) } }
            // Lifted as the links of the product say it: closed, or near-final.
            fun waits(name: String, number: Long) = open.getValue(name).getValue(number) && state.getValue(name).getValue(number) != "review"
            val links = names.associateWith { name ->
                drawn.getValue(name).associateWith { number -> List(random.nextInt(3)) { names.random(random).let { it to drawn.getValue(it).random(random) } }.distinct().filter { it != name to number } }
            }
            fun ahead(ref: String): List<String> = ref.split('#').let { (name, number) -> links.getValue(name).getValue(number.toLong()) }.filter { (of, blocker) -> waits(of, blocker) }.map { (of, blocker) -> "$of#$blocker" }
            fun reached(ref: String): Set<String> = mutableSetOf<String>().also { seen ->
                val next = ArrayDeque(ahead(ref))
                while (next.isNotEmpty()) next.removeFirst().let { if (seen.add(it)) next += ahead(it) }
            }
            val sources = names.map { name ->
                val items = drawn.getValue(name).map { number ->
                    val (own, other) = links.getValue(name).getValue(number).partition { it.first == name }
                    PlanItem(
                        number, open.getValue(name).getValue(number), state.getValue(name).getValue(number), blocked = random.nextInt(10) < 4, priority = random.nextInt(1, 4),
                        themes = listOf(listOf("core", "misc").random(random)), blockedBy = own.map { it.second }, blockedElsewhere = other.filter { (of, blocker) -> waits(of, blocker) }.map { (of, blocker) -> far(of, blocker) },
                    )
                }
                source(name, APP, *items.toTypedArray(), initiatives = listOf(Initiative("Heart", listOf("core"), 2)), limit = random.nextInt(0, 5))
            }
            val plan = plan(*sources.toTypedArray())
            val lines = plan.queues.flatMap { it.lines + it.cut }.map { it.line.item }
            assertEquals(lines.toSet().size, lines.size, "seed $seed")
            val inGroups = plan.waiting.flatMap { it.group.items }
            val untied = plan.anomalies.filter { it.kind == AnomalyKind.BLOCKED_STATE_WITHOUT_BLOCKER }.flatMap { it.items }
            val expected = names.flatMap { name -> open.getValue(name).filterValues { it }.keys.map { "$name#$it" } }
            if (plan.waitingHidden == 0) assertEquals(expected.sorted(), named((lines + inGroups + untied).distinct()).sorted(), "seed $seed")
            assertEquals(expected.size, lines.size + plan.waitingCount + untied.size, "seed $seed")

            val shown = plan.queues.flatMap { it.lines }
            val place = shown.withIndex().associate { (index, line) -> named(listOf(line.line.item)).single() to index }
            for (line in plan.queues.filter { it.queue == Queue.AFTER_UNBLOCKING }.flatMap { it.lines }) {
                val ref = named(listOf(line.line.item)).single()
                val blockers = ahead(ref)
                assertTrue(blockers.isNotEmpty() && blockers.all { (place[it] ?: Int.MAX_VALUE) < place.getValue(ref) }, "seed $seed: $ref stands above one of $blockers, or without it")
                across += blockers.count { it.substringBefore('#') != ref.substringBefore('#') }
            }
            for (queue in plan.queues.filter { it.queue != Queue.AFTER_UNBLOCKING }) {
                val inQueue = named((queue.lines + queue.cut).map { it.line.item })
                // Behind a circle there is no depth to count from (work-queues R4), as in the plan of one tracker.
                for ((index, ref) in inQueue.withIndex()) for (blocker in ahead(ref)) {
                    if (inQueue.indexOf(blocker) > index && (reached(blocker) + blocker).none { it in reached(it) }) above += "seed $seed, ${queue.queue}: $ref above $blocker"
                }
            }
            for (one in sources) assertEquals(initiativePlan(one.items, one.rules, one.initiatives, TODAY, ":", one.otherWeight, one.queueLimit), plan(one), "seed $seed")
        }
        assertEquals(emptyList(), above)
        assertTrue(across > 100, "$across lines wait for another tracker")
    }
}
