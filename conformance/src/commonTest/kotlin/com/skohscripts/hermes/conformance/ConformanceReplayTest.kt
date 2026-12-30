package com.skohscripts.hermes.conformance

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import com.skohscripts.hermes.core.links.shareBase
import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.FamilyItem
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.releasenotes.NoteSection
import com.skohscripts.hermes.core.releasenotes.componentTable
import com.skohscripts.hermes.core.releasenotes.defaultTitle
import com.skohscripts.hermes.core.releasenotes.draftSections
import com.skohscripts.hermes.core.releasenotes.imageSources
import com.skohscripts.hermes.core.releasenotes.parentNumbers
import com.skohscripts.hermes.core.releasenotes.releaseParent
import com.skohscripts.hermes.core.releasenotes.resyncMerge
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.backlogCounters
import com.skohscripts.hermes.core.backlog.inventoryOrder
import com.skohscripts.hermes.core.backlog.backlogCsvRows
import com.skohscripts.hermes.core.backlog.backlogHygiene
import com.skohscripts.hermes.core.backlog.completeness
import com.skohscripts.hermes.core.backlog.themeChanges
import com.skohscripts.hermes.core.desktop.appBrowser
import com.skohscripts.hermes.core.desktop.desktopEntry
import com.skohscripts.hermes.core.desktop.desktopEntryFields
import com.skohscripts.hermes.core.dependencies.DeclaredBlockers
import com.skohscripts.hermes.core.categorisation.Criterion
import com.skohscripts.hermes.core.categorisation.TriageQuery
import com.skohscripts.hermes.core.categorisation.labelScope
import com.skohscripts.hermes.core.categorisation.scopedLabelChange
import com.skohscripts.hermes.core.categorisation.triageView
import com.skohscripts.hermes.core.categorisation.unknownStateLabels
import com.skohscripts.hermes.core.links.LinkFilters
import com.skohscripts.hermes.core.links.opinionsDiverge
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.roles.Role
import com.skohscripts.hermes.core.roles.adminConfigured
import com.skohscripts.hermes.core.roles.granted
import com.skohscripts.hermes.core.roles.permissionsOf
import com.skohscripts.hermes.core.roles.rolesOfFile
import com.skohscripts.hermes.core.links.csvSafe
import com.skohscripts.hermes.core.links.filterRecall
import com.skohscripts.hermes.core.links.linkCsvRows
import com.skohscripts.hermes.core.priorities.WorkbookTexts
import com.skohscripts.hermes.core.links.linkRow as ratedRow
import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.priorities.Stakeholder
import com.skohscripts.hermes.core.priorities.declaredStakeholder
import com.skohscripts.hermes.core.priorities.finalPriority
import com.skohscripts.hermes.core.priorities.importSheet
import com.skohscripts.hermes.core.priorities.shownPriority
import com.skohscripts.hermes.core.priorities.stakeholders
import com.skohscripts.hermes.core.priorities.weightedMean
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.forecast.BurnPoint
import com.skohscripts.hermes.core.forecast.ChartPoint
import com.skohscripts.hermes.core.forecast.GateCheck
import com.skohscripts.hermes.core.forecast.GateItem
import com.skohscripts.hermes.core.forecast.Overlap
import com.skohscripts.hermes.core.forecast.burnupChart
import com.skohscripts.hermes.core.backlog.EntryDays
import com.skohscripts.hermes.core.backlog.Held
import com.skohscripts.hermes.core.backlog.entryDays
import com.skohscripts.hermes.core.forecast.deliveryTime
import com.skohscripts.hermes.core.queues.workflowState
import com.skohscripts.hermes.core.report.REPORT_DAYS
import com.skohscripts.hermes.core.themes.ThemeFigures
import com.skohscripts.hermes.core.themes.ThemeRules
import com.skohscripts.hermes.core.themes.itemsWithoutTheme
import com.skohscripts.hermes.core.themes.themeReport
import com.skohscripts.hermes.core.themes.themesOverview
import com.skohscripts.hermes.core.report.ReportWindow
import com.skohscripts.hermes.core.report.Share
import com.skohscripts.hermes.core.report.flaggedItems
import com.skohscripts.hermes.core.report.reportPeriodStats
import com.skohscripts.hermes.core.report.reportWindow
import com.skohscripts.hermes.core.forecast.releaseRoadmap
import com.skohscripts.hermes.core.forecast.stateBottlenecks
import com.skohscripts.hermes.core.forecast.stuckItems
import com.skohscripts.hermes.core.forecast.goNoGo
import com.skohscripts.hermes.core.forecast.reconstructBurn
import com.skohscripts.hermes.core.forecast.ReleaseSpan
import com.skohscripts.hermes.core.forecast.Throughput
import com.skohscripts.hermes.core.forecast.ThroughputBasis
import com.skohscripts.hermes.core.forecast.releaseReadiness
import com.skohscripts.hermes.core.forecast.versionOverlaps
import com.skohscripts.wip.holidays.Workdays
import kotlin.math.round
import kotlinx.datetime.LocalDate
import com.skohscripts.hermes.core.links.LinkRow
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.links.VersionCount
import com.skohscripts.hermes.core.links.dashboardRows
import com.skohscripts.hermes.core.links.groupRows
import com.skohscripts.hermes.core.links.linkStats
import com.skohscripts.hermes.core.links.statusIsSolvable
import com.skohscripts.hermes.core.links.workItemIds
import com.skohscripts.hermes.core.profile.ReminderSettings
import com.skohscripts.hermes.core.profile.ThemeSettings
import com.skohscripts.hermes.core.dependencies.BlockerRow
import com.skohscripts.hermes.core.dependencies.Cause
import com.skohscripts.hermes.core.dependencies.DependencyItem
import com.skohscripts.hermes.core.dependencies.applyLabelChange
import com.skohscripts.hermes.core.dependencies.SectionFormat
import com.skohscripts.hermes.core.dependencies.blockerRows
import com.skohscripts.hermes.core.dependencies.blockedItems
import com.skohscripts.hermes.core.dependencies.blockerStatus
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.derivedStateChange
import com.skohscripts.hermes.core.dependencies.descriptionsEquivalent
import com.skohscripts.hermes.core.dependencies.isBlocked
import com.skohscripts.hermes.core.dependencies.mergeBlockers
import com.skohscripts.hermes.core.dependencies.RunDuration
import com.skohscripts.hermes.core.dependencies.propagationPlan
import com.skohscripts.hermes.core.dependencies.runEstimate
import com.skohscripts.hermes.core.dependencies.themeDependencyOrder
import com.skohscripts.hermes.core.dependencies.versionInversions
import com.skohscripts.hermes.core.forecast.AgeLevel
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.forecast.monteCarloForecast
import com.skohscripts.hermes.core.forecast.remainingEffort
import com.skohscripts.hermes.core.forecast.teamThroughput
import com.skohscripts.hermes.core.forecast.versionOrder
import com.skohscripts.hermes.core.forecast.weeklyThroughputSamples
import com.skohscripts.hermes.core.guards.DescriptionProblem
import com.skohscripts.hermes.core.guards.DescriptionRules
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.guards.blockedBySection
import com.skohscripts.hermes.core.guards.TimestampLines
import com.skohscripts.hermes.core.guards.descriptionProblems
import com.skohscripts.hermes.core.guards.isFinishedStatus
import com.skohscripts.hermes.core.guards.moveBlockToEnd
import com.skohscripts.hermes.core.guards.replaceOrAppendBlock
import com.skohscripts.hermes.core.guards.sameBlockContent
import com.skohscripts.hermes.core.guards.textileCellText
import com.skohscripts.hermes.core.guards.writeAllowed
import com.skohscripts.hermes.core.queues.Importance
import com.skohscripts.hermes.core.queues.Initiative
import com.skohscripts.hermes.core.queues.InitiativeRow
import com.skohscripts.hermes.core.queues.PlanItem
import com.skohscripts.hermes.core.queues.Queue
import com.skohscripts.hermes.core.queues.QueueRules
import com.skohscripts.hermes.core.queues.initiativePlan
import com.skohscripts.hermes.core.queues.interleave
import com.skohscripts.hermes.core.queues.normalizeInitiatives
import com.skohscripts.hermes.core.queues.releasePlan
import com.skohscripts.hermes.core.queues.workQueues
import com.skohscripts.hermes.core.robot.Missing
import com.skohscripts.hermes.core.robot.MissingRule
import com.skohscripts.hermes.core.robot.Reminder
import com.skohscripts.hermes.core.robot.dryRunMode
import com.skohscripts.hermes.core.robot.missingCriteria
import com.skohscripts.hermes.core.robot.reminderCoverage
import com.skohscripts.hermes.core.robot.reminderPlan
import com.skohscripts.hermes.core.robot.reminderRecipients
import com.skohscripts.hermes.core.robot.reminderShare
import com.skohscripts.hermes.core.robot.suggestedThemes
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.providers.redmine.RedmineTracker
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

/** The themes of the ci-robot fixtures, whose generated script has them built in. */
private val ROBOT_THEMES = ThemeSettings("theme:", ":")

class ConformanceReplayTest {
    /** The fixture files that no replay reads, by domain and function, each with its reason: the spec that drops its feature, or the issue it waits for (conformance.md, "Fixtures left out"). */
    private val leftOut: Map<Pair<String, String>, String> = mapOf(
        ("backlog" to "labelList") to "dropped, backlog.md: the states are a list of the profile",
        ("backlog" to "labelMigrationPlan") to "dropped, backlog.md: the label migration",
        ("backlog" to "migratedPrefix") to "dropped, backlog.md: the label migration",
        ("backlog" to "migrationFamilies") to "dropped, backlog.md: the label migration",
        ("categorisation" to "effectiveCriteria") to "dropped, categorisation.md: the criteria are those of the profile",
        ("categorisation" to "normalizeCriteria") to "dropped, categorisation.md: a malformed criterion is refused, not completed",
        ("categorisation" to "savedCriteria") to "dropped, categorisation.md: no retired family",
        ("collaborative-priorities" to "stakeholderForm") to "dropped, collaborative-priorities.md: the stakeholders are a key of the profile",
        ("desktop" to "externalProcessEnvironment") to "dropped, desktop.md: a need of the reference's packager",
        ("providers" to "proxyEnvironment") to "dropped, providers.md: the application follows the proxy variables, it does not write them",
        ("settings" to "legacyEnvLines") to "dropped, settings.md: the .env file",
        ("settings" to "legacyStakeholders") to "dropped, settings.md: older setting names",
        ("settings" to "legacyValue") to "dropped, settings.md: older setting names",
        ("settings" to "renamedSettings") to "dropped, settings.md: older setting names",
        ("settings" to "retiredLabels") to "dropped, settings.md: older setting names",
    )

    /** The replays, by domain and function; each compares the cases of one fixture file (docs/spec/conformance.md). */
    private val replays: Map<Pair<String, String>, (JsonObject) -> Unit> = mapOf(
        ("guards" to "descriptionGuard") to cases { problems(descriptionProblems(it.text("old"), it.text("new"), workItemRules(it))) },
        ("guards" to "requestDescriptionGuard") to cases {
            problems(descriptionProblems(it.text("old"), it.text("new"), DescriptionRules(RedmineTracker.ATTACHMENTS, markers(it))))
        },
        ("guards" to "steeringBlockSame") to cases { JsonPrimitive(sameBlockContent(it.text("a"), it.text("b"), timestamps(it))) },
        ("guards" to "requestBlockSame") to cases { JsonPrimitive(sameBlockContent(it.text("a"), it.text("b"), timestamps(it))) },
        ("guards" to "steeringBlockUpsert") to cases {
            JsonPrimitive(replaceOrAppendBlock(it.text("description"), it.text("block")!!, markers(it)))
        },
        ("guards" to "requestBlockUpsert") to cases { JsonPrimitive(moveBlockToEnd(it.text("description"), it.text("block")!!, markers(it))) },
        ("guards" to "requestCellText") to cases { JsonPrimitive(textileCellText(it.text("text"))) },
        ("guards" to "finishedRequestStatus") to cases { JsonPrimitive(isFinishedStatus(it.text("status"), it.strings("finishedStatuses")!!)) },
        ("providers" to "errorDescription") to cases { errorDescription(it["error"]!!.jsonObject) },
        ("providers" to "runEstimate") to cases { input ->
            val runs = input["runs"]!!.jsonArray.map { it.jsonObject }.map { RunDuration(it.text("kind")!!, it["seconds"]!!.jsonPrimitive.double, it.text("recordedAt")!!) }
            JsonPrimitive(runEstimate(runs, input.text("kind")!!, input["lastRuns"]!!.jsonPrimitive.int))
        },
        ("providers" to "transitionDates") to { fixture ->
            dated(fixture) { input, today ->
                fun JsonObject.optional(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
                val item = input["item"]!!.jsonObject
                // Without a blocked state in the settings, an item is blocked when it declares a blocker.
                val declares = listOf("blockedBy", "requestBlockers").any { !item.longs(it).isNullOrEmpty() }
                val blocked = if (input.optional("blockedState") == null) declares else item["blocked"]!!.jsonPrimitive.boolean
                val previous = (input["previous"] as? JsonObject)?.let { Held(it.optional("release"), it.optional("workflowState"), it["blocked"]!!.jsonPrimitive.boolean) }
                val since = (item["since"] as? JsonObject)?.let { EntryDays(it.optional("release"), it.optional("state"), it.optional("blocked")) } ?: EntryDays()
                val (days, left) = entryDays(Held(item.optional("release"), item.optional("workflowState"), blocked), previous, since, item.optional("createdAt"), item.optional("updatedAt"), today)
                buildJsonObject {
                    put(
                        "since",
                        buildJsonObject {
                            put("blocked", days.blocked)
                            put("release", days.release)
                            put("state", days.state)
                        },
                    )
                    put(
                        "stateSamples",
                        JsonArray(
                            listOfNotNull(left).map {
                                buildJsonObject {
                                    put("days", it.days)
                                    put("state", it.state)
                                }
                            },
                        ),
                    )
                }
            }
        },
        ("guards" to "writeLock") to cases {
            val allowed = writeAllowed(
                it.text("method")!!, it.text("path")!!, it.strings("required")!!.toSet(), it.strings("roleCapabilities")?.toSet(),
                READ_ONLY_PATHS,
            )
            JsonPrimitive(allowed)
        },
        ("ci-robot" to "dryRunMode") to cases { input ->
            val mode = dryRunMode(input["dryRunFlag"]!!.jsonPrimitive.boolean, input.text("variable"))
            buildJsonObject {
                put("error", if (mode == null) "unknownValue" else null)
                put("origin", mode?.let { camel(it.origin) })
                put("simulate", mode?.simulate)
            }
        },
        ("ci-robot" to "missingCriteria") to cases { input ->
            JsonArray(missingCriteria(input.strings("labels")!!, input.strings("knownLabels")!!.toSet(), robotCriteria(input), preciseThemes(input)).map(::missing))
        },
        ("ci-robot" to "reminderRecipients") to cases { input ->
            val settings = reminderSettings(input)
            JsonArray(reminderRecipients(robotItem(input["item"]!!.jsonObject, settings), settings.startDate).map(::JsonPrimitive))
        },
        ("ci-robot" to "reminderPlan") to cases { input ->
            val settings = reminderSettings(input)
            val items = input["workItems"]!!.jsonArray.map { robotItem(it.jsonObject, settings) }
            val plan = reminderPlan(items, robotCriteria(input), preciseThemes(input), settings, Instant.parse(input.text("now")!!))
            fun entries(reminders: List<Reminder>) =
                JsonArray(reminders.map { buildJsonObject { put("item", it.item.number); put("missing", JsonArray(it.missing.map(::missing))) } })
            buildJsonObject {
                put("followUps", entries(plan.followUps))
                put("lifts", numbers(plan.lifts.map { it.number }))
                put("reminders", entries(plan.reminders))
            }
        },
        ("ci-robot" to "reminderShare") to cases { input ->
            val (kept, followUps) =
                reminderShare(robotReminders(input, "reminders"), robotReminders(input, "followUps"), input["cap"]!!.jsonPrimitive.int, reminderSettings(input).startDate)
            buildJsonObject {
                put("followUps", numbers(followUps.map { it.item.number }))
                put("reminders", numbers(kept.map { it.item.number }))
            }
        },
        ("ci-robot" to "reminderCoverage") to cases { input ->
            val coverage = reminderCoverage(
                robotReminders(input, "reminders"), robotReminders(input, "kept"), input["followUpsPostponed"]!!.jsonPrimitive.int,
                input["engineWritesPostponed"]!!.jsonPrimitive.int, input["cap"]!!.jsonPrimitive.int, reminderSettings(input).startDate,
            )
            buildJsonObject {
                put("allReviewed", coverage.allReviewed)
                put("engineWritesPostponed", coverage.engineWritesPostponed)
                put("estimatedRuns", coverage.estimatedRuns)
                put("followUpsPostponed", coverage.followUpsPostponed)
                put("newFasterThanReminded", coverage.newFasterThanReminded)
                put("remaining", coverage.remaining)
                put("remainingNew", coverage.remainingNew)
                put("remainingOlder", coverage.remainingOlder)
            }
        },
        ("ci-robot" to "suggestedThemes") to cases { input ->
            val settings = reminderSettings(input)
            val item = robotItem(input["item"]!!.jsonObject, settings)
            val others = input["otherItems"]!!.jsonArray.map { robotItem(it.jsonObject, settings) }
            val suggestions = suggestedThemes(item, (others + item).associateBy { it.number }, input.longs("linked")!!, ROBOT_THEMES, robotSection(input))
            JsonArray(suggestions.map { buildJsonObject { put("items", numbers(it.items)); put("theme", it.theme) } })
        },
        ("dependencies" to "blockedBySectionBounds") to cases { input ->
            blockedBySection(input.text("description")!!, sectionFormat(input).headings)
                ?.let { buildJsonObject { put("start", it.first); put("end", it.last + 1) } } ?: JsonNull
        },
        ("dependencies" to "blockedBySection") to cases { input ->
            val declared = declaredBlockers(input.text("description"), sectionFormat(input))
            buildJsonObject {
                put("workItems", numbers(declared.workItems))
                put("requests", numbers(declared.requests))
                put("liftedRequests", numbers(declared.liftedRequests))
            }
        },
        ("dependencies" to "blockedByRows") to cases { input -> JsonArray(blockerRows(input.text("description"), sectionFormat(input)).map(::row)) },
        ("dependencies" to "descriptionsEquivalent") to cases { JsonPrimitive(descriptionsEquivalent(it.text("a"), it.text("b"))) },
        ("dependencies" to "mergeBlockers") to cases {
            numbers(mergeBlockers(it.longs("description")!!, it.longs("native")!!, it.longs("synced")))
        },
        ("dependencies" to "blockerStatus") to cases {
            JsonPrimitive(camel(blockerStatus((it["blocker"] as? JsonObject)?.let { blocker -> item(blocker) }, it.strings("nearFinal")!!)))
        },
        ("dependencies" to "isBlocked") to cases { input ->
            val read = input["workItems"]!!.jsonArray.map { item(it.jsonObject) }.associateBy { it.id }
            JsonPrimitive(isBlocked(item(input["item"]!!.jsonObject), read, input.strings("nearFinal")!!))
        },
        ("dependencies" to "blockedLabelChange") to cases { input ->
            val change = derivedStateChange(
                input.strings("labels")!!, input["blocked"]!!.jsonPrimitive.boolean, input.text("blockedLabel"), input.text("fallbackState"),
                input.strings("states")!!,
            )
            buildJsonObject {
                put("add", JsonArray(change.addLabels.map(::JsonPrimitive)))
                put("remove", JsonArray(change.removeLabels.map(::JsonPrimitive)))
            }
        },
        ("dependencies" to "applyLabelChange") to cases { input ->
            JsonArray(applyLabelChange(input.strings("labels")!!, input.strings("add")!!, input.strings("remove")!!).map(::JsonPrimitive))
        },
        ("dependencies" to "themeDependencyOrder") to cases { input ->
            val result = themeDependencyOrder(panelItems(input), panelThemes(input), input.strings("nearFinalStates")!!)
            fun counts(values: Map<String, Int>) = JsonObject(values.mapValues { JsonPrimitive(it.value) })
            buildJsonObject {
                put("blockedCount", counts(result.blockedCount))
                put("blockingCount", counts(result.blockingCount))
                put("cycles", JsonArray(result.cycles.map(::JsonPrimitive)))
                put(
                    "edges",
                    JsonArray(
                        result.edges.map {
                            buildJsonObject {
                                put("blocked", it.blocked)
                                put("blocker", it.blocker)
                            }
                        },
                    ),
                )
                put("hasDependencies", result.hasDependencies)
                put("order", JsonArray(result.order.map(::JsonPrimitive)))
            }
        },
        ("dependencies" to "blockedItems") to cases { input ->
            val themes = panelThemes(input)
            JsonArray(
                blockedItems(panelItems(input), input.strings("nearFinalStates")!!).map {
                    buildJsonObject {
                        put("active", it.active)
                        put("item", it.item)
                        put("liftedBlockers", numbers(it.liftedBlockers))
                        put("liftedRequests", numbers(it.liftedRequests))
                        put("openBlockers", numbers(it.openBlockers))
                        put("requestBlockers", numbers(it.requestBlockers))
                        // The page reads the themes of an item from its labels: the fixture gives them with the item.
                        put("themes", JsonArray(themes[it.item].orEmpty().map(::JsonPrimitive)))
                    }
                },
            )
        },
        ("dependencies" to "versionInversions") to cases { input ->
            JsonArray(
                versionInversions(panelItems(input)).map {
                    buildJsonObject {
                        put("blocker", it.blocker)
                        put("blockerRelease", it.blockerRelease)
                        put("item", it.item)
                        put("release", it.release)
                    }
                },
            )
        },
        ("dependencies" to "propagationPlan") to cases { input ->
            val versions = (input["requestVersions"] as? JsonObject).orEmpty().map { (id, version) -> id.toLong() to version.jsonPrimitive.content }.toMap()
            val plan = propagationPlan(
                input["workItems"]!!.jsonArray.map { item(it.jsonObject) }, versions, input["lowestPriority"]!!.jsonPrimitive.int,
                input.text("releaseSuffix")!!,
            )
            buildJsonObject {
                put(
                    "changes",
                    JsonArray(
                        plan.changes.map { change ->
                            buildJsonObject {
                                put("item", change.item)
                                put("priority", change.priority)
                                put("priorityCause", cause(change.priorityCause))
                                put("release", change.release)
                                put("releaseCause", cause(change.releaseCause))
                            }
                        },
                    ),
                )
                put("cycles", numbers(plan.cycles))
                put("ties", JsonArray(plan.ties.map { buildJsonObject { put("blocked", it.blocked); put("blocker", it.blocker) } }))
            }
        },
        ("work-queues" to "workQueues") to { fixture ->
            dated(fixture, ::withQueueMoved) { input, today ->
                val plan = workQueues(planItems(input), queueRules(input), today, input["queueLimit"]!!.jsonPrimitive.int, input["dueSoonDays"]!!.jsonPrimitive.int)
                buildJsonObject {
                    put("anomalies", JsonArray(plan.anomalies.map { buildJsonObject { put("items", numbers(it.items)); put("kind", camel(it.kind)) } }))
                    putJsonArray("queues") {
                        for (queue in plan.queues) add(
                            buildJsonObject {
                                put("count", queue.count)
                                put("hidden", queue.hidden)
                                putJsonArray("items") {
                                    for (line in queue.lines) add(
                                        buildJsonObject {
                                            put("daysInState", line.daysInState)
                                            put("inheritsFrom", line.inheritsFrom)
                                            put("item", line.item)
                                            put("overdue", line.overdue)
                                            put("solvable", line.solvable)
                                            put("unblocks", numbers(line.unblocks))
                                        },
                                    )
                                }
                                put("queue", camel(queue.queue))
                            },
                        )
                    }
                    put("total", plan.total)
                    put("waiting", JsonArray(plan.waiting.map { buildJsonObject { put("blocker", it.blocker); put("items", numbers(it.items)); put("kind", camel(it.kind)) } }))
                    put("waitingCount", plan.waitingCount)
                    put("waitingHidden", plan.waitingHidden)
                }
            }
        },
        ("work-queues" to "workPlan") to { fixture ->
            dated(fixture) { input, today ->
                val nearFinal = input.strings("nearFinalStates")!!
                // The fixture names its window; the application measures over the window of the forecast.
                val throughput = teamThroughput(flowItems(input), nearFinal, today, input["throughputWeeks"]!!.jsonPrimitive.int).perWeek
                val plan = releasePlan(planItems(input), ThemeRules(":", input.strings("workflowStates")!!, nearFinal), throughput, today)
                buildJsonObject {
                    putJsonArray("releases") {
                        for (release in plan.releases) addJsonObject {
                            put("count", release.count)
                            put("dueDate", release.dueDate)
                            putJsonArray("groups") { for (group in release.groups) addJsonObject { put("items", numbers(group.items)); put("themes", JsonArray(group.themes.map(::JsonPrimitive))) } }
                            put("neededRate", release.neededRate)
                            put("overCapacity", release.aboveThroughput)
                            put("overdue", release.overdue)
                            put("release", release.release)
                            put("remaining", release.remaining)
                            put("weeksLeft", release.weeksLeft)
                        }
                    }
                    put("throughput", throughput)
                    put("total", plan.total)
                }
            }
        },
        ("work-queues" to "initiativePlan") to { fixture ->
            dated(fixture, ::withQueueMoved) { input, today ->
                val initiatives = input["initiatives"]!!.jsonArray.map { it.jsonObject }.map { Initiative(it.text("name")!!, it.strings("themes")!!, it["weight"]!!.jsonPrimitive.int) }
                val plan = initiativePlan(
                    planItems(input), queueRules(input), initiatives, today, themeSeparator = ":", otherWeight = input["otherWeight"]!!.jsonPrimitive.int,
                    queueLimit = input["queueLimit"]!!.jsonPrimitive.int, dueSoonDays = input["dueSoonDays"]!!.jsonPrimitive.int,
                )
                fun name(index: Int?) = index?.let { plan.initiatives[it].name }
                buildJsonObject {
                    // What the reference plans in "next to start", marked deferred, is the queue after unblocking (work-queues R17).
                    put("deferredCount", plan.queues.firstOrNull { it.queue == Queue.AFTER_UNBLOCKING }?.count ?: 0)
                    put("initiatives", input["initiatives"]!!)
                    put("optionalCount", plan.optionalCount)
                    put("otherWeight", plan.otherWeight)
                    putJsonArray("queues") {
                        for (queue in plan.queues) add(
                            buildJsonObject {
                                put("byInitiative", JsonArray(queue.byInitiative.map { buildJsonObject { put("count", it.count); put("initiative", name(it.initiative)) } }))
                                put("count", queue.count)
                                put("hidden", queue.cut.size)
                                putJsonArray("items") {
                                    for (line in queue.lines) add(
                                        buildJsonObject {
                                            put("deferred", queue.queue == Queue.AFTER_UNBLOCKING)
                                            put("initiative", name(line.initiative))
                                            put("item", line.line.item)
                                            put("optional", line.optional)
                                            put("via", line.via)
                                        },
                                    )
                                }
                                put("optionalCount", queue.optionalCount)
                                put("queue", camel(queue.queue))
                            },
                        )
                    }
                    put("shares", JsonArray(plan.shares.map { buildJsonObject { put("initiative", name(it.initiative)); put("percent", it.percent); put("weight", it.weight) } }))
                    put("total", plan.total)
                    putJsonArray("waiting") {
                        for (group in plan.waiting) add(
                            buildJsonObject {
                                put("blocker", group.group.blocker)
                                put("initiative", name(group.initiative))
                                put("items", numbers(group.group.items))
                                put("kind", camel(group.group.kind))
                            },
                        )
                    }
                    put("waitingCount", plan.waitingCount)
                    put("waitingHidden", plan.waitingHidden)
                }
            }
        },
        ("backlog" to "completenessScore") to cases { input ->
            JsonPrimitive(completeness(backlogItem(input["item"]!!.jsonObject), input.strings("workflowStates"), ThemeSettings(input.text("themePrefix")!!, ":")).points)
        },
        ("links" to "workItemIds") to cases { input -> JsonArray(workItemIds(input.text("text")!!).map(::JsonPrimitive)) },
        ("links" to "solvableStatus") to cases { input -> JsonPrimitive(statusIsSolvable(input.text("status")!!, input.strings("triggerStatuses")!!)) },
        ("categorisation" to "labelScope") to cases { input -> JsonPrimitive(labelScope(input.text("label")!!, input.strings("prefixes")!!)) },
        ("categorisation" to "scopedLabelChange") to cases { input ->
            val changes = scopedLabelChange(input.strings("current")!!, input.strings("wanted")!!, input.strings("prefixes")!!)
            buildJsonObject {
                put("add", JsonArray(changes.add.map(::JsonPrimitive)))
                put("remove", JsonArray(changes.remove.map(::JsonPrimitive)))
            }
        },
        ("categorisation" to "unknownStateLabels") to cases { input ->
            val unknown = unknownStateLabels(triageItems(input), input.text("statePrefix"), input.strings("workflowStates")!!, input.text("blockedLabel"))
            JsonArray(
                unknown.map { (label, count) ->
                    buildJsonObject {
                        put("count", count)
                        put("label", label)
                    }
                },
            )
        },
        // The view without its `since`: the page says the window as a number of days (categorisation.md).
        ("categorisation" to "triageView") to { fixture ->
            for (case in fixture["cases"]!!.jsonArray.map { it.jsonObject }) {
                val input = case["input"]!!.jsonObject
                val today = case["today"]!!.jsonPrimitive.content
                val criteria = input["criteria"]!!.jsonArray.map { Criterion(it.jsonObject.text("name")!!, it.jsonObject.text("prefix")!!) }
                val query = TriageQuery(
                    input["days"]!!.jsonPrimitive.int, (input["missing"] as? JsonPrimitive)?.intOrNull,
                    input["showComplete"]!!.jsonPrimitive.boolean, input.text("sort") == "leastFilled",
                )
                val themes = ThemeSettings(input.text("themePrefix")!!, ":").takeIf { input["preciseTheme"]!!.jsonPrimitive.boolean }
                val view = triageView(triageItems(input), criteria, themes, query, today)
                val computed = buildJsonObject {
                    put("counts", buildJsonObject {
                        put("complete", view.counts.complete)
                        put("incomplete", view.counts.incomplete)
                        put("missingByCriterion", JsonArray(view.counts.missingByCriterion.map(::JsonPrimitive)))
                        put("percentComplete", view.counts.percentComplete)
                        put("total", view.counts.total)
                    })
                    put("criteria", JsonArray(criteria.mapIndexed { index, criterion ->
                        buildJsonObject {
                            put("choices", JsonArray(view.choices[index].map(::JsonPrimitive)))
                            put("index", index)
                            put("multiple", !criterion.exclusive)
                            put("name", criterion.name)
                            put("prefix", criterion.prefix)
                        }
                    }))
                    put("rows", JsonArray(view.rows.map { row ->
                        buildJsonObject {
                            put("imprecise", JsonArray(row.imprecise.map(::JsonPrimitive)))
                            put("item", row.item.number)
                            put("missing", JsonArray(row.missing.map(::JsonPrimitive)))
                            put("score", row.score)
                            put("values", JsonArray(row.values.map { JsonArray(it.map(::JsonPrimitive)) }))
                        }
                    }))
                }
                assertEquals(JsonObject(case["expected"]!!.jsonObject - "since"), computed, "triageView/${case["id"]!!.jsonPrimitive.content}")
            }
        },
        ("links" to "linkDrift") to cases { input ->
            val row = linkRow(input["link"]!!.jsonObject)
            buildJsonObject {
                put("actionable", row.toClose)
                put("drift", row.drift?.let { if (it.name == "TO_CLOSE") "actionable" else "reopened" })
                put("hasWorkItem", row.link.workItems.isNotEmpty())
            }
        },
        ("collaborative-priorities" to "stakeholders") to cases { input ->
            val declared = input["declared"]!!.jsonArray.map { it.jsonObject }
            JsonArray(
                stakeholders(declared.mapNotNull { declaredStakeholder(it.opt("id"), it.opt("name"), it.text("weight")) }, input.text("ownerId")).map {
                    buildJsonObject {
                        put("id", it.id)
                        // The defaults are named by role only: their names are display text (the file's `excluded`).
                        if (declared.isNotEmpty()) put("name", it.name)
                        put("owner", it.owner)
                        put("weight", it.weight)
                    }
                },
            )
        },
        ("collaborative-priorities" to "finalPriority") to measured { input, _ ->
            val rated = reviews(input["ratings"]!!.jsonObject)
            val final = finalPriority((input["arbitration"] as? JsonPrimitive)?.intOrNull, rated, raters(input))
            buildJsonObject {
                put("finalPriority", final)
                put("shown", shownPriority(final).toDoubleOrNull())
                put("weightedMean", weightedMean(rated, raters(input)))
            }
        },
        ("collaborative-priorities" to "excelImport") to cases { input ->
            val stored = input["requests"]!!.jsonArray.map { it.jsonObject }.map { request ->
                RequestLink(
                    request["request"]!!.jsonPrimitive.long, request["workItems"]!!.jsonArray.map { it.jsonPrimitive.long },
                    reviews = request["reviews"]!!.jsonObject.mapValues { Review((it.value.jsonObject["priority"] as? JsonPrimitive)?.intOrNull, it.value.jsonObject.opt("comment")) },
                    arbitration = (request["arbitration"] as? JsonPrimitive)?.intOrNull,
                )
            }
            val sheet = input["sheet"]!!.jsonArray.map { row -> row.jsonArray.map { (it as? JsonPrimitive)?.contentOrNull } }
            val declared = input["stakeholders"]!!.jsonArray.map { it.jsonObject }.map { Stakeholder(it.text("id")!!, it.text("name")!!, it["weight"]!!.jsonPrimitive.double) }
            val (links, report) = importSheet(stored, sheet, declared)
            buildJsonObject {
                put(
                    "report",
                    buildJsonObject {
                        put("created", numbers(report.created))
                        put(
                            "divergences",
                            JsonArray(
                                report.divergences.map {
                                    buildJsonObject {
                                        put("field", it.field)
                                        put("new", it.new)
                                        put("old", it.old)
                                        put("request", it.request)
                                        put("stakeholder", it.stakeholder)
                                    }
                                },
                            ),
                        )
                        put(
                            "errors",
                            JsonArray(
                                report.errors.map {
                                    buildJsonObject {
                                        put("kind", it.kind)
                                        put("row", it.row)
                                    }
                                },
                            ),
                        )
                        put("undeclaredStakeholders", JsonArray(report.undeclared.map(::JsonPrimitive)))
                        put("updated", report.updated)
                    },
                )
                put(
                    "requests",
                    JsonArray(
                        links.sortedBy { it.request }.map { link ->
                            buildJsonObject {
                                put("arbitration", link.arbitration)
                                put("followed", JsonObject(emptyMap()))
                                put("request", link.request)
                                put(
                                    "reviews",
                                    JsonObject(
                                        link.reviews.mapValues {
                                            buildJsonObject {
                                                put("comment", it.value.comment)
                                                put("priority", it.value.priority)
                                            }
                                        },
                                    ),
                                )
                                put("workItems", numbers(link.workItems))
                            }
                        },
                    ),
                )
            }
        },
        ("collaborative-priorities" to "requestOrder") to cases { input ->
            val rows = input["requests"]!!.jsonArray.map { it.jsonObject }.map { request ->
                val rated = reviews(JsonObject(request["reviews"]!!.jsonObject.mapValues { it.value.jsonObject["priority"] ?: JsonNull }))
                val link = RequestLink(
                    request["request"]!!.jsonPrimitive.long, parent = (request["parent"] as? JsonPrimitive)?.longOrNull, batch = request.text("batch").orEmpty(),
                    reviews = rated, arbitration = (request["arbitration"] as? JsonPrimitive)?.intOrNull,
                )
                ratedRow(link, emptySet(), raters(input))
            }
            numbers(dashboardRows(rows).map { it.link.request })
        },
        ("links" to "opinionsDiverge") to cases { input ->
            val link = RequestLink(1, reviews = reviews(input["ratings"]!!.jsonObject), arbitration = (input["arbitration"] as? JsonPrimitive)?.intOrNull)
            JsonPrimitive(opinionsDiverge(link, input.strings("stakeholders").orEmpty().map { Stakeholder(it, it) }, input["threshold"]!!.jsonPrimitive.int))
        },
        // The rights have the rewrite's keys, and the cases that name the reference's older rights are not replayed (roles-permissions.md).
        ("settings" to "capabilityMigration") to current { input -> rights(granted(input.strings("capabilities").orEmpty().map(::right))) },
        ("settings" to "roleCapabilities") to current { input -> rights(permissionsOf(input.text("role"), input["roles"]!!.jsonObject.mapValues { role(it.value.jsonObject) })) },
        ("settings" to "adminConfigured") to current { input -> JsonPrimitive(adminConfigured(input["roles"]!!.jsonObject.mapValues { role(it.value.jsonObject) })) },
        ("settings" to "rolesFileValidation") to current { input ->
            val file = input["file"]!!
            val text = if (file is JsonObject) JsonObject(file.mapValues { (_, entry) -> if (entry is JsonObject) fileRole(entry) else entry }).toString() else file.toString()
            rolesOfFile(text)?.let { roles ->
                JsonObject(
                    roles.mapValues { (_, role) ->
                        buildJsonObject {
                            put("capabilities", JsonArray(role.permissions.map { key -> JsonPrimitive(RIGHTS.entries.single { it.value == key }.key) }.sortedBy { it.content }))
                            put("enabled", role.enabled)
                            put("passwordHash", role.passwordHash)
                            put("salt", role.salt)
                        }
                    },
                )
            } ?: JsonNull
        },
        ("desktop" to "appBrowser") to cases { input -> appBrowser(input.text("forced"), input.strings("installed")!!)?.let(::JsonPrimitive) ?: JsonNull },
        // The rewrite is named "HERMES", without the accent of the reference, and its icon is a file of the image (desktop § Decisions): the other fields are compared.
        ("desktop" to "desktopEntry") to { fixture ->
            for (case in fixture["cases"]!!.jsonArray.map { it.jsonObject }) {
                val expected = case["expected"]!!.jsonObject["fields"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }
                val entry = desktopEntryFields(case["input"]!!.jsonObject.text("executable")!!, "/icon.png")
                assertEquals(expected - "Name" - "Icon", entry - "Name" - "Icon", case["id"]!!.jsonPrimitive.content)
                assertEquals("[Desktop Entry]", desktopEntry("x", "y").lines().first())
            }
        },
        ("exports-and-sharing" to "csvCellSafe") to cases { input -> input["value"]!!.jsonPrimitive.let { if (it.isString) JsonPrimitive(csvSafe(it.content)) else it } },
        // The cells as texts: the reference writes "2.0" where the file says "2", and the columns have the application's words (exports-and-sharing.md).
        ("exports-and-sharing" to "csvExport") to { fixture ->
            for (case in fixture["cases"]!!.jsonArray.map { it.jsonObject }) {
                val input = case["input"]!!.jsonObject
                val expected = case["expected"]!!.jsonObject
                val raters = raters(input)
                val rows = input["links"]!!.jsonArray.map { it.jsonObject }.map { link ->
                    val comments = (link["comments"] as? JsonObject).orEmpty().mapValues { it.value.jsonPrimitive.content }
                    val ratings = (link["ratings"] as? JsonObject).orEmpty().mapValues { it.value.jsonPrimitive.int }
                    val items = workItemIds(link.text("workItems").orEmpty())
                    ratedRow(
                        RequestLink(
                            link["request"]!!.jsonPrimitive.long, items,
                            parent = (link["parent"] as? JsonPrimitive)?.longOrNull, subject = link.text("subject").orEmpty(), status = link.text("status").orEmpty(),
                            batch = link.text("batch").orEmpty(), version = link.text("version"),
                            followed = (link["followed"] as? JsonObject).orEmpty().mapValues { it.value.jsonPrimitive.content },
                            reviews = (ratings.keys + comments.keys).associateWith { Review(ratings[it], comments[it].orEmpty()) },
                        ),
                        if (link.text("workItemState") == "closed") items.toSet() else emptySet(),
                        raters,
                    )
                }
                val texts = WorkbookTexts({ it }, { it }, { it }, { _, _ -> "" }, "opened", "closed")
                val lines = linkCsvRows(dashboardRows(rows), raters, input.strings("followedFields").orEmpty(), texts)
                val wanted = expected["rows"]!!.jsonArray.map { row ->
                    row.jsonArray.map { cell -> (cell as? JsonPrimitive)?.let { if (it.isString) it.content else shownPriority(it.doubleOrNull) }.orEmpty() }
                }
                assertEquals(expected.strings("columns")!!.size, lines.first().size, "csvExport/columns")
                assertEquals(wanted, lines.drop(1), "csvExport/${case["id"]!!.jsonPrimitive.content}")
            }
        },
        ("exports-and-sharing" to "filterRecall") to cases { input ->
            val filters = input["filters"]!!.jsonObject
            fun flag(name: String) = filters[name]?.jsonPrimitive?.boolean ?: false
            val wanted = LinkFilters(
                filters.strings("batches").orEmpty(), filters.strings("statuses").orEmpty(), filters.strings("versions").orEmpty(), filters.strings("myPriorities").orEmpty(),
                flag("remainingOnly"), flag("resolvedOnly"), flag("driftOnly"), flag("withoutWorkItem"),
            )
            JsonArray(
                filterRecall(wanted).map { (kind, values) ->
                    buildJsonObject {
                        put("kind", kind)
                        if (!kind.endsWith("Only") && kind != "withoutWorkItem") put("values", JsonArray(values.map { JsonPrimitive(it) }))
                    }
                },
            )
        },
        ("links" to "linkFilters") to cases { input ->
            val filters = input["filters"]!!.jsonObject
            fun flag(name: String) = filters[name]?.jsonPrimitive?.boolean ?: false
            val wanted = LinkFilters(
                filters.strings("batches").orEmpty(), filters.strings("statuses").orEmpty(), filters.strings("versions").orEmpty(), filters.strings("myPriorities").orEmpty(),
                flag("remainingOnly"), flag("resolvedOnly"), flag("driftOnly"), flag("withoutWorkItem"),
            )
            numbers(dashboardRows(input["links"]!!.jsonArray.map { linkRow(it.jsonObject) }, wanted).map { it.link.request })
        },
        ("links" to "linkGroups") to cases { input ->
            val by = input.text("groupBy")!!
            JsonArray(
                groupRows(dashboardRows(input["links"]!!.jsonArray.map { linkRow(it.jsonObject) }), by == "version").map { (name, rows) ->
                    buildJsonObject {
                        put(by, name)
                        put("links", numbers(rows.map { it.link.request }))
                    }
                },
            )
        },
        ("links" to "linkStats") to cases { input ->
            val stats = linkStats(input["links"]!!.jsonArray.map { linkRow(it.jsonObject) })
            fun count(version: VersionCount, named: Boolean) = buildJsonObject {
                put("remaining", version.remaining)
                put("total", version.total)
                if (named) put("version", version.version)
            }
            buildJsonObject {
                put("actionable", stats.toClose)
                put("byVersion", JsonArray(stats.byVersion.map { count(it, named = true) }))
                put("drifted", stats.drifted)
                put("remaining", stats.remaining)
                put("resolved", stats.resolved)
                put("resolvedPercent", stats.resolvedPercent)
                put("total", stats.total)
                put("withoutVersion", stats.withoutVersion?.let { count(it, named = false) } ?: JsonNull)
                put("withoutWorkItem", stats.withoutWorkItem)
            }
        },
        // The state only, among the states as the reference cleaned them (backlog.md, "What the parity replays compare").
        ("backlog" to "workflowStates") to { fixture ->
            for (case in fixture["cases"]!!.jsonArray.map { it.jsonObject }) {
                val expected = case["expected"]!!.jsonObject
                assertEquals(expected.text("state"), workflowState(case["input"]!!.jsonObject.strings("labels")!!, expected.strings("states")!!), "workflowStates/${case.text("id")}")
            }
        },
        ("exports-and-sharing" to "shareBase") to cases { input -> shareBase(input.text("shareBaseUrl")!!)?.let(::JsonPrimitive) ?: JsonNull },
        ("backlog" to "themeChanges") to cases { input ->
            val changes = themeChanges(input.strings("labels")!!, input.strings("checked")!!, input.text("free")!!, ThemeSettings(input.text("themePrefix")!!, ":"))
            buildJsonObject {
                put("add", JsonArray(changes.add.map(::JsonPrimitive)))
                put("remove", JsonArray(changes.remove.map(::JsonPrimitive)))
            }
        },
        // The counts and the stale list only: the reference computes other lists that its page does not show (backlog.md).
        ("backlog" to "backlogHealth") to { fixture ->
            for (case in fixture["cases"]!!.jsonArray.map { it.jsonObject }) {
                val input = case["input"]!!.jsonObject
                val expected = case["expected"]!!.jsonObject
                val counts = expected["counts"]!!.jsonObject
                val hygiene = backlogHygiene(
                    input["items"]!!.jsonArray.map { backlogItem(it.jsonObject) }, input.text("now")!!.take(10),
                    input["staleDays"]!!.jsonPrimitive.int, input["topSize"]!!.jsonPrimitive.int,
                )
                val name = "backlogHealth/${case["id"]!!.jsonPrimitive.content}"
                assertEquals(
                    listOf("withoutRelease", "withoutAssignee", "withoutLabel", "stale").map { counts[it]!!.jsonPrimitive.int },
                    listOf(hygiene.noMilestone, hygiene.noAssignee, hygiene.noLabel, hygiene.staleCount), name,
                )
                assertEquals(expected.longs("stale"), hygiene.stale.map { it.number }, name)
            }
        },
        // Every cell but `tracked`; the reference writes "opened" and marks its blockers "!n" and "#n" (backlog.md).
        ("backlog" to "inventoryOrder") to cases { input ->
            val items = input["items"]!!.jsonArray.map { it.jsonObject }
            val order = inventoryOrder(items.map(::backlogItem), items.mapNotNull { item -> item["parent"]?.jsonPrimitive?.long?.let { item["id"]!!.jsonPrimitive.long to it } }.toMap())
            buildJsonObject {
                putJsonArray("childCounts") { for ((parent, count) in order.childCounts.entries.sortedBy { it.key }) addJsonObject { put("count", count); put("parent", parent) } }
                putJsonArray("children") { for (child in order.children.keys.sorted()) add(child) }
                putJsonArray("order") { for (item in order.items) add(item.number) }
            }
        },
        ("backlog" to "backlogCounters") to cases { input ->
            val counters = backlogCounters(input["items"]!!.jsonArray.map { backlogItem(it.jsonObject) }, input.longs("tracked")!!.toSet())
            buildJsonObject {
                put("closed", counters.closed)
                put("development", counters.development)
                put("open", counters.open)
                put("total", counters.total)
                put("tracked", counters.tracked)
                put("trackedPercent", counters.trackedPercent)
            }
        },
        ("backlog" to "backlogCsv") to { fixture ->
            for (case in fixture["cases"]!!.jsonArray.map { it.jsonObject }) {
                val input = case["input"]!!.jsonObject
                val expected = case["expected"]!!.jsonObject
                val items = input["items"]!!.jsonArray.map { it.jsonObject }
                val rows = backlogCsvRows(items.map(::backlogItem), input.longs("tracked")!!.toSet()) { item ->
                    val json = items.single { it["id"]!!.jsonPrimitive.long == item.number }
                    DeclaredBlockers(json.longs("blockedBy").orEmpty(), json.longs("requestBlockers").orEmpty(), emptyList())
                }
                // The fixture writes the tracked cell as a boolean, the state as the tracker names it and the blockers with their marks.
                val wanted = expected["rows"]!!.jsonArray.map { row ->
                    row.jsonArray.map { cell ->
                        when (val text = (cell as? JsonPrimitive)?.contentOrNull.orEmpty()) {
                            "true" -> "yes"
                            "false" -> "no"
                            "opened" -> "open"
                            else -> text.replace(Regex("[!#](\\d+)"), "$1")
                        }
                    }
                }
                assertEquals(expected.strings("columns")!!.size, rows.first().size, "backlogCsv/columns")
                assertEquals(wanted, rows.drop(1), "backlogCsv/${case["id"]!!.jsonPrimitive.content}")
            }
        },
        // The working days are the shared module's of the suite, compiled into `core` (forecast R9).
        ("forecast" to "isWorkingDay") to cases { input -> JsonPrimitive(Workdays.isWorkday(LocalDate.parse(input.text("day")!!), holidays(input))) },
        ("forecast" to "addWorkingDays") to cases { input ->
            JsonPrimitive(Workdays.addBusinessDays(LocalDate.parse(input.text("start")!!), input["days"]!!.jsonPrimitive.int, holidays(input)).toString())
        },
        ("forecast" to "workingDaysBetween") to cases { input ->
            JsonPrimitive(Workdays.businessDaysBetween(LocalDate.parse(input.text("start")!!), LocalDate.parse(input.text("end")!!), holidays(input)))
        },
        ("forecast" to "easterSunday") to cases { input -> JsonPrimitive(Workdays.easterSunday(input["year"]!!.jsonPrimitive.int).toString()) },
        ("forecast" to "holidayCalendar") to cases { input ->
            val years = input["years"]!!.jsonArray.map { it.jsonPrimitive.int }
            val country = "FR".takeIf { input["france"]!!.jsonPrimitive.boolean }
            JsonArray(Workdays.buildHolidays(years.min()..years.max(), country, input.strings("extra")!!.joinToString(",")).sorted().map { JsonPrimitive(it.toString()) })
        },
        // The metadata of a release are read back from the input: the readiness carries its milestone as it is.
        ("forecast" to "releaseReadiness") to { fixture ->
            dated(fixture) { input, today ->
                val items = flowItems(input)
                val states = input.strings("workflowStates")!!
                val nearFinal = input.strings("nearFinalStates")!!
                val releases = input["releases"]!!.jsonObject.mapValues { it.value.jsonObject }
                val milestones = releases.map { (title, meta) ->
                    Milestone(meta["id"]!!.jsonPrimitive.long, title, meta.text("state") == "active", meta.text("startDate"), meta.text("dueDate"))
                }
                val costs = (input["phaseCosts"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.double }
                val throughput = input["throughput"]!!.jsonPrimitive.doubleOrNull?.let { given -> Throughput(given, ThroughputBasis.entries.single { camel(it) == input.text("throughputBasis") }) }
                    ?: teamThroughput(items, nearFinal, today)
                val growth = input["scopeGrowth"]!!.jsonPrimitive.double
                val rows = releaseReadiness(
                    items, milestones, states, nearFinal, LocalDate.parse(today), throughput.perWeek, holidays(input),
                    (input["forecastSamples"] as? JsonArray)?.map { it.jsonPrimitive.int }, input["forecastTrials"]!!.jsonPrimitive.int, costs, growth,
                )
                fun tenth(value: Double) = round(value * 10) / 10
                JsonArray(
                    rows.map { row ->
                        val meta = releases[row.release]
                        buildJsonObject {
                            put("breakdown", JsonArray(row.breakdown.map { buildJsonObject { put("count", it.count); put("nearFinal", it.nearFinal); put("state", it.state) } }))
                            put("closed", row.closed)
                            put("closedPercent", row.closedPercent)
                            put("daysRemaining", row.daysRemaining)
                            put("description", meta?.get("description") ?: JsonNull)
                            put("done", row.done)
                            put("dueDate", row.dueDate?.toString())
                            put("effortSource", if (costs == null) JsonNull else input["effortSource"]!!)
                            put("forecastP50", row.forecastP50?.toString())
                            put("forecastP85", row.forecastP85?.toString())
                            put("forecastP85Slip", row.slip(row.forecastP85))
                            put("forecastP95", row.forecastP95?.toString())
                            put("open", row.open)
                            put("progressPercent", row.progressPercent)
                            put("projectedEnd", row.projectedEnd?.toString())
                            put("projectedEndWithScopeMargin", row.projectedEndWithScopeMargin?.toString())
                            put("projectedFrom", row.projectedFrom.toString())
                            put("release", row.release)
                            put("releaseId", row.milestone?.id)
                            put("releaseState", meta?.get("state") ?: JsonNull)
                            put("remaining", row.remaining)
                            put("remainingEffort", tenth(row.remainingEffort))
                            put("risk", camel(row.risk))
                            put("scopeGrowthPercent", round(growth * 100).toInt())
                            put("slipDays", row.slip(row.projectedEnd))
                            put("slipDaysWithScopeMargin", row.slip(row.projectedEndWithScopeMargin))
                            put("startDate", row.startDate?.toString())
                            put("throughput", tenth(throughput.perWeek))
                            put("throughputBasis", camel(throughput.basis))
                            put("total", row.total)
                            put("url", meta?.get("url") ?: JsonNull)
                        }
                    },
                )
            }
        },
        ("forecast" to "versionOverlaps") to cases { input ->
            val rows = input["rows"]!!.jsonArray.map { it.jsonObject }
            val overlaps = versionOverlaps(rows.map { ReleaseSpan(it.text("release")!!, it.text("startDate")?.let(LocalDate::parse), it.text("projectedEnd")?.let(LocalDate::parse), it.text("dueDate")?.let(LocalDate::parse)) })
            JsonArray(
                rows.map { row ->
                    val overlap = overlaps[row.text("release")] ?: Overlap()
                    buildJsonObject {
                        put("nextRelease", overlap.next)
                        put("overlapDays", overlap.nextDays)
                        put("overlapsNext", overlap.next != null)
                        put("overlapsPrevious", overlap.previous != null)
                        put("previousOverlapDays", overlap.previousDays)
                        put("previousRelease", overlap.previous)
                        put("release", row["release"]!!)
                    }
                },
            )
        },
        ("themes" to "themesOverview") to cases { input ->
            val rules = themeRules(input)
            JsonArray(
                themesOverview(themeItems(input), rules, input.strings("knownThemes")!!).map { row ->
                    JsonObject(
                        figures(row.figures, input.text("themePrefix") + row.name) + mapOf(
                            "closedItems" to JsonArray(row.closedItems.map(::JsonPrimitive)),
                            "depth" to JsonPrimitive(row.depth),
                            "hasChildren" to JsonPrimitive(row.hasChildren),
                            "name" to JsonPrimitive(row.name),
                            "openItems" to JsonArray(row.openItems.map(::JsonPrimitive)),
                            "parent" to JsonPrimitive(row.parent),
                            "shortName" to JsonPrimitive(row.shortName),
                            "withoutState" to JsonPrimitive(row.withoutState),
                        ),
                    )
                },
            )
        },
        ("themes" to "orphanItems") to cases { input -> JsonArray(itemsWithoutTheme(themeItems(input)).map { JsonPrimitive(it.id) }) },
        ("themes" to "themeReport") to cases { input ->
            val report = themeReport(themeItems(input), input.text("theme")!!, themeRules(input))
            JsonObject(
                figures(report.figures, input.text("themePrefix") + report.name) + mapOf(
                    "blockedCount" to JsonPrimitive(report.blockedCount),
                    "closedItems" to JsonArray(report.closedItems.map(::JsonPrimitive)),
                    "openItems" to JsonArray(report.openItems.map(::JsonPrimitive)),
                    "withoutState" to JsonArray(report.withoutState.map(::JsonPrimitive)),
                ),
            )
        },
        ("weekly-report" to "reportWindow") to { fixture ->
            dated(fixture) { input, today ->
                val window = reportWindow(input, today)
                buildJsonObject {
                    put("closed", JsonArray(window.closed.map { JsonPrimitive(it.number) }))
                    put("created", JsonArray(window.created.map { JsonPrimitive(it.number) }))
                    // The reference gives the days between the two bounds, one less than the days covered.
                    put("days", window.days - 1)
                    put("newBlockages", JsonArray(window.newBlockages.map { JsonPrimitive(it.number) }))
                    put("releaseEntries", JsonArray(window.releaseEntries.map { JsonPrimitive(it.number) }))
                    put("since", "${window.since}")
                    put("until", "${window.until}")
                }
            }
        },
        ("release-notes" to "parentNumbers") to cases { input ->
            val values = input["value"] as? JsonArray ?: JsonArray(listOf(input["value"]!!))
            JsonArray(parentNumbers(values.map { (it as? JsonPrimitive)?.takeIf { value -> value !is JsonNull }?.content.orEmpty() }).map(::JsonPrimitive))
        },
        ("release-notes" to "defaultTitle") to cases { input -> JsonPrimitive(defaultTitle(input["parents"]!!.jsonArray.map { familyItem(it.jsonObject) }, "Release Note")) },
        ("release-notes" to "draftSections") to cases { input -> JsonArray(draftSections(input["parents"]!!.jsonArray.map { family(it.jsonObject) }, "Comments").map(::section)) },
        ("release-notes" to "componentTable") to cases { input ->
            val fields = input["fields"]!!.jsonObject.mapValues { (_, values) -> values.jsonArray.map { it.jsonPrimitive.content } }
            JsonArray(componentTable(fields).map { component -> JsonObject(component.mapValues { JsonPrimitive(it.value) }) })
        },
        ("release-notes" to "fallbackSource") to cases { input ->
            val read = readParent(input["tracker"]!!.jsonObject, input["parent"]!!.jsonPrimitive.long)
            fun item(item: FamilyItem, state: Boolean) = buildJsonObject {
                put("id", item.number)
                put("title", item.title)
                put("description", item.description)
                if (state) put("state", if (item.state == WorkItemState.CLOSED) "closed" else "opened")
                put("comments", JsonArray(item.comments.map { buildJsonObject { put("author", it.author); put("body", it.body); put("createdAt", it.createdAt) } }))
            }
            JsonObject(item(read.parent, false) + ("children" to JsonArray(read.children.map { item(it, true) })))
        },
        ("release-notes" to "imageSources") to cases { input -> JsonArray(imageSources(input.text("url")!!, input.text("trackerUrl")!!, input.text("project")!!).map(::JsonPrimitive)) },
        ("release-notes" to "resyncMerge") to cases { input ->
            val draft = input["draft"]!!.jsonObject
            val tracker = input["tracker"]!!.jsonObject
            val fresh = draftSections(draft["parents"]!!.jsonArray.map { readParent(tracker, it.jsonPrimitive.long) }, "Comments")
            val kept = draft["sections"]!!.jsonArray.map { it.jsonObject }.map {
                NoteSection(it["item"]!!.jsonPrimitive.long, it.text("heading")!!, it.text("body")!!, it["order"]!!.jsonPrimitive.int, it["included"]!!.jsonPrimitive.boolean)
            }
            JsonObject(draft.filterKeys { it != "parents" } + ("sections" to JsonArray(resyncMerge(kept, fresh).map(::section))))
        },
        ("weekly-report" to "flaggedItems") to cases { input ->
            val items = reportItems(input)
            val states = items.flatMap { it.labels }.distinct()
            JsonArray(
                flaggedItems(items, input.text("flagLabel")).map {
                    buildJsonObject {
                        put("id", it.number)
                        put("open", it.state == WorkItemState.OPEN)
                        put("release", it.milestone)
                        put("updated", it.updatedAt.orEmpty().take(10))
                        put("workflowState", workflowState(it.labels - input.text("flagLabel").orEmpty(), states))
                    }
                },
            )
        },
        ("weekly-report" to "reportPeriodStats") to { fixture ->
            dated(fixture) { input, today ->
                val items = reportItems(input)
                val window = reportWindow(input, today)
                val stats = reportPeriodStats(items, window, input.strings("workflowStates")!!)
                fun shares(shares: List<Share>) = JsonArray(
                    shares.map {
                        buildJsonObject {
                            put("count", it.count)
                            put("percent", it.percent)
                            put("value", it.value)
                        }
                    },
                )
                buildJsonObject {
                    put("activeCount", stats.activeCount)
                    put("byAssignee", shares(stats.byAssignee))
                    put("byRelease", shares(stats.byRelease))
                    put("byState", shares(stats.byState))
                    put("days", window.days)
                    put(
                        "indicators",
                        JsonArray(
                            stats.indicators.map {
                                // The counts are whole numbers, the lead time has a decimal.
                                fun number(value: Double?) = if (value == null) JsonNull else if (it.key == "lead") JsonPrimitive(value) else JsonPrimitive(value.toInt())
                                buildJsonObject {
                                    put("better", camel(it.better))
                                    put("delta", number(it.delta))
                                    put("key", it.key)
                                    put("previous", number(it.previous))
                                    put("value", number(it.value))
                                }
                            },
                        ),
                    )
                    put("leadTimeCount", stats.leadTimeCount)
                    put("leadTimeP85", stats.leadTimeP85)
                    put("newBlockageAverageAge", stats.newBlockageAverageAge)
                    put("previousSince", "${stats.previousSince}")
                    put("previousUntil", "${stats.previousUntil}")
                    put("slicePeak", stats.slicePeak)
                    put(
                        "slices",
                        JsonArray(
                            stats.slices.map {
                                buildJsonObject {
                                    put("closed", it.closed)
                                    put("created", it.created)
                                    put("end", "${it.end}")
                                    put("start", "${it.start}")
                                }
                            },
                        ),
                    )
                }
            }
        },
        ("forecast" to "releaseRoadmap") to { fixture ->
            dated(fixture, ::withProjectedOverlaps) { input, today ->
                fun JsonObject.date(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.let(LocalDate::parse)
                val releases = input["releases"]!!.jsonArray.map { it.jsonObject }.map {
                    ReleaseSpan(it.text("release")!!, it.date("startDate"), it.date("projectedEnd"), it.date("dueDate"), it["remaining"]!!.jsonPrimitive.int, it.text("risk") == "empty")
                }
                val throughput = input["throughput"]!!.jsonPrimitive.double
                val roadmap = releaseRoadmap(releases, LocalDate.parse(today), throughput, input.strings("holidays").orEmpty().map(LocalDate::parse).toSet())
                if (roadmap == null) {
                    JsonNull
                } else {
                    buildJsonObject {
                        put("axisEnd", "${roadmap.axisEnd}")
                        put("axisStart", "${roadmap.axisStart}")
                        put(
                            "gaps",
                            JsonArray(
                                roadmap.gaps.map {
                                    buildJsonObject {
                                        put("days", it.days)
                                        put("from", "${it.from}")
                                        put("nextRelease", it.nextRelease)
                                        put("release", it.release)
                                        put("to", "${it.to}")
                                    }
                                },
                            ),
                        )
                        put("months", JsonArray(roadmap.months.map { JsonPrimitive("$it") }))
                        put(
                            "overlaps",
                            JsonArray(
                                // The roadmap names the overlaps of the table (forecast R26).
                                versionOverlaps(releases).filterValues { it.next != null }.map { (release, it) ->
                                    buildJsonObject {
                                        put("days", it.nextDays)
                                        put("nextRelease", it.next)
                                        put("release", release)
                                    }
                                },
                            ),
                        )
                        put(
                            "rows",
                            JsonArray(
                                roadmap.rows.map {
                                    buildJsonObject {
                                        put("declaredStart", it.declaredStart?.toString())
                                        put("end", "${it.end}")
                                        put("excess", it.excess)
                                        put("late", it.late)
                                        put("nextRelease", it.nextRelease)
                                        put("overloaded", it.overloaded)
                                        put("release", it.release)
                                        put("remaining", it.remaining)
                                        put("start", "${it.start}")
                                        put("windowCapacity", it.windowCapacity)
                                    }
                                },
                            ),
                        )
                        put("throughput", throughput)
                    }
                }
            }
        },
        ("forecast" to "serviceLevelExpectation") to cases { input ->
                val time = deliveryTime(flowItems(input), input["target"]!!.jsonPrimitive.double, (input["horizonDays"] as? JsonPrimitive)?.intOrNull)
                buildJsonObject {
                    put("hitRatePercent", time.hitRatePercent)
                    put("horizonDays", time.horizonDays)
                    put("medianDays", time.medianDays)
                    put("sampleSize", time.sampleSize)
                    put("sleDays", time.days)
                    put("targetPercent", time.targetPercent)
                }
        },
        ("forecast" to "stateBottlenecks") to { fixture ->
            dated(fixture) { input, today ->
                JsonArray(
                    stateBottlenecks(flowItems(input), input.strings("workflowStates")!!, input.strings("nearFinalStates")!!, LocalDate.parse(today)).map {
                        buildJsonObject {
                            put("bottleneck", it.bottleneck)
                            put("count", it.count)
                            put("maxDays", it.maxDays)
                            put("medianDays", it.medianDays)
                            put("nearFinal", it.nearFinal)
                            put("oldest", it.oldest)
                            put("state", it.state)
                        }
                    },
                )
            }
        },
        ("forecast" to "agingWork") to { fixture ->
            dated(fixture) { input, today ->
                fun number(key: String) = (input[key] as? JsonPrimitive)?.doubleOrNull
                val stuck = stuckItems(flowItems(input), input.strings("nearFinalStates")!!, LocalDate.parse(today), number("p50"), number("p85"), input["topN"]!!.jsonPrimitive.int)
                buildJsonObject {
                    // The reference compares with the delivery time alone, which has no "unusually long".
                    put("counts", buildJsonObject { for ((level, count) in stuck.counts - AgeLevel.UNUSUAL) put(camel(level), count) })
                    put("p50", input["p50"]!!)
                    put("p85", input["p85"]!!)
                    put(
                        "rows",
                        JsonArray(
                            stuck.rows.map {
                                buildJsonObject {
                                    put("ageDays", it.ageDays)
                                    put("item", it.item)
                                    put("level", camel(it.level))
                                    put("release", it.release)
                                    put("state", it.state)
                                }
                            },
                        ),
                    )
                    put("total", stuck.total)
                }
            }
        },
        ("forecast" to "burnReconstruction") to { fixture ->
            dated(fixture) { input, today ->
                val items = input["workItems"]!!.jsonArray.map { it.jsonObject }.map { FlowItem(it["id"]!!.jsonPrimitive.long, closedAt = it.text("closedAt"), createdAt = it.text("createdAt")) }
                JsonArray(reconstructBurn(items, LocalDate.parse(today), input["maxPoints"]!!.jsonPrimitive.int).map(::burnPoint))
            }
        },
        ("forecast" to "burnupChart") to { fixture ->
            dated(fixture) { input, today ->
                fun date(key: String, from: JsonObject = input) = (from[key] as? JsonPrimitive)?.contentOrNull?.let(LocalDate::parse)
                fun line(points: List<ChartPoint>) = JsonArray(points.map { JsonArray(listOf(JsonPrimitive(it.x), JsonPrimitive(it.y))) })
                val series = input["series"]!!.jsonArray.map { it.jsonObject }.map { BurnPoint(LocalDate.parse(it.text("date")!!), it["open"]!!.jsonPrimitive.int, it["delivered"]!!.jsonPrimitive.int) }
                val forecast = input["forecast"]!!.jsonObject
                val chart = burnupChart(
                    series, LocalDate.parse(today), date("dueDate"), date("projectedEnd"), date("p50", forecast), date("p85", forecast),
                    input["width"]!!.jsonPrimitive.double, input["height"]!!.jsonPrimitive.double,
                )
                if (chart == null) {
                    JsonNull
                } else {
                    buildJsonObject {
                        put("deliveredLine", line(chart.deliveredLine))
                        put("dueDate", input["dueDate"]!!)
                        put("dueX", chart.dueX)
                        put(
                            "forecastLines",
                            JsonArray(
                                chart.forecastLines.map {
                                    buildJsonObject {
                                        put("date", it.date.toString())
                                        put("line", line(it.line))
                                        put("percentile", it.percentile)
                                        put("x", it.line.last().x)
                                    }
                                },
                            ),
                        )
                        put("months", JsonArray(chart.months.map { (month, x) -> buildJsonObject { put("month", month.toString()); put("x", x) } }))
                        put("points", chart.deliveredLine.size)
                        put("projectionDate", chart.projectionDate?.toString())
                        put("projectionLine", line(chart.projectionLine))
                        put("projectionX", chart.projectionLine.lastOrNull()?.x)
                        put("scopeLine", line(chart.scopeLine))
                        put("windowEnd", chart.windowEnd.toString())
                        put("windowStart", chart.windowStart.toString())
                        put("yMax", chart.yMax)
                    }
                }
            }
        },
        ("forecast" to "goNoGo") to cases { input ->
            fun items(key: String) = input[key]!!.jsonArray.map { it.jsonObject }.map {
                GateItem(it["id"]!!.jsonPrimitive.long, it["open"]!!.jsonPrimitive.boolean, it.text("workflowState"), it["mustHave"]!!.jsonPrimitive.boolean, it.longs("blockedBy")!!, it.longs("requestBlockers")!!)
            }
            val release = items("releaseItems")
            val result = goNoGo(release, release + items("otherItems"), input.strings("nearFinalStates")!!, input.text("dueDate")?.let(LocalDate::parse), input["slipDays"]!!.jsonPrimitive.intOrNull)
            buildJsonObject {
                put(
                    "checks",
                    JsonArray(
                        result.checks.map { check ->
                            buildJsonObject {
                                put("check", camel(check.check))
                                when (check.check) {
                                    GateCheck.ALL_CLOSED, GateCheck.REMAINING_NEAR_FINAL -> put("count", check.count)
                                    GateCheck.MUST_HAVE_CLOSED, GateCheck.NO_BLOCKED_ITEM -> put("items", numbers(check.items))
                                    GateCheck.DUE_DATE_SET -> put("dueDate", input["dueDate"]!!)
                                    GateCheck.NO_PROJECTED_SLIP -> {}
                                }
                                put("ok", check.ok)
                                if (check.check == GateCheck.NO_PROJECTED_SLIP) put("slipDays", check.count)
                            }
                        },
                    ),
                )
                put("go", result.go)
            }
        },
        ("forecast" to "weeklyThroughputSamples") to { fixture ->
            dated(fixture) { input, today ->
                JsonArray(weeklyThroughputSamples(flowItems(input), input.strings("nearFinalStates")!!, today, input["weeks"]!!.jsonPrimitive.int).map(::JsonPrimitive))
            }
        },
        ("forecast" to "teamThroughput") to measured { input, today ->
            val throughput = teamThroughput(flowItems(input), input.strings("nearFinalStates")!!, today, input["weeks"]!!.jsonPrimitive.int)
            buildJsonObject {
                put("basis", camel(throughput.basis))
                put("throughput", throughput.perWeek)
            }
        },
        ("forecast" to "monteCarloForecast") to measured { input, _ ->
            val samples = input["samples"]!!.jsonArray.map { it.jsonPrimitive.int }
            val forecast = monteCarloForecast(samples, input["remaining"]!!.jsonPrimitive.double, input["trials"]!!.jsonPrimitive.int)
            buildJsonObject {
                put("p50", forecast.p50)
                put("p85", forecast.p85)
                put("p95", forecast.p95)
                put("trials", forecast.trials)
            }
        },
        ("forecast" to "versionOrder") to cases { input -> JsonArray(versionOrder(input.strings("titles")!!).map(::JsonPrimitive)) },
        ("forecast" to "remainingEffort") to measured { input, _ ->
            val costs = input["costs"]!!.jsonObject.mapValues { it.value.jsonPrimitive.double }
            JsonPrimitive(remainingEffort(input["workItem"]!!.jsonObject.text("workflowState"), costs, input.strings("workflowStates")!!))
        },
        ("work-queues" to "interleave") to cases { input ->
            val lists = input["lists"]!!.jsonArray.map { list -> list.jsonArray.map { it.jsonPrimitive.content } }
            JsonArray(interleave(lists, input["weights"]!!.jsonArray.map { it.jsonPrimitive.int }).map(::JsonPrimitive))
        },
        ("work-queues" to "normalizeInitiatives") to cases { input ->
            val rows = input["initiatives"]!!.jsonArray.map { it.jsonObject }.map { row ->
                InitiativeRow(row.text("name")!!, row.strings("themes")!!, (row["weight"] as? JsonPrimitive)?.contentOrNull)
            }
            JsonArray(
                normalizeInitiatives(rows, input.text("themePrefix")!!).map {
                    buildJsonObject {
                        put("name", it.name)
                        put("themes", JsonArray(it.themes.map(::JsonPrimitive)))
                        put("weight", it.weight)
                    }
                },
            )
        },
    )

    /** build R9: every fixture is replayed or left out with its reason, a file with neither fails, so does a reason without its file, and the counts are printed. */
    @Test
    fun replaysEveryFixture() {
        // Both test tasks run in the module directory.
        val files = jsonFiles(Path("fixtures"))
        var replayed = 0
        val left = mutableSetOf<Pair<String, String>>()
        val missing = mutableListOf<String>()
        for (file in files) {
            val fixture = Json.parseToJsonElement(SystemFileSystem.source(file).buffered().use { it.readString() }).jsonObject
            val domain = fixture["domain"]!!.jsonPrimitive.content
            val key = domain to fixture["function"]!!.jsonPrimitive.content
            val replay = replays[key]
            when {
                replay != null -> replay(fixture).also { replayed++ }
                key in leftOut -> left += key
                else -> missing += file.toString()
            }
        }
        assertTrue(missing.isEmpty(), "fixtures with neither a replay nor a reason: ${missing.joinToString()}")
        assertEquals(emptySet(), leftOut.keys - left, "reasons without a fixture left out")
        assertEquals(emptySet(), leftOut.keys intersect replays.keys, "fixtures both replayed and left out")
        assertTrue(leftOut.values.all { Regex("(dropped, [a-z-]+\\.md|deferred, #\\d+): .+").matches(it) }, "a reason names its spec or its issue")
        println("conformance: $replayed files replayed, ${left.size} left out (dropped or deferred, each with its reason).")
    }

    private fun familyItem(item: JsonObject) = FamilyItem(
        item["id"]!!.jsonPrimitive.long,
        item.opt("title"),
        item.opt("description"),
        if (item.opt("state") == "closed") WorkItemState.CLOSED else WorkItemState.OPEN,
        (item["comments"] as? JsonArray).orEmpty().map { it.jsonObject }.map { HumanComment(it.opt("author"), it.opt("body"), it.opt("createdAt")) },
    )

    private fun family(parent: JsonObject) = WorkItemFamily(familyItem(parent), (parent["children"] as? JsonArray).orEmpty().map { familyItem(it.jsonObject) })

    /** A parent read from the stub tracker of a release-notes case: `"error"` stands for a request that failed. */
    private fun readParent(tracker: JsonObject, number: Long): WorkItemFamily = releaseParent(
        number,
        family = { (tracker["hierarchy"]?.jsonObject?.get("$it") as? JsonObject)?.let(::family) },
        item = { read ->
            (tracker["items"]?.jsonObject?.get("$read") as? JsonObject)?.let {
                WorkItem(read, it.opt("title"), if (it.opt("state") == "closed") WorkItemState.CLOSED else WorkItemState.OPEN, "", it.opt("description"))
            }
        },
        related = { (tracker["links"]?.jsonObject?.get("$it") as? JsonArray)?.map { link -> link.jsonPrimitive.long } },
    )

    private fun section(section: NoteSection) = buildJsonObject {
        put("item", section.item)
        put("heading", section.heading)
        put("body", section.body)
        put("order", section.order)
        put("included", section.included)
    }

    /** A replay that computes each case's output from its input and compares it with the expected one. */
    private fun cases(compute: (JsonObject) -> JsonElement): (JsonObject) -> Unit = { fixture ->
        for (case in fixture["cases"]!!.jsonArray.map { it.jsonObject }) {
            val name = "${fixture["function"]!!.jsonPrimitive.content}/${case["id"]!!.jsonPrimitive.content}"
            assertEquals(case["expected"], compute(case["input"]!!.jsonObject), name)
        }
    }

    /** A replay whose function reads the date of each case, its `today`; [expected] gives the answer of a case. */
    private fun dated(fixture: JsonObject, expected: (JsonObject) -> JsonElement = { it["expected"]!! }, compute: (JsonObject, String) -> JsonElement) {
        for (case in fixture["cases"]!!.jsonArray.map { it.jsonObject }) {
            val name = "${fixture["function"]!!.jsonPrimitive.content}/${case["id"]!!.jsonPrimitive.content}"
            assertEquals(expected(case), compute(case["input"]!!.jsonObject, case["today"]!!.jsonPrimitive.content), name)
        }
    }

    /** The work-queues cases whose answer `plan-order.md` changed: the queue of the reference, and the one that has all its lines now (work-queues § Decisions). */
    private val MOVED_QUEUES = mapOf(
        "lifted-blockers-and-cycles" to (Queue.INTEGRATED to Queue.ALMOST_FINISHED),
        "state-queues" to (Queue.INTEGRATED to Queue.ALMOST_FINISHED),
        "deferred-after-blockers" to (Queue.NEXT_TO_START to Queue.AFTER_UNBLOCKING),
    )

    /** The answer of the reference, its queue renamed and put in its place for a case of [MOVED_QUEUES]; any other difference still fails. */
    private fun withQueueMoved(case: JsonObject): JsonElement {
        val expected = case["expected"]!!
        val (from, to) = MOVED_QUEUES[case.text("id")] ?: return expected
        val queues = expected.jsonObject["queues"]!!.jsonArray.map { it.jsonObject }
            .map { if (it.text("queue") == camel(from)) JsonObject(it + ("queue" to JsonPrimitive(camel(to)))) else it }
            .sortedBy { queue -> Queue.entries.indexOfFirst { camel(it) == queue.text("queue") } }
        return JsonObject(expected.jsonObject + ("queues" to JsonArray(queues)))
    }

    /** The roadmap cases whose answer forecast R26 changed: how many of the first gaps of the reference are gone, and the overlaps now (forecast § Decisions). */
    private val PROJECTED_OVERLAPS = mapOf(
        "placement" to (1 to "[]"),
        "overlap-and-gap" to (0 to """[{"days": 16, "nextRelease": "v2.1.0", "release": "v2.0.0"}]"""),
        "overload" to (1 to """[{"days": 25, "nextRelease": "v3.1.0", "release": "v3.0.0"}]"""),
    )

    /** The answer of the reference, its overlaps and its gaps replaced for a case of [PROJECTED_OVERLAPS]; any other difference still fails. */
    private fun withProjectedOverlaps(case: JsonObject): JsonElement {
        val expected = case["expected"]!!
        val (gone, overlaps) = PROJECTED_OVERLAPS[case.text("id")] ?: return expected
        return JsonObject(expected.jsonObject + mapOf("gaps" to JsonArray(expected.jsonObject["gaps"]!!.jsonArray.drop(gone)), "overlaps" to Json.parseToJsonElement(overlaps)))
    }

    /**
     * A replay whose outputs are measures (conformance R6): a number matches within 1e-9, or within the gap the case's
     * `tolerance` gives its key; anything else is equal.
     */
    private fun measured(compute: (JsonObject, String) -> JsonElement): (JsonObject) -> Unit = { fixture ->
        for (case in fixture["cases"]!!.jsonArray.map { it.jsonObject }) {
            val name = "${fixture["function"]!!.jsonPrimitive.content}/${case["id"]!!.jsonPrimitive.content}"
            val expected = case["expected"]!!
            val actual = compute(case["input"]!!.jsonObject, case["today"]!!.jsonPrimitive.content)
            if (expected is JsonObject) {
                assertEquals(expected.keys, actual.jsonObject.keys, name)
                for ((key, value) in expected) {
                    assertClose(value, actual.jsonObject[key]!!, (case["tolerance"] as? JsonObject)?.get(key)?.jsonPrimitive?.double ?: 0.0, "$name/$key")
                }
            } else {
                assertClose(expected, actual, 0.0, name)
            }
        }
    }

    private fun assertClose(expected: JsonElement, actual: JsonElement, gap: Double, name: String) {
        val number = (expected as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull
        if (number == null) return assertEquals(expected, actual, name)
        val got = (actual as? JsonPrimitive)?.doubleOrNull
        assertTrue(got != null && abs(number - got) <= gap + 1e-9, "$name: expected $expected within $gap, got $actual")
    }

    /** The work items of a themes fixture, which gives only what an item has. */
    private fun themeItems(input: JsonObject): List<PlanItem> = input["items"]!!.jsonArray.map { it.jsonObject }.map { item ->
        fun text(key: String) = (item[key] as? JsonPrimitive)?.contentOrNull
        PlanItem(
            id = item["id"]!!.jsonPrimitive.long,
            open = text("open") != "false",
            workflowState = text("workflowState"),
            blocked = text("blocked") == "true",
            priority = text("priority")?.toInt(),
            importance = text("importance")?.let { name -> Importance.entries.single { camel(it) == name } },
            themes = item.strings("themes").orEmpty(),
            blockedBy = item.longs("blockedBy").orEmpty(),
            release = text("release"),
            releaseDue = text("releaseDue"),
        )
    }

    private fun themeRules(input: JsonObject) = ThemeRules(":", input.strings("workflowStates")!!, input.strings("nearFinalStates")!!, input.text("blockedState"))

    /** The figures of a theme as a themes fixture names them. */
    private fun figures(figures: ThemeFigures, label: String): Map<String, JsonElement> = mapOf(
        "byState" to JsonArray(
            figures.byState.map {
                buildJsonObject {
                    put("count", it.count)
                    put("nearFinal", it.nearFinal)
                    put("state", it.state)
                }
            },
        ),
        "closed" to JsonPrimitive(figures.closed),
        "closedPercent" to JsonPrimitive(figures.closedPercent),
        "label" to JsonPrimitive(label),
        "mustHave" to JsonPrimitive(figures.mustHave),
        "open" to JsonPrimitive(figures.open),
        "optional" to JsonPrimitive(figures.optional),
        "progress" to JsonPrimitive(figures.progress),
        "total" to JsonPrimitive(figures.total),
    )

    /** The work items of a weekly-report fixture: the workflow state is the item's one label. */
    private fun reportItems(input: JsonObject): List<WorkItem> = input["items"]!!.jsonArray.map { it.jsonObject }.map { item ->
        WorkItem(
            item["id"]!!.jsonPrimitive.long, "", if (item["open"]!!.jsonPrimitive.boolean) WorkItemState.OPEN else WorkItemState.CLOSED, "",
            labels = item.strings("labels").orEmpty() + listOfNotNull(item.text("workflowState")), milestone = item.text("release"), assignees = item.strings("assignees")!!,
            createdAt = item.text("createdAt"), updatedAt = (item["updatedAt"] as? JsonPrimitive)?.contentOrNull, closedAt = item.text("closedAt"), releaseSince = item.text("releaseSince"), blockedSince = item.text("blockedSince"),
        )
    }

    /** The window of a weekly-report fixture, from its period. */
    private fun reportWindow(input: JsonObject, today: String): ReportWindow {
        val period = input["period"]!!.jsonObject
        fun date(key: String) = (period[key] as? JsonPrimitive)?.contentOrNull?.let(LocalDate::parse)
        return reportWindow(reportItems(input), LocalDate.parse(today), (period["days"] as? JsonPrimitive)?.intOrNull ?: REPORT_DAYS, date("since"), date("until"))
    }

    /** The work items of a forecast fixture, as the forecast reads them. */
    private fun flowItems(input: JsonObject): List<FlowItem> = input["workItems"]!!.jsonArray.map { it.jsonObject }.map { item ->
        // A fixture gives the keys its function reads only.
        fun text(key: String) = (item[key] as? JsonPrimitive)?.contentOrNull
        FlowItem(item["id"]!!.jsonPrimitive.long, item["open"]!!.jsonPrimitive.boolean, text("closedAt"), text("workflowState"), text("stateSince"), text("release"), text("releaseDue"), text("createdAt"))
    }

    /** The work items of a work-queues fixture, as the planner sees them. */
    private fun planItems(input: JsonObject): List<PlanItem> = input["workItems"]!!.jsonArray.map { it.jsonObject }.map { item ->
        PlanItem(
            id = item["id"]!!.jsonPrimitive.long,
            open = item["open"]!!.jsonPrimitive.boolean,
            workflowState = item.text("workflowState"),
            blocked = item["blocked"]!!.jsonPrimitive.boolean,
            acceptance = item.text("acceptance"),
            priority = item.text("priority")?.toInt(),
            importance = item.text("importance")?.let { name -> Importance.entries.single { camel(it) == name } },
            themes = item.strings("themes")!!,
            blockedBy = item.longs("blockedBy")!!,
            requestBlockers = item.longs("requestBlockers")!!,
            assignees = item.strings("assignees")!!,
            dueDate = item.text("dueDate"),
            createdAt = item.text("createdAt"),
            stateSince = item.text("stateSince"),
            release = item.text("release"),
            releaseDue = item.text("releaseDue"),
        )
    }

    /** The queue rules of a work-queues fixture: its queues and acceptance values are named as [Queue] in camel case. */
    private fun queueRules(input: JsonObject): QueueRules {
        fun queue(name: String) = Queue.entries.single { camel(it) == name }
        return QueueRules(
            stateQueues = input["stateQueues"]!!.jsonObject.map { (name, states) -> queue(name) to states.jsonArray.map { it.jsonPrimitive.content } }.toMap(),
            acceptanceValues = input["acceptanceValues"]!!.jsonObject.map { (name, value) -> queue(name) to value.jsonPrimitive.content }.toMap(),
            nearFinalStates = input.strings("nearFinalStates")!!,
            solvableState = input.text("solvableState"),
        )
    }

    /** A work item of a backlog fixture; an absent key is the default of the fixtures' base item. */
    private fun backlogItem(item: JsonObject): WorkItem {
        val id = item["id"]!!.jsonPrimitive.long
        fun text(key: String) = (item[key] as? JsonPrimitive)?.contentOrNull
        return WorkItem(
            number = id,
            title = text("title") ?: "Item $id",
            state = if (item["open"]?.jsonPrimitive?.boolean == false) WorkItemState.CLOSED else WorkItemState.OPEN,
            webUrl = "https://tracker.example.org/group/app/-/issues/$id",
            labels = item.strings("labels").orEmpty(),
            milestone = text("release"),
            milestoneDueDate = text("releaseDue"),
            assignees = item.strings("assignees").orEmpty(),
            author = text("author"),
            createdAt = text("createdAt") ?: "2026-01-05T09:00:00Z",
            updatedAt = text("updatedAt") ?: "2026-03-10T09:00:00Z",
            closedAt = text("closedAt"),
            weight = (item["weight"] as? JsonPrimitive)?.contentOrNull?.toInt(),
        )
    }

    private fun triageItems(input: JsonObject) = input["workItems"]!!.jsonArray.map { it.jsonObject }.map { item ->
        WorkItem(
            item["id"]!!.jsonPrimitive.long, "", if (item["open"]!!.jsonPrimitive.boolean) WorkItemState.OPEN else WorkItemState.CLOSED, "",
            labels = item.strings("labels")!!, createdAt = item.text("createdAt"),
        )
    }

    /** The ratings of a priorities case, by stakeholder; `null` is no rating. */
    /** The reference's names of the rights, and the rewrite's keys. */
    private val RIGHTS = mapOf(
        "liaisons_read" to "links.read", "gitlab_read" to "delivery.read", "release_notes_read" to "releaseNotes.read", "history_read" to "history.read",
        "liaisons_write" to "links.write", "gitlab_issue_write" to "workItems.write", "gitlab_repo_manage" to "project.manage",
        "release_notes_write" to "releaseNotes.write", "settings_self" to "settings.own", "settings_admin" to "settings.admin",
    )
    private val OLDER_RIGHTS = Regex("\"(view|liaison_edit|gitlab_issue_edit)\"")

    private fun right(name: String) = RIGHTS[name] ?: name

    private fun rights(granted: Set<Permission>) = JsonArray(granted.map { permission -> RIGHTS.entries.single { it.value == permission.key }.key }.sorted().map(::JsonPrimitive))

    /** A role of a roles case, with the rewrite's keys. */
    private fun role(json: JsonObject) = Role(json.strings("caps").orEmpty().map(::right), json.text("pwd_hash").orEmpty(), json.text("salt").orEmpty(), enabled = json["enabled"]?.jsonPrimitive?.boolean ?: true)

    /** A role of a roles file case, as the rewrite's file writes it: the two renamed keys and the keys of the rights. */
    private fun fileRole(json: JsonObject) = JsonObject(
        json.entries.associate { (key, value) ->
            when (key) {
                "caps" -> "permissions" to if (value is JsonArray) JsonArray(value.map { if (it is JsonPrimitive && it.isString) JsonPrimitive(right(it.content)) else it }) else value
                "pwd_hash" -> "passwordHash" to value
                else -> key to value
            }
        },
    )

    /** A replay of the cases that do not name the reference's older rights. */
    private fun current(compute: (JsonObject) -> JsonElement): (JsonObject) -> Unit = { fixture ->
        for (case in fixture["cases"]!!.jsonArray.map { it.jsonObject }.filterNot { OLDER_RIGHTS.containsMatchIn(it["input"].toString()) }) {
            assertEquals(case["expected"], compute(case["input"]!!.jsonObject), "${fixture["function"]!!.jsonPrimitive.content}/${case["id"]!!.jsonPrimitive.content}")
        }
    }

    private fun reviews(ratings: JsonObject) = ratings.mapValues { Review((it.value as? JsonPrimitive)?.intOrNull) }

    /** The stakeholders of a priorities case, which gives their weights. */
    private fun raters(input: JsonObject) = input["stakeholders"]!!.jsonArray.map { it.jsonObject }.map { Stakeholder(it.text("id")!!, it.text("id")!!, it["weight"]!!.jsonPrimitive.double) }

    /** A link of the dashboard fixtures: its final priority is the mean of its ratings, and the owner is "amy" (links.md). */
    private fun linkRow(link: JsonObject): LinkRow {
        val ratings = (link["ratings"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.int }.orEmpty()
        // The reference counts work items without a delivery project as none; here the project is the profile's.
        val items = if ((link["project"] as? JsonPrimitive)?.contentOrNull == "") emptyList() else workItemIds(link.text("workItems").orEmpty())
        return LinkRow(
            RequestLink(
                link["request"]!!.jsonPrimitive.long, items,
                parent = (link["parent"] as? JsonPrimitive)?.contentOrNull?.toLong(),
                status = link.text("status").orEmpty(), batch = link.text("batch").orEmpty(), version = link.text("version"), closedAt = link.text("closedOn"),
            ),
            closed = link.text("workItemState") == "closed",
            priority = ratings.values.takeIf { it.isNotEmpty() }?.average(),
            myPriority = ratings["amy"],
        )
    }

    private fun burnPoint(point: BurnPoint) = buildJsonObject {
        put("date", point.date.toString())
        put("delivered", point.delivered)
        put("open", point.open)
        put("scope", point.scope)
    }

    private fun holidays(input: JsonObject): Set<LocalDate> = input.strings("holidays").orEmpty().map(LocalDate::parse).toSet()

    /** The reminder settings of a ci-robot fixture; its "no answer" label is the default one, which the items' flag stands for. */
    private fun reminderSettings(input: JsonObject): ReminderSettings = input["config"]!!.jsonObject.let {
        ReminderSettings(it.text("marker")!!, it.text("startDate")!!, it["delayDays"]!!.jsonPrimitive.int, it["followUpDays"]!!.jsonPrimitive.int, it["maxFollowUps"]!!.jsonPrimitive.int)
    }

    /** The criteria of a ci-robot fixture; `multiple` is what the prefix says, one colon or two. */
    private fun robotCriteria(input: JsonObject) =
        input["config"]!!.jsonObject["criteria"]!!.jsonArray.map { it.jsonObject }.map { Criterion(it.text("name")!!, it.text("prefix")!!) }

    private fun preciseThemes(input: JsonObject) = ROBOT_THEMES.takeIf { input["config"]!!.jsonObject["preciseTheme"]!!.jsonPrimitive.boolean }

    private fun robotItem(item: JsonObject, settings: ReminderSettings) = WorkItem(
        item["id"]!!.jsonPrimitive.long, "", if (item["open"]!!.jsonPrimitive.boolean) WorkItemState.OPEN else WorkItemState.CLOSED, "",
        description = (item["description"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
        labels = item.strings("labels")!! + listOfNotNull(settings.noAnswer.takeIf { item["noAnswer"]!!.jsonPrimitive.boolean }),
        assignees = item.strings("assignees")!!, author = item.text("author"), createdAt = item.text("createdAt"), updatedAt = item.text("updatedAt"),
    )

    /** The reminders a ci-robot fixture names by number under [key], each with the creation date the case gives it. */
    private fun robotReminders(input: JsonObject, key: String) = input.longs(key)!!.map { number ->
        val created = (input["createdAt"]!!.jsonObject["$number"] as? JsonPrimitive)?.contentOrNull
        Reminder(WorkItem(number, "", WorkItemState.OPEN, "", createdAt = created), emptyList())
    }

    private fun missing(entry: Missing) = buildJsonObject {
        put("kind", if (entry.rule == MissingRule.SUB_THEME) "preciseTheme" else "criterion")
        if (entry.rule != MissingRule.SUB_THEME) {
            put("multiple", entry.rule == MissingRule.SEVERAL)
            put("name", entry.name)
        }
        put("prefix", entry.prefix)
    }

    /** The section of a ci-robot fixture: the case's when it declares blockers, any other otherwise; the robot reads no context table. */
    private fun robotSection(input: JsonObject) = sectionFormat(
        buildJsonObject {
            put("section", input["section"] ?: Json.parseToJsonElement("""{"heading": "Blocked by", "workItemSource": "Tracker", "requestSource": "Request", "liftedWord": "lifted"}"""))
            put("contextMarkers", Json.parseToJsonElement("""{"start": "<!-- CONTEXT:START -->", "end": "<!-- CONTEXT:END -->"}"""))
        },
    )

    private fun JsonObject.text(key: String): String? = this[key]!!.jsonPrimitive.contentOrNull

    /** The text under [key], empty when the case leaves it out. */
    private fun JsonObject.opt(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.strings(key: String): List<String>? = (this[key] as? JsonArray)?.map { it.jsonPrimitive.content }

    private fun JsonObject.longs(key: String): List<Long>? = (this[key] as? JsonArray)?.map { it.jsonPrimitive.long }

    private fun numbers(values: List<Long>) = JsonArray(values.map(::JsonPrimitive))

    /** An enum constant's name as the fixtures write it: `DEVELOPMENT_FINISHED` is `developmentFinished`. */
    private fun camel(value: Enum<*>) = value.name.lowercase().split('_').let { it.first() + it.drop(1).joinToString("") { word -> word.replaceFirstChar(Char::uppercase) } }

    /** A work item of a dependencies fixture: absent keys are the model's defaults. */
    private fun item(input: JsonObject) = DependencyItem(
        id = input["id"]?.jsonPrimitive?.long ?: 0,
        open = input["open"]!!.jsonPrimitive.boolean,
        labels = input.strings("labels").orEmpty(),
        blockedBy = input.longs("blockedBy").orEmpty(),
        requestBlockers = input.longs("requestBlockers").orEmpty(),
        liftedRequests = input.longs("liftedRequests").orEmpty(),
        priority = (input["priority"] as? JsonPrimitive)?.contentOrNull?.toInt(),
        release = (input["release"] as? JsonPrimitive)?.contentOrNull,
    )

    /** The work items of a panel fixture: their workflow state is a label, as the engine reads it (dependencies R6). */
    private fun panelItems(input: JsonObject) = input["workItems"]!!.jsonArray.map { it.jsonObject }.map { item(it).copy(labels = listOfNotNull(it.text("workflowState"))) }

    private fun panelThemes(input: JsonObject) = input["workItems"]!!.jsonArray.map { it.jsonObject }.associate { it["id"]!!.jsonPrimitive.long to it.strings("themes").orEmpty() }

    private fun cause(cause: Cause?): JsonElement = cause?.let {
        buildJsonObject {
            put("kind", camel(it.kind))
            put("items", numbers(it.items))
        }
    } ?: JsonNull

    private fun row(row: BlockerRow) = buildJsonObject {
        put("id", row.id)
        put("source", camel(row.source))
        put("version", row.version)
        put("status", row.status)
        put("lifted", row.lifted)
    }

    /**
     * The section of a dependencies fixture: its heading, sources, lifted word and context markers; the texts it does not
     * give are invented here; the work-item link is the GitLab connector's, the request link that of the Redmine connector
     * (dependencies R45).
     */
    private fun sectionFormat(input: JsonObject): SectionFormat {
        val section = input["section"]!!.jsonObject
        return SectionFormat(
            headings = listOf(section.text("heading")!!),
            columns = listOf("Blocker", "Source", "Version", "Status", "Blocking"),
            workItemSource = section.text("workItemSource")!!,
            requestSource = section.text("requestSource")!!,
            liftedWords = listOf(section.text("liftedWord")!!),
            blockingWord = "**blocking**",
            openWord = "open",
            developmentFinishedWord = "development finished",
            closedWord = "closed",
            help = "_Add a work item number or a request link here._",
            table = Markers("<!-- BLOCKERS:START -->", "<!-- BLOCKERS:END -->"),
            syncMarker = "<!-- BLOCKERS:SYNC {ids} -->",
            contextMarkers = input["contextMarkers"]!!.jsonObject.let { Markers(it.text("start")!!, it.text("end")!!) },
            workItemLink = GitLabTracker.WORK_ITEM_LINK,
            requestLink = Regex(RedmineTracker.REQUEST_PATH + "(\\d+)"),
            workItemUrl = null,
            requestUrl = null,
        )
    }

    private fun markers(input: JsonObject) = input["steeringMarkers"]!!.jsonObject.let { Markers(it.text("start")!!, it.text("end")!!) }

    private fun timestamps(input: JsonObject) =
        input["timestampLines"]!!.jsonObject.let { TimestampLines(it.text("syncLinePrefix")!!, it.text("modifiedRowLabel")!!) }

    private fun workItemRules(input: JsonObject) =
        DescriptionRules(GitLabTracker.ATTACHMENTS, markers(input), listOf(input["section"]!!.jsonObject.text("heading")!!))

    /** The description of a failure (providers R6), in the fixture's shape. */
    private fun errorDescription(error: JsonObject): JsonObject = buildJsonObject {
        when (error.text("kind")) {
            "http" -> {
                val description = ErrorDescription.Http.of(error["status"]!!.jsonPrimitive.int, error.text("url")!!, error.text("body")!!)
                put("kind", "http")
                put("status", description.status)
                put("url", description.url)
                put("body", description.body)
            }
            else -> {
                val description = ErrorDescription.Network(error.text("error")!!, error.text("url")!!, error.text("detail")!!)
                put("kind", "network")
                put("error", description.error)
                put("url", description.url)
                put("detail", description.detail)
                put("tlsHint", description.tlsHint)
            }
        }
    }

    private fun problems(problems: List<DescriptionProblem>) = JsonArray(
        problems.map { problem ->
            buildJsonObject {
                when (problem) {
                    DescriptionProblem.Erased -> put("kind", "erased")
                    is DescriptionProblem.LostAttachments -> {
                        put("kind", "lostAttachments")
                        put("names", JsonArray(problem.names.map(::JsonPrimitive)))
                    }
                    is DescriptionProblem.LostLines -> {
                        put("kind", "lostLines")
                        put("lines", JsonArray(problem.lines.map(::JsonPrimitive)))
                        put("others", problem.others)
                    }
                }
            }
        },
    )

    private fun jsonFiles(directory: Path): List<Path> = SystemFileSystem.list(directory).sortedBy { it.name }.flatMap {
        when {
            SystemFileSystem.metadataOrNull(it)?.isDirectory == true -> jsonFiles(it)
            it.name.endsWith(".json") -> listOf(it)
            else -> emptyList()
        }
    }

    private companion object {
        // The reference's query endpoint, for the lock's own fixture; the GitLab connector declares none (providers R14).
        val READ_ONLY_PATHS = listOf("/api/graphql")
    }
}
