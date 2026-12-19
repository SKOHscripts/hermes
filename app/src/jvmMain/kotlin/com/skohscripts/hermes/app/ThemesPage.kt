package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.backlog.BacklogFilter
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.WorkQueueSettings
import com.skohscripts.hermes.core.queues.Importance
import com.skohscripts.hermes.core.queues.PlanItem
import com.skohscripts.hermes.core.queues.planItems
import com.skohscripts.hermes.core.themes.ThemeFigures
import com.skohscripts.hermes.core.themes.ThemeReport
import com.skohscripts.hermes.core.themes.ThemeRow
import com.skohscripts.hermes.core.themes.ThemeRules
import com.skohscripts.hermes.core.themes.itemsWithoutTheme
import com.skohscripts.hermes.core.themes.themeReport
import com.skohscripts.hermes.core.themes.themesOverview
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.Url
import io.ktor.http.encodeURLPathPart
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.BODY
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.HTML
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.head
import kotlinx.html.id
import kotlinx.html.lang
import kotlinx.html.li
import kotlinx.html.meta
import kotlinx.html.ol
import kotlinx.html.p
import kotlinx.html.progress
import kotlinx.html.script
import kotlinx.html.style
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import kotlinx.html.ul
import kotlinx.html.unsafe

/** What the pages of the themes read of the cache (themes R1): `null` plan items when the profile names no theme labels. */
private class Themes(val profile: Profile, val items: Map<Long, WorkItem>, val plan: List<PlanItem>?, val refreshedAt: String?) {
    val dependencies: DependencySettings? = profile.dependencies
    val rules: ThemeRules? = dependencies?.themes?.let { ThemeRules(it.separator, dependencies.workflowStates, dependencies.nearFinalStates, dependencies.blockedLabel) }
    val prefix: String = dependencies?.themes?.prefix.orEmpty()
}

private fun reportAddress(name: String) = "/themes/${name.encodeURLPathPart()}"

/** The pages of the themes (themes R1 to R9), read from the cache of [profile]'s project in [store]; they write nothing. */
internal fun Application.themesPages(profile: Profile, store: LocalStore) {
    val delivery = profile.deliveryTracker

    suspend fun themes() = withContext(Dispatchers.IO) {
        val cached = store.workItems(delivery.apiUrl, delivery.project)
        val dependencies = profile.dependencies?.takeIf { it.themes != null }
        Themes(
            profile, cached.associateBy { it.number },
            dependencies?.let { planItems(cached, it, profile.workQueues ?: WorkQueueSettings(), GitLabTracker.WORK_ITEM_LINK) }, store.refreshTime(delivery),
        )
    }

    fun HTML.page(title: String, heading: String, themes: Themes, content: BODY.(List<PlanItem>, ThemeRules) -> Unit) {
        lang = message("language")
        head {
            meta(charset = "utf-8")
            meta(name = "viewport", content = "width=device-width, initial-scale=1")
            title(title)
        }
        body {
            pagesNav("/themes")
            h1 { +heading }
            p { +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host) }
            p { +(themes.refreshedAt?.let { message("refresh.last", it) } ?: message("refresh.never")) }
            val plan = themes.plan
            val rules = themes.rules
            if (plan == null || rules == null) p { +message("themes.noProfile", profile.name) } else content(plan, rules)
        }
    }

    routing {
        get("/themes") {
            val themes = themes()
            call.respondHtml { page(message("themes.pageTitle"), message("themes.heading"), themes) { plan, rules -> overview(themes, plan, rules) } }
        }
        get("/themes/{name}") {
            val themes = themes()
            val name = call.parameters["name"].orEmpty()
            call.respondHtml {
                page(message("theme.pageTitle", themes.prefix + name), message("theme.heading", themes.prefix + name), themes) { plan, rules ->
                    report(themes, themeReport(plan, name, rules), plan.associateBy { it.id }, rules)
                }
            }
        }
    }
}

private fun FlowContent.progress(figures: ThemeFigures) {
    progress {
        max = "100"
        value = "${figures.progress}"
        attributes["aria-label"] = message("readiness.progress")
    }
    +" ${message("themes.progress", "${figures.progress}", "${figures.closedPercent}")}"
}

private fun states(figures: ThemeFigures) =
    figures.byState.joinToString(" · ") { message(if (it.nearFinal) "themes.state.nearFinal" else "themes.state", it.state, "${it.count}") }

private fun FlowContent.item(themes: Themes, number: Long) {
    linked("#$number", themes.items[number]?.webUrl ?: themes.dependencies?.workItemAddress?.replace("{id}", "$number"))
}

private fun BODY.overview(themes: Themes, plan: List<PlanItem>, rules: ThemeRules) {
    val rows = themesOverview(plan, rules)
    p { +message("themes.count", rows.size) }
    if (rows.isNotEmpty()) {
        table {
            thead {
                tr { for (column in listOf("theme", "total", "closed", "open", "mustHave", "optional", "progress", "states", "withoutState")) th(ThScope.col) { +message("themes.column.$column") } }
            }
            tbody { for (row in rows) overviewRow(themes, row) }
        }
    }
    val orphans = itemsWithoutTheme(plan)
    h2 { +message("themes.orphans", "${orphans.size}") }
    if (orphans.isEmpty()) return p { +message("themes.orphans.none") }
    ul {
        for (orphan in orphans) {
            li {
                item(themes, orphan.id)
                +" ${themes.items[orphan.id]?.title.orEmpty()} · "
                a(href = "/work-items/${orphan.id}/edit") { +message("themes.assign") }
            }
        }
    }
}

private fun kotlinx.html.TBODY.overviewRow(themes: Themes, row: ThemeRow) = tr {
    td {
        // The tree of the themes: a level deeper, a step to the right.
        if (row.depth > 0) style = "padding-left: ${row.depth * 1.5}em;"
        a(href = reportAddress(row.name)) { +row.shortName }
        +" (${themes.prefix}${row.name})"
    }
    val figures = row.figures
    for (count in listOf(figures.total, figures.closed, figures.open, figures.mustHave, figures.optional)) td { +"$count" }
    td { progress(figures) }
    td { +states(figures) }
    td { +"${row.withoutState}" }
}

/** What a line says of an open item after its title (themes R8): its state, its release, its assignees and what it waits for. */
private fun FlowContent.line(themes: Themes, report: ThemeReport, planned: PlanItem) {
    val cached = themes.items[planned.id]
    item(themes, planned.id)
    val marks = listOfNotNull(
        planned.priority?.let { message("theme.line.priority", "$it") },
        when (planned.importance) {
            Importance.MUST_HAVE -> message("theme.line.mustHave")
            Importance.OPTIONAL -> message("theme.line.optional")
            null -> null
        },
    )
    +" "
    if (marks.isNotEmpty()) +"[${marks.joinToString(" · ")}] "
    +cached?.title.orEmpty()
    val due = cached?.milestoneDueDate?.take(10)
    val parts = listOf(
        if (planned.blocked) message("theme.line.blocked") else planned.workflowState ?: message("theme.line.noState"),
        when {
            planned.release == null -> message("theme.line.noRelease")
            due == null -> message("theme.line.release.noDue", planned.release!!)
            else -> message("theme.line.release", planned.release!!, due)
        },
        planned.assignees.joinToString().ifEmpty { message("report.unassigned") },
    )
    +" · ${parts.joinToString(" · ")}"
    val blockers = report.openBlockers[planned.id].orEmpty()
    if (blockers.isEmpty() && planned.requestBlockers.isEmpty()) return
    +" · ${message("theme.line.blockedBy")} "
    blockers.forEachIndexed { index, blocker ->
        if (index > 0) +", "
        item(themes, blocker)
    }
    planned.requestBlockers.forEachIndexed { index, request ->
        if (index > 0 || blockers.isNotEmpty()) +", "
        linked("${themes.dependencies!!.requestSource} #$request", themes.dependencies.requestAddress?.replace("{id}", "$request"))
    }
}

private fun BODY.report(themes: Themes, report: ThemeReport, planned: Map<Long, PlanItem>, rules: ThemeRules) {
    val figures = report.figures
    val label = themes.prefix + report.name
    p {
        a(href = "/themes") { +message("theme.back") }
        +" · "
        a(href = address(BacklogFilter(label = label))) { +message("theme.items") }
    }
    if (figures.total == 0) return p { +message("theme.empty", label) }
    p {
        +listOfNotNull(
            message("theme.total", figures.total), message("theme.closed", "${figures.closed}"), message("theme.open", "${figures.open}"),
            message("theme.mustHave", "${figures.mustHave}"), message("theme.optional", "${figures.optional}"),
            message("theme.withoutState", "${report.withoutState.size}").takeIf { report.withoutState.isNotEmpty() },
            message("theme.blocked", "${report.blockedCount}").takeIf { report.blockedCount > 0 },
        ).joinToString(" · ")
    }
    p { progress(figures) }

    h2 { +message("theme.byState") }
    if (figures.open == 0) {
        p { +message("theme.byState.none") }
    } else {
        ul {
            for (state in figures.byState) li { +message(if (state.nearFinal) "themes.state.nearFinal" else "themes.state", state.state, "${state.count}") }
            if (report.withoutState.isNotEmpty()) {
                li {
                    +message("theme.noState", "${report.withoutState.size}")
                    ul {
                        for (number in report.withoutState) {
                            li {
                                item(themes, number)
                                +" ${themes.items[number]?.title.orEmpty()} · ${themes.items[number]?.assignees?.joinToString().orEmpty().ifEmpty { message("report.unassigned") }}"
                            }
                        }
                    }
                }
            }
        }
    }

    h2 { +message("theme.open.heading", "${figures.open}") }
    if (figures.open == 0) {
        p { +message("theme.open.none") }
    } else {
        p {
            button(type = ButtonType.button) {
                id = "copy-plan"
                attributes["data-done"] = message("copy.done")
                attributes["data-failed"] = message("copy.failed")
                +message("theme.copy")
            }
        }
        // The block the button copies (themes R8): its title, its figures, then the open items in the order to handle them.
        div {
            id = "plan-copy"
            p { +message("theme.copy.title", label, figures.total, "${figures.progress}") }
            ul {
                li { +message("theme.copy.closed", "${figures.closed}", "${figures.closedPercent}") }
                li {
                    val mustHave = themes.dependencies?.mustHave?.milestone?.let { message("theme.copy.mustHave.release", "${figures.mustHave}", it) } ?: message("theme.mustHave", "${figures.mustHave}")
                    +message("theme.copy.open", "${figures.open}", mustHave, "${figures.optional}")
                }
                if (report.blockedCount > 0) li { +message("theme.copy.blocked", report.blockedCount) }
                if (report.withoutState.isNotEmpty()) li { +message("theme.copy.withoutState", report.withoutState.size) }
                for (state in figures.byState) li { +message(if (state.nearFinal) "theme.copy.state.nearFinal" else "themes.state", state.state, "${state.count}") }
            }
            ol { for (number in report.openItems) li { line(themes, report, planned.getValue(number)) } }
        }
        script { unsafe { +COPY_SCRIPT } }
    }

    h2 { +message("theme.closed.heading", "${figures.closed}") }
    if (figures.closed == 0) return p { +message("report.none") }
    ul {
        for (number in report.closedItems) {
            li {
                item(themes, number)
                +" ${themes.items[number]?.title.orEmpty()} · ${themes.items[number]?.assignees?.joinToString().orEmpty().ifEmpty { message("report.unassigned") }}"
            }
        }
    }
}
