package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.learning.BaseProject
import com.skohscripts.hermes.core.protection.PASSPHRASE_MIN
import com.skohscripts.hermes.core.protection.passphraseProblem
import com.skohscripts.hermes.core.profile.LearningSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.BaseContent
import com.skohscripts.hermes.storage.BaseCopy
import com.skohscripts.hermes.storage.LearningCopies
import com.skohscripts.hermes.storage.NewerStoreException
import com.skohscripts.hermes.storage.ProjectCounts
import com.skohscripts.hermes.storage.SavedBaseException
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveMultipart
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondOutputStream
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FormEncType
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.caption
import kotlinx.html.dl
import kotlinx.html.fileInput
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.hiddenInput
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.p
import kotlinx.html.section
import kotlinx.html.role
import kotlinx.html.span
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import java.nio.CharBuffer
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.html.id

/** A size of file as a page shows it, in units of a thousand: "512 B", "2.1 kB", "16.0 MB". */
internal fun fileSize(bytes: Long): String = when {
    bytes < 1_000 -> message("size.B", "$bytes")
    bytes < 1_000_000 -> message("size.kB", decimal(bytes / 1e3))
    bytes < 1_000_000_000 -> message("size.MB", decimal(bytes / 1e6))
    else -> message("size.GB", decimal(bytes / 1e9))
}

/** What the files of a base that no record holds open are, in the data [directory]: the base and what SQLite left beside it. */
private fun baseFiles(directory: Path) = listOf("", "-journal", "-wal", "-shm").map { directory.resolve(LEARNING_FILE + it) }

/**
 * Forgets the base of the data [directory] while no record holds it open (machine-learning R8): its file and its
 * automatic copies are deleted, and nothing else; the number of copies deleted.
 */
internal fun forgetFiles(directory: Path): Int {
    baseFiles(directory).forEach(Files::deleteIfExists)
    deleteRestoreLeftovers(directory)
    return LearningCopies(directory.resolve(COPIES_DIRECTORY)).clear()
}

/** Where a base to restore comes from, in words (machine-learning R44). */
private fun named(from: RestoreSource): String = when (from) {
    is RestoreSource.Copy -> message("learning.restore.from.copy", from.id)
    is RestoreSource.File -> message("learning.restore.from.file", from.name)
}

/** Why a base was not read or restored, as the page says it (machine-learning R44, encryption R13). */
private fun restoreProblem(e: Exception): String = when (e) {
    is NewerStoreException -> message("learning.restore.newer")
    is GivenTooLargeException -> message("learning.restore.tooLarge")
    is SavedBaseException -> when (e.problem) {
        SavedBaseException.Problem.NOT_A_BASE -> message("learning.restore.notABase")
        SavedBaseException.Problem.WRONG_PASSPHRASE -> message("learning.restore.wrongPassphrase")
        SavedBaseException.Problem.ANOTHER_INSTALLATION -> message("learning.restore.anotherInstallation")
        SavedBaseException.Problem.TOO_LARGE -> message("learning.restore.tooLarge")
    }
    else -> message("learning.restore.failed", e.message ?: e::class.java.simpleName)
}

/** The name a browser gives of the file it sends, without the folders some add, and no longer than a name is. */
private fun givenName(original: String?): String = original.orEmpty().substringAfterLast('/').substringAfterLast('\\').take(120).ifBlank { "file" }

/**
 * The learning page (machine-learning R35), "Forget what was learned" (R8), "Save the base to a file" and "Restore"
 * (R43, R44, encryption R13). [record] is the record of the run, `null` when nothing is recorded; [dataFolder] the
 * data directory, `null` in a demo, whose base goes with it: nothing of it is saved, replaced or forgotten there (demo R9);
 * [start] what HERMES said of the base when it started, shown as it was said; [elsewhere] says whether a call comes from
 * another machine, where no passphrase of a file is typed on an encrypted installation (encryption R4).
 */
internal fun Application.learningPage(
    profile: Profile,
    record: Record?,
    dataFolder: Path?,
    start: List<String>,
    notice: Notice,
    /** The names of the trackers of which only the open work items have their history read (storage R38). */
    paged: Map<BaseProject, String> = emptyMap(),
    /** How far the first readings of a history are that run now (storage R26). */
    readings: () -> List<String> = { emptyList() },
    elsewhere: (ApplicationCall) -> Boolean = { false },
) {
    val keeps = profile.learning ?: LearningSettings()

    // A real history has no place in an invented project, nor the other way round (demo R9).
    val own = record.takeIf { dataFolder != null }

    /** Whether the call may not type the passphrase of a file: an encrypted installation takes it from its own machine only. */
    fun ApplicationCall.noPassphraseHere() = record?.encrypted == true && elsewhere(this)

    routing {
        get("/learning") {
            val shown = notice.take()
            // What the base holds, or why it could not be read.
            val state = record?.let { open -> runCatching { open.state() } }
            // The day each learning source was last read (R7); a base that cannot be read is said above.
            val sourcesRead = record?.takeIf { it.sources.isNotEmpty() }?.let { open -> runCatching { open.sourcesRead() }.getOrNull() }
            val kept = dataFolder?.let { LearningCopies(it.resolve(COPIES_DIRECTORY)) }
            val copies: List<BaseCopy> = kept?.let { withContext(Dispatchers.IO) { it.list() } }.orEmpty()
            // Those kept before an upgrade are deleted with the others (R8, R41).
            val deleted = copies.size + (kept?.let { withContext(Dispatchers.IO) { it.beforeUpgrades().size } } ?: 0)
            val aside = dataFolder?.let { withContext(Dispatchers.IO) { basesSetAside(it).map { file -> file.fileName.toString() } } }.orEmpty()
            val underWay = withContext(Dispatchers.IO) { readings() }
            fun toRead(of: ProjectCounts) = if (BaseProject(of.tracker, of.project) in paged) of.waiting - of.waitingClosed else of.waiting
            val baseBytes = dataFolder?.resolve(LEARNING_FILE)?.let { file -> withContext(Dispatchers.IO) { if (Files.isRegularFile(file)) Files.size(file) else null } }
            val viewer = call.viewer
            call.respondHtml {
                pageHead(message("learning.pageTitle"))
                page("/learning", viewer) {
                    // The base pools every project of the installation: no project line under the title (application-theme R5).
                    h1 { +message("learning.heading") }
                    lastNotice(shown)
                    p { +message("learning.line") }

                    h2 { +message("learning.record.heading") }
                    val held = state?.getOrNull()
                    if (dataFolder == null) p { +message("learning.record.demo") }
                    when {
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
                        // The key numbers of a page stand in a card of figures (application-theme R11).
                        section("card") {
                            attributes["aria-label"] = message("figures.label")
                            dl("figures") {
                                figure(message("learning.figure.projects"), "${held.counts.projects}")
                                figure(message("learning.figure.items"), "${held.counts.items}", message("learning.figure.closed", "${held.counts.closed}"))
                                figure(message("learning.figure.events"), "${held.counts.events}")
                                // Why the base holds no comment, or no recent one, when it is known (R39).
                                val read = record?.commentsRead
                                val comments = when {
                                    record?.wantsComments == false -> message("learning.figure.comments.off")
                                    read == CommentsRead.None -> message("learning.figure.comments.none")
                                    read is CommentsRead.Refused -> message("learning.figure.comments.refused", read.why)
                                    else -> null
                                }
                                figure(message("learning.figure.comments"), "${held.counts.comments}", comments)
                                figure(message("learning.figure.mentions"), "${held.counts.mentions}")
                                figure(message("learning.figure.forecasts"), "${held.content.forecasts}")
                            }
                            // The file and what it still waits for, on a row of their own: a day needs the room of two figures.
                            dl("figures") {
                                // What waits is read by itself: a note, not an alert. What is never read is named, not counted.
                                val waiting = held.projects.sumOf(::toRead)
                                val note = listOfNotNull(
                                    message("learning.figure.waiting.note").takeIf { waiting > 0 },
                                    paged.takeIf { it.isNotEmpty() }?.let { message("learning.figure.waiting.paged", it.values.joinToString()) },
                                )
                                figure(message("learning.figure.waiting"), "$waiting", note.joinToString().ifEmpty { null })
                                held.counts.since?.let { figure(message("learning.figure.since"), it) }
                                baseBytes?.let { figure(message("learning.figure.size"), fileSize(it)) }
                            }
                        }
                        for (line in underWay) p(SECONDARY) { +line }
                        if (held.projects.isNotEmpty()) {
                            cardTable(message("learning.base.caption")) {
                                thead { tr { for (column in listOf("project", "tracker", "items", "closed", "waiting")) th(ThScope.col) { +message("learning.column.$column") } } }
                                tbody {
                                    for (project in held.projects) {
                                        tr {
                                            td { +project.project }
                                            td { +BaseProject(project.tracker, project.project).host }
                                            for (count in listOf(project.items, project.closed, toRead(project))) td { span(MONO) { +"$count" } }
                                        }
                                    }
                                }
                            }
                        }
                        if (sourcesRead != null) {
                            cardTable(message("learning.sources.caption")) {
                                thead { tr { for (column in listOf("source", "sourceRead")) th(ThScope.col) { +message("learning.column.$column") } } }
                                tbody {
                                    for (source in record.sources) {
                                        val day = sourcesRead[source]
                                        val refused = record.sourceFailures[source]
                                        tr {
                                            td { +source }
                                            td {
                                                when {
                                                    refused != null && day != null -> +message("learning.sources.refused.since", refused, day)
                                                    refused != null -> +message("learning.sources.refused", refused)
                                                    day != null -> span(MONO) { +day }
                                                    else -> +message("learning.sources.waiting")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // What changes the base is the administrator's, as its addresses.
                    val administers = viewer == null || Permission.ADMIN_SETTINGS in viewer.permissions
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
                            empty(message("learning.copies.none"))
                        } else {
                            // A copy is restored into a base that the record holds open (R43).
                            val restores = administers && held != null
                            cardTable(message("learning.copies.caption")) {
                                thead {
                                    tr {
                                        for (column in listOf("day", "size")) th(ThScope.col) { +message("learning.column.$column") }
                                        if (restores) th(ThScope.col) { +message("learning.restore.column.restore") }
                                    }
                                }
                                tbody {
                                    // The last copy first: the one a restore would take.
                                    for (copy in copies.reversed()) {
                                        tr {
                                            td { span(MONO) { +copy.id } }
                                            td { span(MONO) { +fileSize(copy.bytes) } }
                                            if (restores) {
                                                td {
                                                    form(action = "/learning/restore", method = FormMethod.post) {
                                                        hiddenInput(name = "copy") { value = copy.id }
                                                        button(type = ButtonType.submit, classes = TEXT_BUTTON) { +message("learning.restore.copy", copy.id) }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    h2 {
                        // The place of the feature, which a base that nothing records does not have (feature-guide R2).
                        if (record != null) id = "training"
                        +message("learning.models.heading")
                    }
                    p {
                        +"${message(if (record?.learns == true) "learning.models.on" else "learning.models.none")} "
                        a(href = TRAINING_PAGE) { +message("training.heading") }
                    }
                    if (record != null) learningSwitch(record.learns, administers, "/learning")

                    if (dataFolder != null) {
                        if (record != null && held != null && administers) {
                            h2 {
                                id = "save-base"
                                +message("learning.save.heading")
                            }
                            p { +message("learning.save.intro") }
                            if (!record.encrypted) {
                                p { +message("learning.save.clear") }
                            } else {
                                p { +message("learning.save.encrypted", "$PASSPHRASE_MIN") }
                            }
                            if (call.noPassphraseHere()) {
                                p { +message("learning.passphrase.elsewhere") }
                            } else {
                                form(action = "/learning/save", method = FormMethod.post) {
                                    if (record.encrypted) {
                                        passphraseField("passphrase", message("learning.save.passphrase"), new = true)
                                        passphraseField("again", message("learning.save.again"), new = true)
                                    }
                                    p { button(type = ButtonType.submit) { +message("learning.save.button") } }
                                }
                            }

                            h2 { +message("learning.restore.heading") }
                            if (record.waiting != null) {
                                p {
                                    chip(message("learning.restore.waiting"), "watch")
                                    +" "
                                    a(href = "/learning/restore") { +message("learning.restore.waiting.link") }
                                }
                            }
                            p { +message("learning.restore.intro") }
                            form(action = "/learning/restore/file", method = FormMethod.post, encType = FormEncType.multipartFormData) {
                                p {
                                    label {
                                        +"${message("learning.restore.file")} "
                                        fileInput(name = "file") { required = true }
                                    }
                                }
                                p { button(type = ButtonType.submit) { +message("learning.restore.file.button") } }
                            }
                        }

                        // The form is the administrator's, as its address, and names what it deletes: a base that
                        // cannot be read has no form.
                        if ((held != null || record == null) && administers) {
                            h2 {
                                id = "forget"
                                +message("learning.forget.heading")
                            }
                            p { +message("learning.forget.intro") }
                            form(action = "/learning/forget", method = FormMethod.post) {
                                p {
                                    label {
                                        input(type = InputType.checkBox, name = "confirm") { required = true }
                                        +" "
                                        if (held != null) {
                                            +message("learning.forget.confirm", held.counts.items, held.counts.events, held.counts.comments, held.content.forecasts, deleted, held.content.predictions)
                                        } else {
                                            +message("learning.forget.confirm.files", deleted)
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
        get("/learning/restore") {
            val waiting = own?.waiting ?: return@get call.seeOther("/learning")
            val shown = notice.take()
            val now: BaseContent? = runCatching { own.state().content }.getOrNull()
            val viewer = call.viewer
            val typedHere = !call.noPassphraseHere()
            call.respondHtml {
                pageHead(message("learning.restore.pageTitle"))
                page("/learning", viewer) {
                    h1 { +message("learning.restore.heading") }
                    lastNotice(shown)
                    val saved = waiting.content
                    if (saved == null) {
                        // The file given is under a passphrase of its own (encryption R13).
                        p { +message("learning.restore.passphrase.intro", (waiting.from as? RestoreSource.File)?.name.orEmpty()) }
                        if (typedHere) {
                            form(action = "/learning/restore/open", method = FormMethod.post) {
                                passphraseField("passphrase", message("learning.restore.passphrase"), new = false, focus = true)
                                p { button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("learning.restore.passphrase.button") } }
                            }
                        } else {
                            p { +message("learning.passphrase.elsewhere") }
                        }
                    } else {
                        p { +message("learning.restore.compare.intro", named(waiting.from)) }
                        cardTable(message("learning.restore.compare.caption")) {
                            thead { tr { for (column in listOf("what", "saved", "base")) th(ThScope.col) { +message("learning.restore.column.$column") } } }
                            tbody {
                                fun line(name: String, value: (BaseContent) -> String?) = tr {
                                    th(ThScope.row) { +message("learning.restore.row.$name") }
                                    for (content in listOf(saved, now)) td { span(MONO) { +(content?.let(value) ?: message("learning.restore.row.none")) } }
                                }
                                line("items") { "${it.items}" }
                                line("events") { "${it.events}" }
                                line("comments") { "${it.comments}" }
                                line("forecasts") { "${it.forecasts}" }
                                line("first") { it.firstDay }
                                line("last") { it.lastDay }
                            }
                        }
                        // What becomes of the base replaced, said before the confirmation.
                        p {
                            +when {
                                now != null && now.items + now.events + now.forecasts == 0L -> message("learning.restore.will.empty")
                                !own.keepsCopies -> message("learning.restore.will.notKept")
                                else -> message("learning.restore.will.keep", own.day())
                            }
                        }
                        form(action = "/learning/restore/confirm", method = FormMethod.post) {
                            p {
                                label {
                                    input(type = InputType.checkBox, name = "confirm") { required = true }
                                    +" "
                                    +message("learning.restore.confirm")
                                }
                            }
                            p { button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("learning.restore.button") } }
                        }
                    }
                    form(action = "/learning/restore/give-up", method = FormMethod.post) {
                        p { button(type = ButtonType.submit, classes = TEXT_BUTTON) { +message("learning.restore.giveUp") } }
                    }
                }
            }
        }
        post("/learning/save") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val open = own ?: return@post call.respond(HttpStatusCode.NotFound)
            // Refused without being read (encryption R4).
            if (call.noPassphraseHere()) return@post call.respond(HttpStatusCode.Forbidden)
            call.secretForm().use { form ->
                if (open.encrypted) {
                    passphraseProblem(CharBuffer.wrap(form["passphrase"]), CharBuffer.wrap(form["again"]))?.let { problem ->
                        notice.set(sentence(problem), failed = true)
                        return@post call.seeOther("/learning")
                    }
                }
                val file = try {
                    open.save(form["passphrase"].takeIf { open.encrypted })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    notice.set(message("learning.save.failed", e.message ?: e::class.java.simpleName), failed = true)
                    return@post call.seeOther("/learning")
                }
                try {
                    call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"${open.savedName()}\"")
                    call.respondOutputStream(ContentType.Application.OctetStream) { Files.copy(file, this) }
                } finally {
                    withContext(Dispatchers.IO) { Files.deleteIfExists(file) }
                }
            }
        }
        post("/learning/restore") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val open = own ?: return@post call.respond(HttpStatusCode.NotFound)
            val id = call.receiveParameters()["copy"].orEmpty()
            try {
                if (open.copy(id) == null) {
                    notice.set(message("learning.restore.noCopy", id.take(14)), failed = true)
                    return@post call.seeOther("/learning")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice.set(restoreProblem(e), failed = true)
                return@post call.seeOther("/learning")
            }
            call.seeOther("/learning/restore")
        }
        post("/learning/restore/file") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val open = own ?: return@post call.respond(HttpStatusCode.NotFound)
            var taken = false
            var problem: String? = null
            call.receiveMultipart(formFieldLimit = GIVEN_LIMIT + 1).forEachPart { part ->
                if (part is PartData.FileItem && part.name == "file" && !taken) {
                    taken = true
                    try {
                        open.given(givenName(part.originalFileName)) { out ->
                            val channel = part.provider()
                            val buffer = ByteArray(1 shl 16)
                            var total = 0L
                            while (true) {
                                val read = channel.readAvailable(buffer)
                                if (read < 0) break
                                total += read
                                if (total > GIVEN_LIMIT) throw GivenTooLargeException()
                                out.write(buffer, 0, read)
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        problem = restoreProblem(e)
                    }
                }
                part.dispose()
            }
            if (!taken) problem = message("learning.restore.noFile")
            problem?.let {
                notice.set(it, failed = true)
                return@post call.seeOther("/learning")
            }
            call.seeOther("/learning/restore")
        }
        post("/learning/restore/open") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val open = own ?: return@post call.respond(HttpStatusCode.NotFound)
            // Refused without being read (encryption R4).
            if (call.noPassphraseHere()) return@post call.respond(HttpStatusCode.Forbidden)
            call.secretForm().use { form ->
                try {
                    open.open(form["passphrase"])
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    notice.set(restoreProblem(e), failed = true)
                }
            }
            call.seeOther("/learning/restore")
        }
        post("/learning/restore/confirm") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val open = own ?: return@post call.respond(HttpStatusCode.NotFound)
            if (call.receiveParameters()["confirm"].isNullOrEmpty()) return@post call.seeOther("/learning/restore")
            val said = try {
                open.restore()?.let { done ->
                    val restored = message("learning.restore.done", named(done.from), done.content.items, done.content.events)
                    val replaced = when (val became = done.replaced) {
                        is Replaced.Kept -> message("learning.restore.replaced.kept", became.id)
                        Replaced.Empty -> message("learning.restore.replaced.empty")
                        Replaced.NotKept -> message("learning.restore.replaced.notKept")
                    }
                    "$restored $replaced"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message("learning.restore.failed", e.message ?: e::class.java.simpleName)
            }
            said?.let(notice::set)
            call.seeOther("/learning")
        }
        post("/learning/restore/give-up") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val open = own ?: return@post call.respond(HttpStatusCode.NotFound)
            if (open.waiting != null) {
                open.giveUp()
                notice.set(message("learning.restore.givenUp"))
            }
            call.seeOther("/learning")
        }
        post("/learning/forget") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            if (dataFolder == null) return@post call.respond(HttpStatusCode.NotFound)
            if (!call.receiveParameters()["confirm"].isNullOrEmpty()) {
                val (said, failed) = try {
                    val copies = if (record != null) record.forget() else withContext(Dispatchers.IO) { forgetFiles(dataFolder) }
                    message("learning.forgotten", copies) to false
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message("learning.forget.failed", e.message.orEmpty()) to true
                }
                notice.set(said, failed)
            }
            call.seeOther("/learning")
        }
    }
}
