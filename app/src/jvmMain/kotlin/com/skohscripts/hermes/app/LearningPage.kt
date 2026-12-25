package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.profile.LearningSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.BaseCopy
import com.skohscripts.hermes.storage.LearningCopies
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.ThScope
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.caption
import kotlinx.html.dl
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.span
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

/** A size of file as a page shows it, in units of a thousand: "512 B", "2.1 kB", "16.0 MB". */
internal fun fileSize(bytes: Long): String = when {
    bytes < 1_000 -> message("size.B", "$bytes")
    bytes < 1_000_000 -> message("size.kB", String.format(Locale.ROOT, "%.1f", bytes / 1e3))
    bytes < 1_000_000_000 -> message("size.MB", String.format(Locale.ROOT, "%.1f", bytes / 1e6))
    else -> message("size.GB", String.format(Locale.ROOT, "%.1f", bytes / 1e9))
}

/** What the files of a base that no record holds open are, in the data [directory]: the base and what SQLite left beside it. */
private fun baseFiles(directory: Path) = listOf("", "-journal", "-wal", "-shm").map { directory.resolve(LEARNING_FILE + it) }

/**
 * Forgets the base of the data [directory] while no record holds it open (machine-learning R8): its file and its
 * automatic copies are deleted, and nothing else; the number of copies deleted.
 */
internal fun forgetFiles(directory: Path): Int {
    baseFiles(directory).forEach(Files::deleteIfExists)
    return LearningCopies(directory.resolve(COPIES_DIRECTORY)).clear().size
}

/**
 * The learning page (machine-learning R35) and "Forget what was learned" (R8). [record] is the record of the run,
 * `null` when nothing is recorded; [dataFolder] the data directory, which a demo does not have; [start] what HERMES
 * said of the base when it started, shown as it was said.
 */
internal fun Application.learningPage(profile: Profile, record: Record?, dataFolder: Path?, start: List<String>, notice: Notice) {
    val keeps = profile.learning ?: LearningSettings()
    routing {
        get("/learning") {
            val shown = notice.take()
            // What the base holds, or why it could not be read.
            val state = record?.let { open -> runCatching { open.state() } }
            val copies: List<BaseCopy> = dataFolder?.let { withContext(Dispatchers.IO) { LearningCopies(it.resolve(COPIES_DIRECTORY)).list() } }.orEmpty()
            val aside = dataFolder?.let { withContext(Dispatchers.IO) { basesSetAside(it).map { file -> file.fileName.toString() } } }.orEmpty()
            val baseBytes = dataFolder?.resolve(LEARNING_FILE)?.let { file -> withContext(Dispatchers.IO) { if (Files.isRegularFile(file)) Files.size(file) else null } }
            val viewer = call.viewer
            call.respondHtml {
                pageHead(message("learning.pageTitle"))
                body {
                    pagesNav("/learning", viewer)
                    // The base pools every project of the installation: no project line under the title (application-theme R5).
                    h1 { +message("learning.heading") }
                    shown?.let {
                        p {
                            role = "status"
                            +it
                        }
                    }
                    p { +message("learning.line") }

                    h2 { +message("learning.record.heading") }
                    val held = state?.getOrNull()
                    when {
                        dataFolder == null -> p { +message("learning.record.demo") }
                        held != null -> p {
                            val since = held.counts.since
                            if (since == null) +message("learning.record.empty") else +message("learning.record.on", since, held.content.lastDay ?: since)
                        }
                        // The record holds a base that it cannot read any more: the next start sets it aside (R43).
                        state != null -> p {
                            chip(message("learning.failed"), "error")
                            +" ${message("learning.base.failed", state.exceptionOrNull()?.message.orEmpty())}"
                        }
                        profile.learning?.record == false -> {
                            p { +message("learning.record.off") }
                            if (baseBytes != null) p { +message("learning.record.kept", fileSize(baseBytes)) }
                        }
                        else -> p { +message("learning.record.notOpen") }
                    }
                    if (start.isNotEmpty()) {
                        p {
                            +message("learning.record.start")
                            for (line in start) under { span(MONO) { +line } }
                        }
                    }

                    if (held != null) {
                        h2 { +message("learning.base.heading") }
                        dl("figures") {
                            figure(message("learning.figure.projects"), "${held.counts.projects}")
                            figure(message("learning.figure.items"), "${held.counts.items}", message("learning.figure.closed", "${held.counts.closed}"))
                            figure(message("learning.figure.events"), "${held.counts.events}")
                            figure(message("learning.figure.forecasts"), "${held.content.forecasts}")
                            // What waits is read by itself: a note, not an alert.
                            figure(message("learning.figure.waiting"), "${held.counts.waiting}", message("learning.figure.waiting.note").takeIf { held.counts.waiting > 0 })
                            held.counts.since?.let { figure(message("learning.figure.since"), it) }
                            baseBytes?.let { figure(message("learning.figure.size"), fileSize(it)) }
                        }
                        if (held.projects.isNotEmpty()) {
                            table {
                                caption { +message("learning.base.caption") }
                                thead { tr { for (column in listOf("project", "tracker", "items", "closed", "waiting")) th(ThScope.col) { +message("learning.column.$column") } } }
                                tbody {
                                    for (project in held.projects) {
                                        tr {
                                            td { +project.project }
                                            td { +(runCatching { Url(project.tracker).host }.getOrNull() ?: project.tracker) }
                                            for (count in listOf(project.items, project.closed, project.waiting)) td { span(MONO) { +"$count" } }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (dataFolder != null) {
                        h2 { +message("learning.copies.heading") }
                        p {
                            if (keeps.backupDays == 0 && keeps.backupWeeks == 0) {
                                +message("learning.copies.off")
                            } else {
                                +message("learning.copies.kept", "${dataFolder.resolve(COPIES_DIRECTORY)}", keeps.backupDays, keeps.backupWeeks)
                            }
                        }
                        record?.copyFailure?.let { failure ->
                            p {
                                chip(message("learning.failed"), "error")
                                +" ${message("learning.copies.failed", failure)}"
                            }
                        }
                        for (name in aside) {
                            p {
                                chip(message("learning.aside.chip"), "watch")
                                +" ${message("learning.aside", name)}"
                            }
                        }
                        if (copies.isEmpty()) {
                            p { +message("learning.copies.none") }
                        } else {
                            table {
                                caption { +message("learning.copies.caption") }
                                thead { tr { for (column in listOf("day", "size")) th(ThScope.col) { +message("learning.column.$column") } } }
                                tbody {
                                    // The last copy first: the one a restore would take.
                                    for (copy in copies.sortedByDescending { it.day }) {
                                        tr {
                                            td { span(MONO) { +copy.day } }
                                            td { span(MONO) { +fileSize(copy.bytes) } }
                                        }
                                    }
                                }
                            }
                        }

                        h2 { +message("learning.models.heading") }
                        p { +message("learning.models.none") }

                        // The form is the administrator's, as its address, and names what it deletes: a base that
                        // cannot be read has no form.
                        if ((held != null || record == null) && (viewer == null || Permission.ADMIN_SETTINGS in viewer.permissions)) {
                            h2 { +message("learning.forget.heading") }
                            p { +message("learning.forget.intro") }
                            form(action = "/learning/forget", method = FormMethod.post) {
                                p {
                                    label {
                                        input(type = InputType.checkBox, name = "confirm") { required = true }
                                        +" "
                                        if (held != null) {
                                            +message("learning.forget.confirm", held.counts.items, held.counts.events, held.content.forecasts, copies.size)
                                        } else {
                                            +message("learning.forget.confirm.files", copies.size)
                                        }
                                    }
                                }
                                p { button(type = ButtonType.submit) { +message("learning.forget.button") } }
                            }
                        }
                    }
                }
            }
        }
        post("/learning/forget") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            if (dataFolder == null) return@post call.respond(HttpStatusCode.NotFound)
            if (!call.receiveParameters()["confirm"].isNullOrEmpty()) {
                val said = try {
                    val copies = if (record != null) record.forget() else withContext(Dispatchers.IO) { forgetFiles(dataFolder) }
                    message("learning.forgotten", copies)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message("learning.forget.failed", e.message.orEmpty())
                }
                notice.set(said)
            }
            call.seeOther("/learning")
        }
    }
}
