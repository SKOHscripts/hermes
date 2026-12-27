package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.releasenotes.COMPONENT_FIELDS
import com.skohscripts.hermes.core.releasenotes.ReleaseNote
import com.skohscripts.hermes.core.releasenotes.componentTable
import com.skohscripts.hermes.core.releasenotes.defaultTitle
import com.skohscripts.hermes.core.releasenotes.draftSections
import com.skohscripts.hermes.core.releasenotes.draftState
import com.skohscripts.hermes.core.releasenotes.imageSources
import com.skohscripts.hermes.core.releasenotes.parentNumbers
import com.skohscripts.hermes.core.releasenotes.releaseParent
import com.skohscripts.hermes.core.releasenotes.resyncMerge
import com.skohscripts.hermes.core.releasenotes.withParents
import com.skohscripts.hermes.reports.ImageCounts
import com.skohscripts.hermes.reports.NotePdfTexts
import com.skohscripts.hermes.reports.embedImages
import com.skohscripts.hermes.reports.pdf
import com.skohscripts.hermes.reports.releaseNoteHtml
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.path
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.MAIN
import kotlinx.html.ButtonType
import kotlinx.html.DIV
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.FormMethod
import kotlinx.html.SPAN
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.checkBoxInput
import kotlinx.html.fieldSet
import kotlinx.html.form
import kotlinx.html.h2
import kotlinx.html.hidden
import kotlinx.html.id
import kotlinx.html.label
import kotlinx.html.legend
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.script
import kotlinx.html.span
import kotlinx.html.stream.createHTML
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.textArea
import kotlinx.html.textInput
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import kotlinx.html.unsafe
import java.time.Instant

/** The longest title of a draft, as the reference's form (REL-07). */
private const val TITLE_LENGTH = 500

/** A text of a form as the store keeps it: a browser sends the line ends of a text area as CR LF. */
private fun String?.lines() = orEmpty().replace("\r\n", "\n")

/** An upload reference of the tracker, wherever a text holds it (release-notes R14). */
private val UPLOAD_HINT = Regex("/uploads/[0-9a-f]{32}/")

/**
 * The pages of the release notes (release-notes R5 to R14): the drafts of [profile]'s project, kept in [store] and
 * drafted from what [tracker] reads; nothing is written to the tracker.
 */
internal fun Application.releaseNotesPages(
    profile: Profile,
    tracker: DeliveryTracker,
    store: LocalStore,
    notice: Notice,
    err: (String) -> Unit,
    today: () -> String = { java.time.LocalDate.now().toString() },
) {
    val delivery = profile.deliveryTracker

    /** [note] with the images of its printed texts embedded (release-notes R14); what became of them is logged. */
    suspend fun withImages(note: ReleaseNote): ReleaseNote {
        val trackerUrl = delivery.apiUrl.trimEnd('/').removeSuffix("/api/v4")
        var counts = ImageCounts()
        suspend fun embedded(text: String): String {
            val (result, counted) = embedImages(text, { imageSources(it, trackerUrl, delivery.project) }) { address ->
                try {
                    if (Capability.ATTACHMENTS in tracker.capabilities) tracker.attachment(address) else null
                } catch (e: TrackerException) {
                    err(catalogueText("releaseNote.images.failed", address, e.message.orEmpty()))
                    null
                }
            }
            counts += counted
            return result
        }
        val printed = note.copy(intro = embedded(note.intro), extra = embedded(note.extra), sections = note.sections.map { if (it.included) it.copy(body = embedded(it.body)) else it })
        val hints = (listOf(note.intro, note.extra) + note.sections.filter { it.included }.map { it.body }).sumOf { UPLOAD_HINT.findAll(it).count() }
        if (counts.found > 0) {
            err(catalogueText("releaseNote.images", "${note.id}", "${counts.found}", "${counts.embedded}", "${counts.unresolved}", "${counts.failed}", "${counts.skipped}"))
        } else if (hints > 0) {
            err(catalogueText("releaseNote.images.unrecognised", "${note.id}", "$hints"))
        }
        return printed
    }

    /** The parents [numbers] with their children (release-notes R2), and what the tracker failed to answer. */
    suspend fun families(numbers: List<Long>): Pair<List<WorkItemFamily>, List<String>> {
        val failures = mutableListOf<String>()
        suspend fun <T> attempt(what: String, read: suspend () -> T): T? = try {
            read()
        } catch (e: TrackerException) {
            failures += "$what: ${e.message.orEmpty()}"
            null
        }
        val families = numbers.map { number ->
            releaseParent(
                number,
                family = { if (Capability.HIERARCHY in tracker.capabilities) attempt(message("releaseNotes.read.children", "$it")) { tracker.family(it) } else null },
                item = { attempt(message("releaseNotes.read.item", "$it")) { tracker.workItem(it) } },
                related = {
                    if (Capability.LINKS !in tracker.capabilities) {
                        null
                    } else {
                        // A link to a work item of another project gives a number that is not one of this project.
                        attempt(message("releaseNotes.read.related", "$it")) { tracker.workItem(it).projectId.let { home -> tracker.links(it).filter { link -> link.projectId == home }.map { link -> link.number } } }
                    }
                },
            )
        }
        failures.forEach { err("release notes: $it") }
        return families to failures
    }

    fun failed(failures: List<String>) = failures.takeIf { it.isNotEmpty() }?.let { message("releaseNotes.failures", it.size, it.first()) }

    suspend fun draft(call: ApplicationCall): ReleaseNote? =
        call.parameters["id"]?.toLongOrNull()?.let { withContext(Dispatchers.IO) { store.releaseNote(delivery.apiUrl, delivery.project, it) } }

    fun MAIN.header(heading: String, actions: (DIV.() -> Unit)? = null) {
        pageTitle(heading, { +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host) }, actions = actions)
        lastNotice(notice.take())
    }

    routing {
        get("/release-notes") {
            val drafts = withContext(Dispatchers.IO) { store.releaseNotes(delivery.apiUrl, delivery.project) }
            call.respondHtml {
                pageHead(message("releaseNotes.pageTitle"))
                page("/release-notes", call.viewer) {
                    header(message("releaseNotes.heading"))
                    p { +message("releaseNotes.intro") }
                    if (drafts.isEmpty()) {
                        empty(message("releaseNotes.none"), id = "drafts")
                    } else {
                        cardTable(message("releaseNotes.heading"), captioned = false, id = "drafts") {
                            thead { tr { for (column in listOf("title", "parents", "sections", "state", "modified", "pdf")) th(ThScope.col) { +message("releaseNotes.column.$column") } } }
                            tbody {
                                for (note in drafts) {
                                    tr {
                                        td { a(href = "/release-notes/${note.id}") { +note.title } }
                                        td { span(MONO) { +note.parents.joinToString { "#$it" } } }
                                        td { +"${note.sections.size}" }
                                        td { draftChip(note) }
                                        td { span(MONO) { +localTime(Instant.ofEpochMilli(note.updatedAt)) } }
                                        td { a(href = "/release-notes/${note.id}/export.pdf") { +message("releaseNotes.column.pdf") } }
                                    }
                                }
                            }
                        }
                    }
                    h2 { +message("releaseNotes.new") }
                    form(action = "/release-notes", method = FormMethod.post) {
                        p {
                            label {
                                +"${message("releaseNotes.parents")} "
                                textInput(name = "parents") { required = true }
                            }
                        }
                        p {
                            label {
                                +"${message("releaseNotes.titleOptional")} "
                                textInput(name = "title") { maxLength = "$TITLE_LENGTH" }
                            }
                        }
                        p { button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("releaseNotes.create") } }
                    }
                }
            }
        }
        post("/release-notes") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val form = call.receiveParameters()
            val numbers = parentNumbers(form["parents"].orEmpty().split(Regex("[\\s,;]+")))
            if (numbers.isEmpty()) {
                notice.set(message("releaseNotes.noParent"), failed = true)
                return@post call.seeOther("/release-notes")
            }
            val (families, failures) = families(numbers)
            // A number that names nothing readable would give a draft of one empty section.
            families.firstOrNull { it.unreadable() }?.let {
                notice.set(listOfNotNull(message("releaseNotes.unreadable", "${it.parent.number}"), failed(failures)).joinToString(" "), failed = true)
                return@post call.seeOther("/release-notes")
            }
            val sections = draftSections(families, message("releaseNotes.comments"))
            val title = form["title"].orEmpty().trim().take(TITLE_LENGTH).ifEmpty { defaultTitle(families.map { it.parent }, message("releaseNotes.name")) }
            val id = withContext(Dispatchers.IO) { store.createReleaseNote(delivery.apiUrl, delivery.project, ReleaseNote(numbers, title, sections)) }
            notice.set(listOfNotNull(message("releaseNotes.created", sections.size), failed(failures)).joinToString(" "), failed = failures.isNotEmpty())
            call.seeOther("/release-notes/$id")
        }
        get("/release-notes/{id}") {
            val note = draft(call) ?: return@get call.respond(HttpStatusCode.NotFound)
            call.respondHtml {
                pageHead(message("releaseNote.pageTitle"))
                page(call.request.path(), call.viewer) {
                    header(note.title) {
                        a(href = "/release-notes/${note.id}/export.pdf", classes = LINK_BUTTON) { +message("releaseNote.export") }
                        a(href = "/release-notes", classes = LINK_BUTTON) { +message("releaseNote.back") }
                    }
                    p {
                        span { draftLine(note) }
                        // What the script of R17 shows: that it saved, or, in an alert, that it could not. Said
                        // politely to a screen reader, without the role of a notice, which the page draws as a block.
                        +" "
                        span(SECONDARY) {
                            id = "draft-saved"
                            attributes["aria-live"] = "polite"
                            hidden = true
                            +message("releaseNote.autosaved")
                        }
                    }
                    p {
                        id = "draft-failed"
                        role = "alert"
                        hidden = true
                        +message("releaseNote.autosaveFailed")
                    }
                    editForm(note)
                    form(action = "/release-notes/${note.id}/refresh", method = FormMethod.post) {
                        p {
                            button(type = ButtonType.submit) { +message("releaseNote.resync") }
                            +" ${message("releaseNote.resync.hint")}"
                        }
                    }
                    form(action = "/release-notes/${note.id}/delete", method = FormMethod.post) {
                        p {
                            label {
                                checkBoxInput(name = "confirm") {
                                    value = "yes"
                                    required = true
                                }
                                +" ${message("releaseNote.confirmDelete")}"
                            }
                            +" "
                            button(type = ButtonType.submit) { +message("releaseNote.delete") }
                        }
                    }
                    script { unsafe { +AUTOSAVE_SCRIPT } }
                }
            }
        }
        get("/release-notes/{id}/export.pdf") {
            val note = draft(call) ?: return@get call.respond(HttpStatusCode.NotFound)
            // The texts of a file: as the catalogue holds them (application-theme R25).
            val texts = NotePdfTexts(
                catalogueText("releaseNotes.name"), catalogueText("releaseNote.pdf.generated", today()), catalogueText("releaseNote.pdf.summary"), catalogueText("releaseNote.pdf.details"),
                catalogueText("releaseNote.extra"), catalogueText("releaseNote.pdf.noContent"), catalogueText("releaseNote.pdf.noSection"), COMPONENT_FIELDS.associateWith { catalogueText("releaseNote.field.$it") },
            )
            val printed = withImages(note)
            val bytes = withContext(Dispatchers.Default) { pdf(releaseNoteHtml(printed, texts)) }
            call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"release-note-${note.id}.pdf\"")
            call.respondBytes(bytes, ContentType.Application.Pdf)
        }
        post("/release-notes/{id}") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val note = draft(call) ?: return@post call.respond(HttpStatusCode.NotFound)
            val form = call.receiveParameters()
            val saved = note.copy(
                title = form["title"].orEmpty().trim().take(TITLE_LENGTH).ifEmpty { note.title },
                intro = form["intro"].lines(),
                extra = form["extra"].lines(),
                components = componentTable(COMPONENT_FIELDS.associateWith { form.getAll(it).orEmpty() }),
                // A section the form does not carry stays as it is; an unticked box is not sent.
                sections = note.sections.map { section ->
                    val heading = form["heading-${section.item}"] ?: return@map section
                    section.copy(heading = heading, body = form["body-${section.item}"].lines(), included = form["included-${section.item}"] != null)
                },
            )
            withContext(Dispatchers.IO) { store.saveReleaseNote(delivery.apiUrl, delivery.project, saved) }
            if (form["background"] != null) {
                // The save of the script (release-notes R17): no notice, no parent, and the line in place of the page.
                val kept = draft(call) ?: return@post call.respond(HttpStatusCode.NotFound)
                return@post call.respondText(createHTML(prettyPrint = false).span { draftLine(kept) }, ContentType.Text.Html)
            }
            val said = mutableListOf(message("releaseNote.saved"))
            var incomplete = false
            // The parents typed are added once the form is saved (release-notes R16): nothing typed is lost to a read.
            val typed = parentNumbers(form["parents"].orEmpty().split(Regex("[\\s,;]+")))
            if (typed.isNotEmpty()) {
                val (known, asked) = typed.partition { it in saved.parents }
                val (read, failures) = families(asked)
                val (unreadable, added) = read.partition { it.unreadable() }
                if (added.isNotEmpty()) {
                    val grown = withParents(saved, added, message("releaseNotes.comments"))
                    withContext(Dispatchers.IO) { store.saveReleaseNote(delivery.apiUrl, delivery.project, grown) }
                    said += message("releaseNote.added", added.size, grown.sections.size - saved.sections.size)
                }
                if (known.isNotEmpty()) said += message("releaseNote.alreadyParent", known.joinToString { "#$it" })
                if (unreadable.isNotEmpty()) said += message("releaseNote.notAdded", unreadable.joinToString { "#${it.parent.number}" })
                failed(failures)?.let { said += it }
                // The form is saved; a parent that could not be read or added is what failed (application-theme R27).
                incomplete = unreadable.isNotEmpty() || failures.isNotEmpty()
            }
            notice.set(said.joinToString(" "), failed = incomplete)
            call.seeOther("/release-notes/${note.id}")
        }
        post("/release-notes/{id}/refresh") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val note = draft(call) ?: return@post call.respond(HttpStatusCode.NotFound)
            val (families, failures) = families(note.parents)
            // A read that failed must not cost the sections of the work items it would have given.
            val sections = resyncMerge(note.sections, draftSections(families, message("releaseNotes.comments")), keepMissing = failures.isNotEmpty())
            withContext(Dispatchers.IO) { store.saveReleaseNote(delivery.apiUrl, delivery.project, note.copy(sections = sections)) }
            val known = note.sections.map { it.item }.toSet()
            val added = sections.count { it.item !in known }
            notice.set(listOfNotNull(message("releaseNote.resynced", added, note.sections.size + added - sections.size), failed(failures)?.let { "$it ${message("releaseNote.keptAll")}" }).joinToString(" "), failed = failures.isNotEmpty())
            call.seeOther("/release-notes/${note.id}")
        }
        post("/release-notes/{id}/delete") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val note = draft(call) ?: return@post call.respond(HttpStatusCode.NotFound)
            if (call.receiveParameters()["confirm"] != "yes") {
                notice.set(message("releaseNote.notConfirmed"), failed = true)
                return@post call.seeOther("/release-notes/${note.id}")
            }
            withContext(Dispatchers.IO) { store.deleteReleaseNote(delivery.apiUrl, delivery.project, note.id) }
            notice.set(message("releaseNote.deleted", note.title))
            call.seeOther("/release-notes")
        }
    }
}

/** The state of a draft in its chip (release-notes R15): what its PDF would lack, outlined, or "ready". */
/** A parent that names nothing readable (release-notes R6): no title, no description and no child. */
private fun WorkItemFamily.unreadable() = parent.title.isEmpty() && parent.description.isEmpty() && children.isEmpty()

/** The script that saves a draft as it is typed (release-notes R17), written in its page. */
private val AUTOSAVE_SCRIPT: String = ReleaseNote::class.java.getResource("/release-note.js")!!.readText()

/** The element of the line of a draft, which the script replaces by the one a save answers (release-notes R17). */
private const val DRAFT_LINE = "draft-line"

/**
 * The line of a draft (release-notes R7): its parents, its sections, its last save and its state, in the element the
 * save of the script answers alone (R17).
 */
private fun SPAN.draftLine(note: ReleaseNote) {
    id = DRAFT_LINE
    +"${message("releaseNote.parents")} "
    span(MONO) { +note.parents.joinToString { "#$it" } }
    +" · ${message("releaseNote.sectionCount", note.sections.size)} · ${message("releaseNote.lastSaved")} "
    span(MONO) { +localTime(Instant.ofEpochMilli(note.updatedAt)) }
    +" "
    draftChip(note)
}

private fun FlowOrPhrasingContent.draftChip(note: ReleaseNote) {
    val state = draftState(note)
    when {
        state.included == 0 -> chip(message("releaseNote.state.noSection"), "short")
        state.withoutText > 0 -> chip(message("releaseNote.state.withoutText", state.withoutText), "short")
        else -> chip(message("releaseNote.state.ready"))
    }
}

/** The form that saves a draft (release-notes R7): its title, summary, header table, sections and final section. */
private fun FlowContent.editForm(note: ReleaseNote) = form(action = "/release-notes/${note.id}", method = FormMethod.post) {
    // The script of R17 finds the form by this attribute, which names the line to replace.
    attributes["data-autosave"] = DRAFT_LINE
    fun area(key: String, name: String, text: String, rows: Int) = p {
        label {
            +"${message(key)} "
            textArea(rows = "$rows", cols = "100") {
                this.name = name
                +text
            }
        }
    }
    p {
        label {
            +"${message("releaseNotes.title")} "
            textInput(name = "title") {
                value = note.title
                required = true
                maxLength = "$TITLE_LENGTH"
                size = "80"
            }
        }
    }
    area("releaseNote.summary", "intro", note.intro, 4)
    h2 { +message("releaseNote.components") }
    p { +message("releaseNote.components.hint") }
    // One empty component after the others: filled, it is kept, and the next display offers another.
    for ((index, component) in (note.components + mapOf<String, String>()).withIndex()) {
        fieldSet {
            legend { +(if (index < note.components.size) message("releaseNote.component", "${index + 1}") else message("releaseNote.component.new")) }
            for (field in COMPONENT_FIELDS) {
                label {
                    +"${message("releaseNote.field.$field")} "
                    textInput(name = field) { value = component[field].orEmpty() }
                }
                +" "
            }
        }
    }
    h2 { +message("releaseNote.sections", "${note.sections.size}") }
    for (section in note.sections.sortedBy { it.order }) {
        fieldSet {
            legend {
                span(MONO) { +"#${section.item}" }
                // What the PDF will do of the section, said where it is edited (release-notes R15). Both chips are
                // written, the one that does not apply hidden: the script of R17 shows and hides them as it is typed.
                +" "
                span("chip") {
                    id = "left-out-${section.item}"
                    hidden = section.included
                    +message("releaseNote.section.leftOut")
                }
                span("chip chip-watch") {
                    id = "no-text-${section.item}"
                    hidden = !section.included || section.body.isNotBlank()
                    +message("releaseNote.section.noText")
                }
            }
            p {
                label {
                    checkBoxInput(name = "included-${section.item}") { checked = section.included }
                    +" ${message("releaseNote.include")}"
                }
                +" "
                label {
                    +"${message("releaseNote.sectionHeading")} "
                    textInput(name = "heading-${section.item}") {
                        value = section.heading
                        size = "80"
                    }
                }
            }
            area("releaseNote.sectionBody", "body-${section.item}", section.body, 8)
        }
    }
    // Parents added along the way (release-notes R16): a field of this form, so that what is typed is saved with them.
    p {
        label {
            +"${message("releaseNote.addParents")} "
            textInput(name = "parents")
        }
        +" "
        button(type = ButtonType.submit) { +message("releaseNote.add") }
    }
    note { +message("releaseNote.add.hint") }
    h2 { +message("releaseNote.extra") }
    area("releaseNote.extra.hint", "extra", note.extra, 6)
    p { button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("releaseNote.save") } }
    note { +message("releaseNote.export.hint") }
    p(SECONDARY) {
        id = "draft-autosave"
        hidden = true
        +message("releaseNote.autosave")
    }
}
