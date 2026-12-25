package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.FamilyItem
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.releasenotes.NoteSection
import com.skohscripts.hermes.core.releasenotes.ReleaseNote
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.testing.testApplication
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class ReleaseNotesPageTest {
    private val profile = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("release-notes-test").resolve("hermes.db"))
    private val items = (1L..4L).map { WorkItem(it, "Item <$it>", WorkItemState.OPEN, "", "About $it", projectId = 7) }
    private val family = WorkItemFamily(
        FamilyItem(1, "Item <1>", "About 1", comments = listOf(HumanComment("Ana Example", " Checked. ", "2026-03-02T10:15:00Z"))),
        listOf(FamilyItem(101, "Task A", "Does A", WorkItemState.CLOSED), FamilyItem(102, "Task B")),
    )
    private val fake = FakeGitLab(TEST_TOKEN).apply {
        addProject(PROJECT, items)
        setFamily(PROJECT, family)
    }
    private val gitlab = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), retries = 0)

    /** The connector, whose family read fails while [familyFails]. */
    private var familyFails = false
    private val tracker = object : DeliveryTracker by gitlab {
        override suspend fun family(number: Long): WorkItemFamily = if (familyFails) throw TrackerException(TrackerError.HttpStatus(500)) else gitlab.family(number)
    }
    private val errors = mutableListOf<String>()

    @AfterTest
    fun close() = store.close()

    private fun pages(check: suspend (HttpClient) -> Unit) = testApplication {
        application { releaseNotesPages(profile, tracker, store, Notice(), errors::add) { "2026-03-18" } }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>, origin: String? = null): HttpResponse = post(path) {
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private suspend fun HttpClient.notice(path: String) = Regex("<p role=\"status\">([^<]*)</p>").find(get(path).bodyAsText())?.groupValues?.get(1)?.let(::visible)

    /** The notice of an action that failed (application-theme R27). */
    private suspend fun HttpClient.failure(path: String) = Regex("$FAILED_NOTICE([^<]*)</p>").find(get(path).bodyAsText())?.groupValues?.get(1)?.let(::visible)

    private fun note(id: Long) = store.releaseNote(API, PROJECT, id)!!

    private fun assertParts(html: String, vararg parts: String) = parts.forEach { assertTrue(it in html, "missing: $it") }

    /** release-notes R5: the page lists the drafts, the last saved first, with their parents, their sections and their state in a chip, and has the form of a new one. */
    @Test
    fun listsTheDrafts() = pages { client ->
        val empty = client.get("/release-notes").bodyAsText()
        assertParts(
            empty, "<title>Release notes · HERMES</title>", "<a href=\"/release-notes\" aria-current=\"page\">Release notes</a>", "<h1>Release notes</h1>", "No draft yet.",
            "<form action=\"/release-notes\" method=\"post\">", "<input type=\"text\" name=\"parents\" required=\"required\">", "<input type=\"text\" name=\"title\" maxlength=\"500\">",
            "<button type=\"submit\" class=\"button-primary\">Create the draft</button>",
        )
        assertEquals(0, rows(empty).size)
        store.createReleaseNote(API, PROJECT, ReleaseNote(listOf(1L, 2L), "First <note>", listOf(NoteSection(1, "#1", "", 0), NoteSection(2, "#2", "", 1))))
        store.createReleaseNote(API, PROJECT, ReleaseNote(listOf(3L), "Second", emptyList()))
        store.createReleaseNote(API, PROJECT, ReleaseNote(listOf(4L), "Third", listOf(NoteSection(4, "#4", "Text", 0), NoteSection(5, "#5", "", 1, included = false))))
        store.createReleaseNote(API, "other/project", ReleaseNote(listOf(3L), "Elsewhere", emptyList()))
        val html = client.get("/release-notes").bodyAsText()
        assertEquals(
            listOf(
                listOf("Title", "Parents", "Sections", "State", "Last saved", "PDF"),
                // What the PDF of each would lack: nothing, a section to include, the text of two sections.
                listOf("Third", "#4", "2", "ready", "PDF"), listOf("Second", "#3", "0", "no section included", "PDF"), listOf("First <note>", "#1, #2", "2", "2 sections without text", "PDF"),
            ),
            rows(html).mapIndexed { index, row -> if (index == 0) row else row.take(4) + row.last() },
        )
        assertTrue(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}").matches(rows(html)[1][4]))
        assertParts(
            html, "<a href=\"/release-notes/2\">Second</a>", "<a href=\"/release-notes/1\">First &lt;note&gt;</a>", "<a href=\"/release-notes/2/export.pdf\">PDF</a>",
            "<td><span class=\"mono\">#1, #2</span></td>", "<td><span class=\"chip\">ready</span></td>", "<td><span class=\"chip chip-short\">no section included</span></td>",
            "<td><span class=\"chip chip-short\">2 sections without text</span></td>",
        )
    }

    /** release-notes R3, R4, R6: a draft is created from the parents typed, each with its children, under the title typed or the default one; no number, an unreadable parent and a form of another site create nothing. */
    @Test
    fun createsADraftFromItsParents() = pages { client ->
        val created = client.form("/release-notes", "parents" to " #1, 2;1 x ", "title" to "")
        assertEquals(HttpStatusCode.SeeOther to "/release-notes/1", created.status to created.headers[HttpHeaders.Location])
        assertEquals("Created with 4 sections.", client.notice("/release-notes/1"))
        assertEquals(null, client.notice("/release-notes/1"))
        val draft = note(1)
        assertEquals(listOf(1L, 2L) to "Release Note (#1, #2)", draft.parents to draft.title)
        assertEquals(
            listOf(
                NoteSection(1, "#1 Item <1>", "About 1\n\n## Comments\n\nAna Example — 2026-03-02 : Checked.", 0),
                NoteSection(101, "#101 Task A", "Does A", 1),
                NoteSection(102, "#102 Task B", "", 2),
                NoteSection(2, "#2 Item <2>", "About 2", 3),
            ),
            draft.sections,
        )
        client.form("/release-notes", "parents" to "1", "title" to "  Spring  ")
        assertEquals("Spring", note(2).title)
        client.form("/release-notes", "parents" to "2")
        assertEquals("Release Note — Item <2>", note(3).title)

        client.form("/release-notes", "parents" to "abc 0")
        assertEquals("A release note needs the number of one parent work item or more.", client.failure("/release-notes"))
        client.form("/release-notes", "parents" to "1 99")
        assertEquals(
            "Work item #99 could not be read: no draft was created. 3 reads of the tracker failed, the first: the children of #99: work item #99 was not found (HTTP 404).",
            client.failure("/release-notes"),
        )
        assertEquals(HttpStatusCode.Forbidden, client.form("/release-notes", "parents" to "1", origin = "https://elsewhere.example").status)
        assertEquals(3, store.releaseNotes(API, PROJECT).size)
        assertEquals(0, fake.writeAttempts)
    }

    /** release-notes R2, R6: without children, or when their read fails, the related work items of the project stand for them, and the page says the read that failed. */
    @Test
    fun fallsBackOnTheRelatedWorkItems() = pages { client ->
        fake.addLink(PROJECT, 3, com.skohscripts.hermes.core.Link(1, 4, 7, LinkType.RELATES_TO))
        fake.addLink(PROJECT, 3, com.skohscripts.hermes.core.Link(2, 2, 8, LinkType.BLOCKS))
        client.form("/release-notes", "parents" to "3")
        assertEquals(listOf("#3 Item <3>", "#4 Item <4>"), note(1).sections.map { it.heading })
        assertEquals("Created with 2 sections.", client.notice("/release-notes/1"))

        familyFails = true
        client.form("/release-notes", "parents" to "1")
        assertEquals(listOf(NoteSection(1, "#1 Item <1>", "About 1", 0)), note(2).sections)
        assertEquals("Created with 1 section. 1 read of the tracker failed, the first: the children of #1: the tracker answered HTTP 500.", client.failure("/release-notes/2"))
        assertEquals(listOf("release notes: the children of #1: the tracker answered HTTP 500"), errors)
    }

    /**
     * release-notes R7: the page of a draft shows the buttons beside its title, its line and its state, the form of its title,
     * summary, header table, sections in order, each with what the PDF will do of it, the field that adds parents, and final
     * section, and the forms that resync and delete it; an unknown draft is not found.
     */
    @Test
    fun showsTheDraftToEdit() = pages { client ->
        store.createReleaseNote(
            API, PROJECT,
            ReleaseNote(
                listOf(1L), "Spring <1>", listOf(NoteSection(13, "#13 Later", "Second\ntext", 1, included = false), NoteSection(12, "#12 First", "One & two", 0), NoteSection(14, "#14 Empty", " ", 2)),
                intro = "Summary text", extra = "Thanks", components = listOf(mapOf("software" to "Billing", "version" to "2.1.0")),
            ),
        )
        val html = client.get("/release-notes/1").bodyAsText()
        assertParts(
            html, "<title>Release note · HERMES</title>", "<h1>Spring &lt;1&gt;</h1>",
            "<p><span id=\"draft-line\">Parents: <span class=\"mono\">#1</span> · 3 sections · last saved <span class=\"mono\">",
            "</span> <span class=\"chip chip-short\">1 section without text</span></span> <span class=\"muted\" id=\"draft-saved\" aria-live=\"polite\" hidden=\"hidden\">",
            "<a href=\"/release-notes/1/export.pdf\" class=\"button button-secondary\">Export as PDF</a>", "<a href=\"/release-notes\" class=\"button button-secondary\">Back to the drafts</a>",
            "<p class=\"note\">The PDF is the draft as last saved, with the included sections.</p>",
            "<form action=\"/release-notes/1\" method=\"post\" data-autosave=\"draft-line\">", "<input type=\"text\" name=\"title\" value=\"Spring &lt;1&gt;\" required=\"required\" maxlength=\"500\" size=\"80\">",
            "Add parent work items, their numbers separated by spaces or commas <input type=\"text\" name=\"parents\"></label> <button type=\"submit\">Add</button>",
            "<p class=\"note\">Each one comes with its child work items; the sections already here are kept.</p>",
            "<textarea rows=\"4\" cols=\"100\" name=\"intro\">Summary text</textarea>", "<legend>Component 1</legend>", "<input type=\"text\" name=\"software\" value=\"Billing\">",
            "<input type=\"text\" name=\"version\" value=\"2.1.0\">", "<legend>New component</legend>", "<input type=\"text\" name=\"releaseNoteUrl\" value=\"\">", "<h2>Sections (3)</h2>",
            "<input type=\"checkbox\" name=\"included-12\" checked=\"checked\">", "<input type=\"text\" name=\"heading-12\" value=\"#12 First\" size=\"80\">",
            "<textarea rows=\"8\" cols=\"100\" name=\"body-12\">One &amp; two</textarea>", "<input type=\"checkbox\" name=\"included-13\">", "<textarea rows=\"8\" cols=\"100\" name=\"body-13\">Second\ntext</textarea>",
            "<textarea rows=\"6\" cols=\"100\" name=\"extra\">Thanks</textarea>", "<button type=\"submit\" class=\"button-primary\">Save</button>",
            "<form action=\"/release-notes/1/refresh\" method=\"post\">", "<button type=\"submit\">Resync</button>",
            "<form action=\"/release-notes/1/delete\" method=\"post\">", "<input type=\"checkbox\" name=\"confirm\" value=\"yes\" required=\"required\">",
        )
        // Each section has its two chips, the one that does not apply hidden: an included one with its text shows none.
        fun chips(item: Int) = Regex("<span class=\"chip[^>]*id=\"[a-z-]+-$item\"( hidden=\"hidden\")?>([^<]*)</span>").findAll(html).map { it.groupValues[2] to it.groupValues[1].isEmpty() }.toList()
        assertEquals(listOf("left out" to false, "no text" to false), chips(12))
        assertEquals(listOf("left out" to true, "no text" to false), chips(13))
        assertEquals(listOf("left out" to false, "no text" to true), chips(14))
        // The field that adds parents comes after the sections, before the final one, in the form that is saved.
        assertTrue(html.indexOf("name=\"body-14\"") < html.indexOf("name=\"parents\"") && html.indexOf("name=\"parents\"") < html.indexOf("name=\"extra\""))
        // The two links are beside the title, and nowhere else.
        assertEquals(1, Regex("export\\.pdf").findAll(html).count())
        assertTrue(html.indexOf("name=\"heading-12\"") < html.indexOf("name=\"heading-13\""))
        assertEquals(14, Regex("<input type=\"text\" name=\"(software|url|version|type|format|releaseNoteUrl|date)\"").findAll(html).count())
        for (unknown in listOf("/release-notes/9", "/release-notes/abc")) assertEquals(HttpStatusCode.NotFound, client.get(unknown).status)
    }

    /** release-notes R8: saving replaces the title, the summary, the final section, the header table and each section's heading, text and flag, and keeps the order; an unknown draft is not found. */
    @Test
    fun savesADraft() = pages { client ->
        store.createReleaseNote(API, PROJECT, ReleaseNote(listOf(1L), "Spring", listOf(NoteSection(12, "#12 First", "One", 0), NoteSection(13, "#13 Later", "Two", 1))))
        val saved = client.form(
            "/release-notes/1", "title" to "  Spring 2  ", "intro" to "Line 1\r\nLine 2", "extra" to "Thanks",
            "software" to " Billing ", "version" to "2.1.0", "url" to "", "software" to "", "version" to " ", "url" to "", "software" to "Search", "version" to "", "url" to "[site](https://example.org)",
            "heading-12" to "First", "body-12" to "Edited\r\ntext", "heading-13" to "#13 Later", "body-13" to "Two", "included-13" to "on",
        )
        assertEquals(HttpStatusCode.SeeOther to "/release-notes/1", saved.status to saved.headers[HttpHeaders.Location])
        assertEquals("Saved.", client.notice("/release-notes/1"))
        val draft = note(1)
        assertEquals(Triple("Spring 2", "Line 1\nLine 2", "Thanks"), Triple(draft.title, draft.intro, draft.extra))
        assertEquals(listOf(NoteSection(12, "First", "Edited\ntext", 0, included = false), NoteSection(13, "#13 Later", "Two", 1)), draft.sections)
        assertEquals(listOf("Billing" to "2.1.0", "Search" to ""), draft.components.map { it["software"] to it["version"] })
        assertEquals("[site](https://example.org)", draft.components[1]["url"])
        assertEquals(setOf("software", "url", "version", "type", "format", "releaseNoteUrl", "date"), draft.components[0].keys)

        // A blank title keeps the old one, and a section the form does not carry stays.
        client.form("/release-notes/1", "title" to " ", "heading-12" to "First")
        assertEquals("Spring 2" to listOf(NoteSection(12, "First", "", 0, included = false), NoteSection(13, "#13 Later", "Two", 1)), note(1).let { it.title to it.sections })
        assertEquals(emptyList(), note(1).components)
        assertEquals(HttpStatusCode.NotFound, client.form("/release-notes/9", "title" to "x").status)
        assertEquals(HttpStatusCode.Forbidden, client.form("/release-notes/1", "title" to "x", origin = "https://elsewhere.example").status)
        assertEquals("Spring 2", note(1).title)
    }

    /**
     * release-notes R16: numbers typed in the form add their work items as parents, each with its children, once the form is
     * saved; a number the draft has and one that names nothing add nothing and are named, and a resync keeps the added sections.
     */
    @Test
    fun addsParentsToADraft() = pages { client ->
        client.form("/release-notes", "parents" to "1", "title" to "Spring")
        fake.setFamily(PROJECT, WorkItemFamily(FamilyItem(3, "Item <3>", "About 3"), listOf(FamilyItem(102, "Task B"), FamilyItem(301, "Task D", "Does D"))))

        val answer = client.form("/release-notes/1", "title" to "Spring", "intro" to "Typed", "heading-1" to "Intro", "body-1" to "Mine", "included-1" to "on", "parents" to " #3, 1 2;99 ")
        assertEquals(HttpStatusCode.SeeOther to "/release-notes/1", answer.status to answer.headers[HttpHeaders.Location])
        assertEquals(
            "Saved. Added 2 parents, with 3 new sections. Already a parent: #1. Could not be read, not added: #99. " +
                "3 reads of the tracker failed, the first: the children of #99: work item #99 was not found (HTTP 404).",
            client.failure("/release-notes/1"),
        )
        val draft = note(1)
        assertEquals(listOf(1L, 3L, 2L) to "Typed", draft.parents to draft.intro)
        // The form was saved first: the first section has what was typed, and the two the form did not carry stay.
        assertEquals(
            listOf(
                NoteSection(1, "Intro", "Mine", 0), NoteSection(101, "#101 Task A", "Does A", 1), NoteSection(102, "#102 Task B", "", 2),
                NoteSection(3, "#3 Item <3>", "About 3", 3), NoteSection(301, "#301 Task D", "Does D", 4), NoteSection(2, "#2 Item <2>", "About 2", 5),
            ),
            draft.sections,
        )

        // A resync reads the added parents as the first one: their sections stay.
        client.form("/release-notes/1/refresh")
        assertEquals("Resynced: 0 added, 0 dropped.", client.notice("/release-notes/1"))
        assertEquals(listOf(1L, 101L, 102L, 3L, 301L, 2L), note(1).sections.map { it.item })

        // Nothing but numbers the draft has, and no number at all: the form is saved, and nothing is read.
        client.form("/release-notes/1", "title" to "Spring", "parents" to "3")
        assertEquals("Saved. Already a parent: #3.", client.notice("/release-notes/1"))
        client.form("/release-notes/1", "title" to "Spring", "parents" to "abc 0")
        assertEquals("Saved.", client.notice("/release-notes/1"))
        assertEquals(listOf(1L, 3L, 2L), note(1).parents)
        assertEquals(0, fake.writeAttempts)
    }

    /**
     * release-notes R17: the form sent in the background is saved without notice and without adding a parent, and the line
     * of the draft is answered alone; the page carries the script and the sentences it shows; an unknown draft and a form of
     * another site are refused.
     */
    @Test
    fun savesADraftInTheBackground() = pages { client ->
        store.createReleaseNote(API, PROJECT, ReleaseNote(listOf(1L), "Spring", listOf(NoteSection(12, "#12 First", "One", 0), NoteSection(13, "#13 Later", "Two", 1))))
        val answer = client.form("/release-notes/1", "title" to "Spring 2", "intro" to "Typed\r\nhere", "heading-12" to "#12 First", "body-12" to " ", "included-12" to "on", "parents" to "2", "background" to "1")
        assertEquals(HttpStatusCode.OK, answer.status)
        assertTrue(answer.headers[HttpHeaders.ContentType].orEmpty().startsWith("text/html"))
        val line = answer.bodyAsText()
        assertTrue(Regex("^<span id=\"draft-line\">Parents: <span class=\"mono\">#1</span> · 2 sections · last saved <span class=\"mono\">[^<]+</span> <span class=\"chip chip-short\">1 section without text</span></span>$").matches(line), line)
        val draft = note(1)
        assertEquals(Triple("Spring 2", "Typed\nhere", listOf(1L)), Triple(draft.title, draft.intro, draft.parents))
        assertEquals(listOf(NoteSection(12, "#12 First", " ", 0), NoteSection(13, "#13 Later", "Two", 1)), draft.sections)
        assertEquals(null, client.notice("/release-notes/1"))

        val html = client.get("/release-notes/1").bodyAsText()
        assertParts(
            html, "<span class=\"muted\" id=\"draft-saved\" aria-live=\"polite\" hidden=\"hidden\">Saved as you type.</span></p>",
            "<p id=\"draft-failed\" role=\"alert\" hidden=\"hidden\">Not saved: HERMES did not answer. Your text is still on this page; &quot;Save&quot; tries again.</p>",
            "<p class=\"muted\" id=\"draft-autosave\" hidden=\"hidden\">What you type is saved as you go.</p>",
            "<script>// Saves the draft of a release note as it is typed", "document.querySelector(\"form[data-autosave]\")",
        )
        // The script looks for what the page writes.
        for (id in listOf("draft-saved", "draft-failed", "draft-autosave", "left-out-", "no-text-")) assertTrue("\"$id\"" in html.substringAfter("<script>"), id)
        assertEquals(HttpStatusCode.NotFound, client.form("/release-notes/9", "title" to "x", "background" to "1").status)
        assertEquals(HttpStatusCode.Forbidden, client.form("/release-notes/1", "title" to "x", "background" to "1", origin = "https://elsewhere.example").status)
        assertEquals("Spring 2", note(1).title)
    }

    /** release-notes R9: a resync adds the new work items after the others, drops those no longer returned, and keeps what was edited and the rest of the draft; when a read failed, nothing is dropped. */
    @Test
    fun resyncsADraft() = pages { client ->
        client.form("/release-notes", "parents" to "1", "title" to "Spring")
        client.form("/release-notes/1", "title" to "Spring", "intro" to "Summary", "heading-1" to "Intro", "body-1" to "Mine", "heading-101" to "#101 Task A", "body-101" to "Does A", "heading-102" to "#102 Task B", "body-102" to "")
        fake.setFamily(PROJECT, family.copy(parent = family.parent.copy(description = "Fresh"), children = listOf(FamilyItem(103, "Task C", "Does C"), family.children[1])))

        val answer = client.form("/release-notes/1/refresh")
        assertEquals(HttpStatusCode.SeeOther to "/release-notes/1", answer.status to answer.headers[HttpHeaders.Location])
        assertEquals("Resynced: 1 added, 1 dropped.", client.notice("/release-notes/1"))
        assertEquals(
            listOf(NoteSection(1, "Intro", "Mine", 0, included = false), NoteSection(102, "#102 Task B", "", 2, included = false), NoteSection(103, "#103 Task C", "Does C", 3)),
            note(1).sections,
        )
        assertEquals("Spring" to "Summary", note(1).let { it.title to it.intro })

        familyFails = true
        client.form("/release-notes/1/refresh")
        assertEquals(
            "Resynced: 0 added, 0 dropped. 1 read of the tracker failed, the first: the children of #1: the tracker answered HTTP 500. No section was dropped.",
            client.failure("/release-notes/1"),
        )
        assertEquals(listOf(1L, 102L, 103L), note(1).sections.map { it.item })
        assertEquals(HttpStatusCode.NotFound, client.form("/release-notes/9/refresh").status)
        assertEquals(HttpStatusCode.Forbidden, client.form("/release-notes/1/refresh", origin = "https://elsewhere.example").status)
        assertEquals(0, fake.writeAttempts)
    }

    /** release-notes R11, R14: a draft is downloaded as a PDF named after its number, the images of its printed texts read through the tracker and counted in the log; an unknown draft is not found. */
    @Test
    fun exportsADraftAsAPdf() = pages { client ->
        val upload = "/uploads/0123456789abcdef0123456789abcdef/shot.png"
        fake.addUpload(PROJECT, upload, java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGOQ96sEAAF2AOe2j1NWAAAAAElFTkSuQmCC"))
        store.createReleaseNote(
            API, PROJECT,
            ReleaseNote(
                listOf(1L), "Spring",
                listOf(NoteSection(1, "#1 Overview", "Shown ![shot]($upload)", 0), NoteSection(2, "#2 Left out", "![other]($upload)", 1, included = false)),
                intro = "<img src=\"https://cdn.example.org/logo.png\">", extra = "Plain.",
            ),
        )
        val answer = client.get("/release-notes/1/export.pdf")
        assertEquals(HttpStatusCode.OK, answer.status)
        assertEquals("application/pdf" to "attachment; filename=\"release-note-1.pdf\"", answer.headers[HttpHeaders.ContentType] to answer.headers[HttpHeaders.ContentDisposition])
        val bytes = answer.readRawBytes()
        assertEquals("%PDF", bytes.decodeToString(0, 4))
        // The synthetic tracker refuses the address of another host, which gets no token: its image stays a link.
        assertEquals(
            listOf("release notes: image https://cdn.example.org/logo.png: the tracker answered HTTP 401", "release notes: images of draft 1: 2 found, 1 embedded, 0 without source, 1 not read, 0 not images"),
            errors,
        )
        errors.clear()
        store.createReleaseNote(API, PROJECT, ReleaseNote(listOf(1L), "Bare", listOf(NoteSection(1, "#1", "See $upload", 0))))
        assertEquals(HttpStatusCode.OK, client.get("/release-notes/2/export.pdf").status)
        assertEquals(listOf("release notes: draft 2 holds 1 upload references, none written as an image"), errors)
        assertEquals(HttpStatusCode.NotFound, client.get("/release-notes/9/export.pdf").status)
        assertEquals(0, fake.writeAttempts)
    }

    /** release-notes R10: a draft is deleted once the box is ticked, and the list says which; an unknown draft is not found. */
    @Test
    fun deletesADraft() = pages { client ->
        store.createReleaseNote(API, PROJECT, ReleaseNote(listOf(1L), "Spring", emptyList()))
        assertEquals("/release-notes/1", client.form("/release-notes/1/delete").headers[HttpHeaders.Location])
        assertEquals("Tick the box to delete the draft.", client.failure("/release-notes/1"))
        assertEquals(HttpStatusCode.Forbidden, client.form("/release-notes/1/delete", "confirm" to "yes", origin = "https://elsewhere.example").status)
        assertEquals(1, store.releaseNotes(API, PROJECT).size)
        assertEquals("/release-notes", client.form("/release-notes/1/delete", "confirm" to "yes").headers[HttpHeaders.Location])
        assertEquals("Deleted: Spring.", client.notice("/release-notes"))
        assertEquals(emptyList(), store.releaseNotes(API, PROJECT))
        assertEquals(HttpStatusCode.NotFound, client.form("/release-notes/1/delete", "confirm" to "yes").status)
        assertEquals(0, fake.writeAttempts)
    }
}
