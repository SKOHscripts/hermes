package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.LinkedItem
import com.skohscripts.hermes.core.NativeLinks
import com.skohscripts.hermes.core.RecentComments
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.inventoryOrder
import com.skohscripts.hermes.core.dependencies.BlockerStatus
import com.skohscripts.hermes.core.dependencies.DeclaredBlockers
import com.skohscripts.hermes.core.dependencies.DependencyItem
import com.skohscripts.hermes.core.dependencies.SectionFormat
import com.skohscripts.hermes.core.dependencies.blockedItems
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.dependencies.withBlockedBySection
import com.skohscripts.hermes.core.forecast.GateCheck
import com.skohscripts.hermes.core.forecast.gateItems
import com.skohscripts.hermes.core.forecast.goNoGo
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.profile.GITHUB
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.WorkQueueSettings
import com.skohscripts.hermes.core.queues.AnomalyKind
import com.skohscripts.hermes.core.queues.QueueRules
import com.skohscripts.hermes.core.queues.planItems
import com.skohscripts.hermes.core.queues.workQueues
import kotlin.test.Test
import kotlin.test.assertEquals

/** The links of a product of three trackers: app and lib, two projects of one GitLab, and site, a repository of GitHub. */
class CrossLinksTest {
    private val gitLab = "https://gitlab.example.org"
    private val product = parseProduct(
        """{"name": "suite", "dependencies": $DEPENDENCIES, "product": {"trackers": [
            {"name": "app", "provider": "gitlab", "apiUrl": "$gitLab/api/v4", "project": "group/app"},
            {"name": "lib", "provider": "gitlab", "apiUrl": "$gitLab/api/v4", "project": "group/lib"},
            {"name": "site", "provider": "github", "apiUrl": "https://api.github.com", "project": "example/site"},
            {"name": "desk", "provider": "redmine", "role": "requests", "apiUrl": "https://desk.example.org", "project": "support"}
        ]}}""",
    )

    /** An open work item, or a closed one, whose blocked-by section holds those [blockers]. */
    private fun item(number: Long, vararg blockers: String, open: Boolean = true, labels: List<String> = emptyList(), before: String = "") = WorkItem(
        number, "Item $number", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "",
        before + if (blockers.isEmpty()) "" else "\n\n## Blocked by\n\n" + blockers.joinToString("\n") { "- $it" }, labels,
    )

    private fun workItemLink(tracker: String) = Regex(if (tracker == "site") "(?<=/example/site)/issues/(\\d+)" else "/-/(?:issues|work_items)/(\\d+)")

    private fun requestLink(tracker: String) = Regex(if (tracker == "site") "desk\\.example\\.org/issues/(\\d+)" else "/issues/(\\d+)")

    private fun links(items: Map<String, List<WorkItem>>, kept: Map<String, List<ItemLink>> = emptyMap(), product: Product = this.product, moved: Map<String, Map<Long, String>> = emptyMap()) = crossLinks(
        product.trackers.map { one ->
            val name = one.deliveryTracker.name
            LinkedTracker(one, workItemLink(name), requestLink(name), items[name].orEmpty(), kept[name].orEmpty(), moved[name].orEmpty())
        },
    )

    private fun names(found: List<FarItem>?) = found.orEmpty().map { it.name }

    /**
     * product R18: a blocker of another tracker, named by its address, by its path or by a native link that one of the two says, blocks
     * with the status that its own tracker gives it: in the panel, in the queues of both trackers and in the go/no-go of a release.
     */
    @Test
    fun blocksAcrossTrackers() {
        val items = mapOf(
            "app" to listOf(item(1), item(2, "$gitLab/group/lib/-/issues/7"), item(3, "group/lib#8"), item(4, "example/site#5"), item(5, "#1"), item(9, "lib#7", open = false)),
            // The same numbers: nothing of app is read as an item of lib.
            "lib" to listOf(item(1, "[app#5](https://GITLAB.example.org/Group/App/-/work_items/5)"), item(2), item(7), item(8, labels = listOf("Review")), item(9)),
            "site" to listOf(item(5, open = false), item(6), item(7)),
        )
        val kept = mapOf(
            "app" to listOf(ItemLink(5, LinkKind.BLOCKED_BY, "$gitLab/group/lib/-/work_items/9")),
            // The first one says what the section of app#2 says too, and the second what the link above says; the last one says what app#1 does not.
            "lib" to listOf(7L to 2, 9L to 5, 8L to 1).map { (number, blocked) -> ItemLink(number, LinkKind.BLOCKS, "$gitLab/group/app/-/issues/$blocked") },
            // A native link inside a tracker, which its texts do not say.
            "site" to listOf(ItemLink(6, LinkKind.BLOCKED_BY, "https://github.com/Example/site/issues/7")),
        )
        val links = links(items, kept)
        val app = links.getValue("app")
        assertEquals(
            mapOf(
                1L to listOf("lib#8" to BlockerStatus.DEVELOPMENT_FINISHED), 2L to listOf("lib#7" to BlockerStatus.OPEN), 3L to listOf("lib#8" to BlockerStatus.DEVELOPMENT_FINISHED),
                4L to listOf("site#5" to BlockerStatus.CLOSED), 5L to listOf("lib#9" to BlockerStatus.OPEN), 9L to listOf("lib#7" to BlockerStatus.OPEN),
            ),
            app.blockers.mapValues { (_, blockers) -> blockers.elsewhere.map { it.name to it.status } },
        )
        assertEquals("Item 7", app.blockers.getValue(2).elsewhere.single().title)
        assertEquals(mapOf(5L to listOf(1L)), app.blockers.mapValues { it.value.workItems }.filterValues { it.isNotEmpty() })
        assertEquals(listOf("app#5"), names(links.getValue("lib").blockers.getValue(1).elsewhere))
        assertEquals(emptyList(), links.getValue("lib").blockers.getValue(1).workItems)
        assertEquals(listOf(7L), links.getValue("site").blockers.getValue(6).workItems)
        // What each one unblocks elsewhere: a closed item waits for nothing, and a blocker almost finished holds nothing back.
        assertEquals(mapOf(7L to listOf("app#2"), 9L to listOf("app#5")), links.getValue("lib").blocks.mapValues { names(it.value) })
        assertEquals(mapOf(5L to listOf("lib#1")), app.blocks.mapValues { names(it.value) })

        // The panel: active while the blocker is not lifted (dependencies R6, R7).
        val panel = blockedItems(app.blockers.map { (number, blockers) -> DependencyItem(number, number != 9L, blockedBy = blockers.workItems, elsewhere = blockers.elsewhere) }, emptyList())
        assertEquals(listOf(1L to false, 2L to true, 3L to false, 4L to false, 5L to true), panel.map { it.item to it.active })
        assertEquals(listOf("lib#8"), names(panel.single { it.item == 3L }.liftedElsewhere))

        // The queues: what waits for another tracker comes after the rest, and among equals what unblocks one comes first (work-queues R4, R7).
        fun plan(name: String) = product.trackers.single { it.deliveryTracker.name == name }.let { planItems(items.getValue(name), it.dependencies!!, WorkQueueSettings(), workItemLink(name), requestLink(name), links.getValue(name)) }
        fun order(name: String) = workQueues(plan(name), QueueRules(), "2026-03-18").queues.flatMap { queue -> queue.lines.map { it.item } }
        assertEquals(listOf(1L, 3L, 4L, 5L, 2L), order("app"))
        assertEquals(listOf(7L, 9L, 2L, 8L, 1L), order("lib"))
        val waiting = workQueues(plan("app").map { it.copy(blocked = it.id in setOf(2L, 5L)) }, QueueRules(), "2026-03-18")
        assertEquals(listOf("#1" to listOf(5L), "lib#7" to listOf(2L), "lib#9" to listOf(5L)), waiting.waiting.map { (it.elsewhere?.name ?: "#${it.blocker}") to it.items })
        assertEquals(emptyList(), waiting.anomalies.filter { it.kind == AnomalyKind.BLOCKED_STATE_WITHOUT_BLOCKER })
        assertEquals(listOf("app#5"), names(workQueues(plan("lib"), QueueRules(), "2026-03-18").queues.flatMap { it.lines }.single { it.item == 9L }.unblocksElsewhere))

        // The go/no-go: a blocker that is not closed (forecast R20).
        val gate = product.trackers.first().let { gateItems(items.getValue("app"), it.dependencies!!, null, workItemLink("app"), requestLink("app"), app) }
        assertEquals(listOf(1L, 2L, 3L, 5L), goNoGo(gate, gate, emptyList(), null, null).checks.single { it.check == GateCheck.NO_BLOCKED_ITEM }.items)
    }

    /** product R18: a child stands under its parent of another tracker when the list holds both, and keeps its place otherwise; a parent of its own tracker is the hierarchy's to say. */
    @Test
    fun placesAChildUnderItsParent() {
        val items = mapOf("app" to listOf(item(1), item(2), item(3)), "lib" to listOf(item(1), item(7), item(8)), "site" to listOf(item(6)))
        val native = listOf(
            NativeLinks(7, parent = LinkedItem("$gitLab/group/app/-/issues/2", "Item 2", WorkItemState.OPEN)),
            NativeLinks(8, parent = LinkedItem("$gitLab/group/lib/-/issues/1", "Item 1", WorkItemState.OPEN)),
            NativeLinks(99, parent = LinkedItem("$gitLab/group/app/-/issues/2", "Item 2", WorkItemState.OPEN)),
        )
        val references = References(product.trackers.mapNotNull { placeOf(it.deliveryTracker, null) })
        val lib = product.trackers[1]
        val kept = itemLinks(native, items.getValue("lib"), emptyMap(), lib, references)
        assertEquals(listOf(ItemLink(7, LinkKind.PARENT, "$gitLab/group/app/-/issues/2", "Item 2", WorkItemState.OPEN)), kept)
        val parents = links(items, mapOf("lib" to kept)).mapValues { it.value.parents }
        assertEquals(mapOf(7L to ItemRef("app", 2)), parents.getValue("lib").mapValues { it.value.ref })
        assertEquals(emptyMap(), parents.getValue("app") + parents.getValue("site"))

        val rows = items.flatMap { (name, all) -> all.map { ItemRef(name, it.number) } }
        // Its children of its own tracker follow the child, wherever it goes.
        val byRef = mapOf(ItemRef("lib", 7) to ItemRef("app", 2), ItemRef("lib", 8) to ItemRef("lib", 7))
        val order = inventoryOrder(rows, byRef) { it }
        assertEquals(listOf("app#1", "app#2", "lib#7", "lib#8", "app#3", "lib#1", "site#6"), order.items.map { "$it" })
        assertEquals(mapOf(ItemRef("app", 2) to 1, ItemRef("lib", 7) to 1), order.childCounts)
        assertEquals(listOf("lib#1", "lib#7", "lib#8", "site#6"), inventoryOrder(rows.drop(3), byRef) { it }.items.map { "$it" })
    }

    /** product R19: a link whose other end is outside the product keeps its address, with the title and the state that a tracker gave; unknown, it blocks. */
    @Test
    fun showsALinkOutsideTheProduct() {
        val items = mapOf(
            "app" to listOf(
                // One work item by its address and by its path, another by its address; then a request, and an address that is no work item's.
                item(1, "$gitLab/other/tool/-/issues/3", "other/tool#3", "[kit](https://github.com/acme/kit/issues/4#issuecomment-1)", "https://desk.example.org/issues/101", "https://example.org/issues"),
                item(2),
            ),
            "site" to listOf(item(6, "acme/kit#4", "#7")),
        )
        val kept = mapOf(
            "app" to listOf(
                ItemLink(1, LinkKind.BLOCKED_BY, "$gitLab/other/tool/-/work_items/3", "Fix the tool", WorkItemState.OPEN),
                ItemLink(2, LinkKind.BLOCKED_BY, "$gitLab/other/tool/-/issues/5", "Done", WorkItemState.CLOSED),
                ItemLink(2, LinkKind.BLOCKED_BY, ""),
                ItemLink(2, LinkKind.PARENT, "$gitLab/groups/other/-/epics/8", "Epic", WorkItemState.OPEN),
            ),
        )
        val links = links(items, kept)
        val app = links.getValue("app")
        assertEquals(
            listOf(FarItem("$gitLab/other/tool/-/issues/3", "Fix the tool", BlockerStatus.OPEN), FarItem("https://github.com/acme/kit/issues/4", "", BlockerStatus.UNREAD)),
            app.blockers.getValue(1).elsewhere,
        )
        assertEquals(listOf(101L), app.blockers.getValue(1).requests)
        assertEquals(emptyList(), app.blockers.getValue(1).workItems)
        // The requests of a tracker under a path have addresses like those of GitHub.
        val desk = product.copy(trackers = product.trackers.map { it.copy(requestTracker = it.requestTracker!!.copy(apiUrl = "https://example.org/tools/desk")) })
        val request = links(mapOf("app" to listOf(item(1, "https://example.org/tools/desk/issues/101"))), product = desk).getValue("app").blockers.getValue(1)
        assertEquals(listOf(101L) to emptyList(), request.requests to request.elsewhere)
        assertEquals(listOf(FarItem("$gitLab/other/tool/-/issues/5", "Done", BlockerStatus.CLOSED), FarItem("")), app.blockers.getValue(2).elsewhere)
        assertEquals(mapOf(2L to FarItem("$gitLab/groups/other/-/epics/8", "Epic", BlockerStatus.OPEN)), app.parents)
        // A path stands on the server of the text.
        assertEquals(listOf("https://github.com/acme/kit/issues/4"), names(links.getValue("site").blockers.getValue(6).elsewhere))
        assertEquals(listOf(7L), links.getValue("site").blockers.getValue(6).workItems)

        val panel = blockedItems(app.blockers.map { (number, blockers) -> DependencyItem(number, true, elsewhere = blockers.elsewhere) }, emptyList())
        assertEquals(listOf(2, 1), panel.map { it.openElsewhere.size })
        assertEquals(listOf(true, true), panel.map { it.active })
        assertEquals(listOf("Done"), panel.last().liftedElsewhere.map { it.title })

        // A project that the profile names by its number is known by the addresses of its work items; until then nothing is said to be outside.
        val numbered = product.copy(trackers = product.trackers.map { one -> if (one.deliveryTracker.name == "lib") one.copy(deliveryTracker = one.deliveryTracker.copy(project = "42")) else one })
        val lib = item(1, "$gitLab/group/lib/-/issues/2", "$gitLab/other/tool/-/issues/3")
        assertEquals(emptyList(), links(mapOf("lib" to listOf(lib)), product = numbered).getValue("lib").blockers.getValue(1).elsewhere)
        val read = links(mapOf("lib" to listOf(lib.copy(webUrl = "$gitLab/group/lib/-/issues/1"))), product = numbered).getValue("lib").blockers.getValue(1)
        assertEquals(listOf(2L) to listOf("$gitLab/other/tool/-/issues/3"), read.workItems to names(read.elsewhere))
        // A GitLab under a path keeps it in the address of what its texts name.
        val under = numbered.copy(trackers = numbered.trackers.map { one -> one.copy(deliveryTracker = one.deliveryTracker.copy(apiUrl = one.deliveryTracker.apiUrl.replace("gitlab.example.org", "example.org/gitlab"))) })
        val below = links(mapOf("lib" to listOf(item(1, "other/tool#3").copy(webUrl = "https://example.org/gitlab/group/lib/-/issues/1"))), product = under).getValue("lib")
        assertEquals(listOf("https://example.org/gitlab/other/tool/-/issues/3"), names(below.blockers.getValue(1).elsewhere))
    }

    /** product R18: without a heading of the blocked-by section, nothing says what blocks the work items of a tracker, a native link neither, whichever end gives it; its parents stay, and its work items still block those of the others. */
    @Test
    fun readsNoBlockerWithoutHeading() {
        val silent = product.copy(trackers = product.trackers.map { one -> if (one.deliveryTracker.name == "app") one.copy(dependencies = one.dependencies!!.copy(headings = emptyList())) else one })
        val app = "$gitLab/group/app/-/issues"
        val items = mapOf("app" to listOf(item(1, "group/lib#7"), item(2), item(3)), "lib" to listOf(item(7), item(8), item(9, "group/app#3")))
        val kept = mapOf(
            "app" to listOf(ItemLink(1, LinkKind.BLOCKED_BY, "$app/2"), ItemLink(2, LinkKind.BLOCKED_BY, "$gitLab/group/lib/-/issues/7"), ItemLink(3, LinkKind.PARENT, "$gitLab/group/lib/-/issues/7")),
            "lib" to listOf(ItemLink(7, LinkKind.BLOCKS, "$app/1"), ItemLink(8, LinkKind.BLOCKED_BY, "$app/2")),
        )
        val links = links(items, kept, silent)
        assertEquals(setOf(DeclaredBlockers(emptyList(), emptyList(), emptyList())), links.getValue("app").blockers.values.toSet())
        assertEquals(emptyMap(), links.getValue("app").native)
        assertEquals(emptyMap(), links.getValue("lib").blocks)
        assertEquals(listOf("lib#7"), names(links.getValue("app").parents.values.toList()))
        assertEquals(mapOf(7L to emptyList(), 8L to listOf("app#2"), 9L to listOf("app#3")), links.getValue("lib").blockers.mapValues { names(it.value.elsewhere) })
        assertEquals(mapOf(2L to listOf("lib#8"), 3L to listOf("lib#9")), links.getValue("app").blocks.mapValues { names(it.value) })
    }

    /**
     * product R18: a blocker that names the old number of a moved work item, in a section or by a native link, leads to the one it became
     * with its state, over two moves and back; a number that the text of a link alone holds is left to the link.
     */
    @Test
    fun followsTheMovedItems() {
        val app = "$gitLab/group/app/-/issues"
        val lib = "$gitLab/group/lib/-/issues"
        val desk = "[#12](https://desk.example.org/issues/12)"
        val links = links(
            mapOf("app" to listOf(item(1, "#12"), item(2, "[the old]($app/12)"), item(3), item(4, "group/app#13"), item(5, "#20"), item(6, desk), item(30)), "lib" to listOf(item(7))),
            mapOf("app" to listOf(ItemLink(3, LinkKind.BLOCKED_BY, "$app/12", "Twelve", WorkItemState.CLOSED))),
            moved = mapOf(
                "app" to mapOf(12L to "$lib/7", 13L to "$lib/9", 20L to "$lib/3"),
                "lib" to mapOf(9L to "https://github.com/example/site/issues/5", 3L to "$app/30"),
            ),
        ).getValue("app")
        val blockers = links.blockers.mapValues { (_, all) -> all.workItems to all.elsewhere.map { it.name to it.status } }
        val there = emptyList<Long>() to listOf("lib#7" to BlockerStatus.OPEN)
        assertEquals(
            mapOf(
                1L to there, 2L to there, 3L to there, 4L to (emptyList<Long>() to listOf("site#5" to BlockerStatus.UNREAD)),
                5L to (listOf(30L) to emptyList()), 6L to (emptyList<Long>() to emptyList()), 30L to (emptyList<Long>() to emptyList()),
            ),
            blockers,
        )
        assertEquals(listOf(12L), links.blockers.getValue(6).requests)
        assertEquals(setOf(12L, 13L, 20L), links.moved)
    }

    /**
     * product R18, R19: a rewrite of the section keeps a row for each blocker of another project, with the status that its tracker gives or, when
     * nobody knows it, that of its row, named as its provider writes it, on its address. Writing it again changes nothing.
     */
    @Test
    fun keepsTheRowsOfOtherProjects() {
        val dependencies = product.trackers.first().dependencies!!
        fun format(vararg lib: WorkItem) = dependencies.sectionFormat(workItemLink("app"), requestLink("app"), links(mapOf("app" to listOf(item(1), item(2)), "lib" to lib.toList())).getValue("app").reader)
        val steering = Markers("<!-- ST -->", "<!-- /ST -->")
        fun write(text: String, format: SectionFormat, vararg own: Long) = withBlockedBySection(text, own.toList(), own.associateWith { BlockerStatus.OPEN }, null, format, steering)
        fun rows(text: String) = text.lines().filter { it.startsWith("| ") }.drop(2)
        val text = item(1, "#2", "[the API]($gitLab/group/lib/-/issues/7) or group/lib#7", "other/tool#3", "https://github.com/acme/kit/issues/4", "tool#5").description
        val written = write(text, format(item(7, open = false)), 2)
        assertEquals(
            listOf(
                "| #2 | Tracker | - | open | blocking |", "| [group/lib#7]($gitLab/group/lib/-/issues/7) | Tracker | - | closed | lifted |",
                "| [other/tool#3]($gitLab/other/tool/-/issues/3) | Tracker | - | - | blocking |", "| [acme/kit#4](https://github.com/acme/kit/issues/4) | Tracker | - | - | blocking |",
                "| [group/tool#5]($gitLab/group/tool/-/issues/5) | Tracker | - | - | blocking |",
            ),
            rows(written),
        )
        assertEquals(written, write(written, format(item(7, open = false)), 2))
        // lib#7 is in no cache any more: its row says what it said. The last blocker of the project goes, the others stay.
        assertEquals(written, write(written, format(), 2))
        assertEquals(rows(written).drop(1), rows(write(written, format())))
        assertEquals("| [group/lib#7]($gitLab/group/lib/-/issues/7) | Tracker | - | open | blocking |", rows(write(written, format(item(7)))).first())
        assertEquals(DeclaredBlockers(emptyList(), emptyList(), emptyList()), declaredBlockers(write("\n\n## Blocked by\n\n#2", format()), format()))
        // What ends as no name of a project does leaves the number to the project of the text; GitHub has no such short form.
        assertEquals(DeclaredBlockers(listOf(3, 4), emptyList(), emptyList()), declaredBlockers("## Blocked by\n\ncf.#3 --#4", format()))
        val site = product.trackers.last()
        assertEquals(emptyList(), References(listOf(placeOf(site.deliveryTracker, null)!!)).inText("kit#4", site).map { it.address })
    }

    /** product R18, R20: a text made to trap the reading names nothing, and the references after it are read; a project under 20 groups is found. */
    @Test
    fun readsAnyText() {
        val deep = "group/" + (1..20).joinToString("") { "g$it/" } + "tool"
        val places = References(listOfNotNull(placeOf(product.trackers.first().deliveryTracker, null), Place("deep", gitLab, deep, gitHub = false)))
        fun read(text: String) = places.inText(text, product.trackers.first()).map { "${it.ref}" }
        for (trap in listOf("a" + "/a".repeat(20_000), "https://example.org" + "/a".repeat(20_000), "[".repeat(60_000), "[a b ".repeat(12_000), "https://a".repeat(6_000), "a".repeat(60_000)))
            assertEquals(listOf("deep#7", "deep#8"), read("$trap\n$deep#7 [the title]($gitLab/$deep/-/issues/8)"), trap.take(20))
    }

    /** product R20, R48: the address or the reference of a work item of another tracker, in a description or a comment, shows the two as mentioned, on both; a stronger link hides it, and what no cache holds is not said. */
    @Test
    fun readsTheMentions() {
        val text = "See group/lib#7, lib#8 and https://github.com/example/site/issues/6#top (or example/site#6); not #5, group/app#2, " +
            "$gitLab/group/app/-/issues/2, other/tool#3, example/site#40, a/b/lib#7 nor site#6."
        val items = mapOf(
            "app" to listOf(item(1, "group/lib#9", before = text), item(2, "group/lib#7", before = "For group/lib#7"), item(3)),
            "lib" to listOf(item(7), item(8), item(9)), "site" to listOf(item(6)),
        )
        val references = References(product.trackers.mapNotNull { placeOf(it.deliveryTracker, null) })
        val comments = mapOf(3L to RecentComments(listOf(HumanComment("ana", "Same as example/site#6"), HumanComment("ben", "and $gitLab/group/lib/-/work_items/8"))), 77L to RecentComments(listOf(HumanComment("ana", "lib#7"))))
        val kept = itemLinks(emptyList(), items.getValue("app"), comments, product.trackers.first(), references)
        assertEquals(
            listOf(1L to "$gitLab/group/lib/-/issues/7", 1L to "$gitLab/group/lib/-/issues/8", 1L to "https://github.com/example/site/issues/6", 1L to "https://github.com/example/site/issues/40") +
                listOf(2L to "$gitLab/group/lib/-/issues/7", 3L to "https://github.com/example/site/issues/6", 3L to "$gitLab/group/lib/-/work_items/8"),
            kept.map { it.number to it.other },
        )
        assertEquals(setOf(LinkKind.MENTION), kept.map { it.kind }.toSet())

        val links = links(items, mapOf("app" to kept))
        assertEquals(mapOf(1L to listOf("lib#7", "lib#8", "site#6"), 3L to listOf("lib#8", "site#6")), links.getValue("app").mentions.mapValues { names(it.value) })
        assertEquals(mapOf(7L to listOf("app#1"), 8L to listOf("app#1", "app#3")), links.getValue("lib").mentions.mapValues { names(it.value) })
        assertEquals(mapOf(6L to listOf("app#1", "app#3")), links.getValue("site").mentions.mapValues { names(it.value) })
        // A mention blocks nothing.
        assertEquals(emptyList(), links.getValue("app").blockers.getValue(3).elsewhere)
        assertEquals(emptyMap(), links.getValue("lib").blocks.filterKeys { it == 8L })

        // lib no longer takes part in the links (R48): what was kept of it says nothing, and nothing is mentioned with it. A section still names it.
        val apart = product.copy(trackers = product.trackers.map { one -> one.copy(deliveryTracker = one.deliveryTracker.let { if (it.name == "lib") it.copy(parts = setOf(Part.BACKLOG)) else it }) })
        val left = links(items, mapOf("app" to kept, "lib" to listOf(ItemLink(8, LinkKind.BLOCKS, "$gitLab/group/app/-/issues/3"), ItemLink(8, LinkKind.PARENT, "$gitLab/group/app/-/issues/3"))), apart)
        assertEquals(mapOf(1L to listOf("lib#9"), 2L to listOf("lib#7")), left.getValue("app").blockers.mapValues { names(it.value.elsewhere) }.filterValues { it.isNotEmpty() })
        assertEquals(emptyMap(), left.getValue("lib").parents)
        assertEquals(mapOf(1L to listOf("site#6"), 3L to listOf("site#6")), left.getValue("app").mentions.mapValues { names(it.value) })
    }

    /** product R24: the place of each answer, by what the two trackers share, what HERMES may write to each, and what their profiles say of the blockers. */
    @Test
    fun writesTheLinkWhereItCan() {
        val all = Capability.entries.toSet()
        val read = all - setOf(Capability.WRITES, Capability.DESCRIPTION_WRITES, Capability.LINK_WRITES)
        val gitHub = all - Capability.RELATED_LINKS
        fun end(name: String, can: Set<Capability> = if (name == "site") gitHub else all, address: String? = null, more: (Profile) -> Profile = { it }) =
            product.trackers.first { it.deliveryTracker.name == name }.let { one -> LinkEnd(more(one.copy(deliveryTracker = one.deliveryTracker.copy(apiUrl = address ?: one.deliveryTracker.apiUrl))), can) }
        fun places(one: LinkEnd, other: LinkEnd) = Said.entries.associateWith { linkPlaces(it, one, other) }.filterValues { it.isNotEmpty() }
        val tracker = LinkPlace.TRACKER
        val description = LinkPlace.DESCRIPTION
        val both = mapOf(Said.SAME_WORK to listOf(tracker), Said.RELATED to listOf(tracker), Said.BLOCKS to listOf(tracker, description))
        // Without a common native link, a description says that two are related, and not that they are the same work.
        val lineOnly = mapOf(Said.RELATED to listOf(description), Said.BLOCKS to listOf(description))
        val nowhere = emptyMap<Said, List<LinkPlace>>()

        assertEquals(both, places(end("app"), end("lib")))
        assertEquals(both, places(end("app"), end("lib", address = "https://GitLab.example.org/api/v4/")))
        // Two repositories of GitHub: no "relates to" to write.
        assertEquals(mapOf(Said.BLOCKS to listOf(tracker, description)), places(end("site"), end("site")))
        // Another address, another provider.
        assertEquals(lineOnly, places(end("app"), end("lib", address = "https://git.example.net/api/v4")))
        assertEquals(lineOnly, places(end("app"), end("site")))
        assertEquals(lineOnly, places(end("site"), end("app")))
        // The one that blocks is read only: the native link would change it. The one that is blocked is: nothing can be written.
        assertEquals(lineOnly, places(end("app", read), end("lib")))
        assertEquals(nowhere, places(end("app"), end("lib", read)))
        // What the profile of the blocked one says of the blockers.
        val blockers = product.trackers.first().dependencies!!
        assertEquals(both + (Said.BLOCKS to listOf(description)), places(end("app"), end("lib") { it.copy(dependencies = blockers.copy(nativeLinks = false)) }))
        for (without in listOf(null, blockers.copy(headings = emptyList()))) assertEquals(both - Said.BLOCKS, places(end("app"), end("lib") { it.copy(dependencies = without) }))
        // The links alone may be written to a tracker whose other fields are only read (R77).
        val linksOnly = read + Capability.LINK_WRITES + Capability.DESCRIPTION_WRITES
        assertEquals(both, places(end("app", linksOnly), end("lib", linksOnly)))
    }

    /** product R77: a request that is read whole is one blocker of the section that names it by its address, and one mention of a text; the run reads it as a request, as before. */
    @Test
    fun readsARequestAsOneWorkItem() {
        val followed = parseProduct(
            """{"name": "suite", "dependencies": $DEPENDENCIES, "product": {"trackers": [
                {"name": "app", "provider": "gitlab", "apiUrl": "$gitLab/api/v4", "project": "group/app"},
                {"name": "desk", "provider": "redmine", "role": "requests", "history": true, "apiUrl": "https://desk.example.org", "project": "support", "context": {"solvableStatuses": ["Solved"]}}
            ]}}""",
        )
        val (app, desk) = followed.read
        fun address(number: Long) = "https://desk.example.org/issues/$number"
        fun request(number: Long, status: String = "New", open: Boolean = true) = item(number, open = open, labels = listOf("status:$status")).copy(webUrl = address(number))
        val requests = listOf(request(12), request(13, "Solved, to deploy"), request(14, "Closed", open = false), request(15), request(16))
        val items = listOf(
            item(1, address(12), "[#13](${address(13)})", address(14), "${address(15)}#note-2", address(99)),
            item(2, before = "Seen in ${address(16)}?tab=notes and ${address(99)}, not in https://desk.example.org/issues/16b nor https://other.example.org/issues/16"),
        ).map { it.copy(webUrl = "$gitLab/group/app/-/issues/${it.number}") }
        val references = References(followed.read.mapNotNull { placeOf(it.deliveryTracker, null) })
        val kept = itemLinks(emptyList(), items, emptyMap(), app, references) { listOf(12L).takeIf { _ -> it.number == 1L }.orEmpty() }
        assertEquals(listOf(1L to address(12), 2L to address(16), 2L to address(99)), kept.map { it.number to it.other })
        val links = crossLinks(listOf(LinkedTracker(app, workItemLink("app"), requestLink("app"), items, kept), LinkedTracker(desk, Regex("/issues/(\\d+)"), Regex("(?!)"), requests, emptyList())))

        val blockers = links.getValue("app").blockers.getValue(1)
        // Solved by its status, or closed: it blocks no more. One that HERMES does not hold stays a request.
        assertEquals(
            listOf("desk#12" to BlockerStatus.OPEN, "desk#13" to BlockerStatus.DEVELOPMENT_FINISHED, "desk#14" to BlockerStatus.CLOSED, "desk#15" to BlockerStatus.OPEN),
            blockers.elsewhere.map { it.name to it.status },
        )
        assertEquals(listOf(99L), blockers.requests)
        assertEquals(mapOf(12L to listOf("app#1"), 15L to listOf("app#1")), links.getValue("desk").blocks.mapValues { names(it.value) })
        assertEquals(mapOf(2L to listOf("desk#16")), links.getValue("app").mentions.mapValues { names(it.value) })
        assertEquals(mapOf(16L to listOf("app#2")), links.getValue("desk").mentions.mapValues { names(it.value) })
        // What the run and WALL-E read and write: the section says the requests that it said.
        val run = app.dependencies!!.sectionFormat(workItemLink("app"), requestLink("app"), links.getValue("app").reader)
        assertEquals(DeclaredBlockers(emptyList(), listOf(12, 13, 14, 15, 99), emptyList()), declaredBlockers(items.first().description, run))
    }

    /** product R20, R25: a native link "relates to" between two trackers of the product is shown as a mention, on both and once, not beside the same work, a blocker or a parent; one inside a tracker or outside the product is not kept. */
    @Test
    fun showsWhatIsRelated() {
        fun address(name: String, number: Long) = "$gitLab/group/$name/-/issues/$number"
        val items = mapOf("app" to listOf(item(1), item(2)), "lib" to listOf(item(7)))
        val references = References(product.trackers.mapNotNull { placeOf(it.deliveryTracker, null) })
        val native = listOf(NativeLinks(1, relatesTo = listOf(address("lib", 7), address("app", 2), "$gitLab/other/tool/-/issues/3").map { LinkedItem(it) }))
        val kept = itemLinks(native, items.getValue("app"), emptyMap(), product.trackers.first(), references)
        assertEquals(listOf(ItemLink(1, LinkKind.RELATED, address("lib", 7))), kept)
        fun mentions(links: Map<String, TrackerLinks>) = links.filterKeys { it != "site" }.map { (_, has) -> has.mentions.mapValues { names(it.value) } }
        assertEquals(listOf(mapOf(1L to listOf("lib#7")), mapOf(7L to listOf("app#1"))), mentions(links(items, mapOf("app" to kept + ItemLink(1, LinkKind.MENTION, address("lib", 7))))))
        val trackers = product.trackers.map { one -> one.deliveryTracker.name.let { LinkedTracker(one, workItemLink(it), requestLink(it), items[it].orEmpty(), if (it == "app") kept else emptyList()) } }
        assertEquals(listOf(emptyMap(), emptyMap()), mentions(crossLinks(trackers, listOf(setOf(ItemRef("app", 1), ItemRef("lib", 7))))))
    }
}
