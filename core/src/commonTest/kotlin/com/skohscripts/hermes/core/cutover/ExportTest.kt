package com.skohscripts.hermes.core.cutover

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.EntryDays
import com.skohscripts.hermes.core.backlog.Held
import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.queues.Initiative
import com.skohscripts.hermes.core.releasenotes.NoteSection
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** An export of every kind, with invented data. */
const val SAMPLE_EXPORT = """{
  "format": 1,
  "exportedAt": "2026-03-17T18:00:00Z",
  "project": "group/app",
  "links": [
    {"request": 101, "workItems": "1, 2;x,0,2", "parent": null, "subject": "Export fails", "status": "Open", "batch": "Batch A", "version": "1.2",
     "closedAt": null, "updatedAt": "2026-03-01T09:00:00Z", "followed": {"Severity": "major"}, "followedBefore": {"Severity": "minor"},
     "error": null, "syncedAt": "2026-03-16T07:30:00Z",
     "reviews": {"support": {"priority": 0, "comment": "Blocks a customer"}, "sales": {"priority": null, "comment": ""}, "legal": {"priority": 2}},
     "arbitration": 1},
    {"request": 102, "workItems": "", "parent": 101, "subject": "Follow-up", "status": "Closed", "batch": "", "version": null,
     "closedAt": "2026-02-01T10:00:00Z", "updatedAt": null, "followed": {}, "followedBefore": {}, "error": "request not found", "syncedAt": null,
     "reviews": {}, "arbitration": null}
  ],
  "workbookImportedAt": "2026-03-10T08:00:00Z",
  "releaseNotes": [
    {"parents": [7, 9], "title": "Version 1.2", "intro": "What changes", "sections": [{"item": 8, "heading": "Exports", "body": "Faster", "order": 1, "included": false}],
     "components": [{"software": "app", "version": "1.2"}], "extra": "Thanks", "createdAt": "2026-02-02T10:00:00Z", "updatedAt": "2026-02-03T11:30:00Z"}
  ],
  "entryDays": [
    {"item": 1, "release": "1.2", "releaseSince": "2026-01-10", "state": "State::Doing", "stateSince": "2026-02-20", "blocked": true, "blockedSince": "2026-03-01"}
  ],
  "stateDurations": [{"state": "state::ready", "days": 4, "recordedOn": "2026-02-20"}],
  "descriptionBackups": {
    "workItems": [{"item": 1, "description": "Before", "savedAt": "2026-01-05T10:00:00Z"}],
    "requests": [{"item": 101, "description": "Before", "savedAt": "2026-01-06T10:00:00Z"}]
  },
  "history": [{"at": "2026-03-16T07:30:00Z", "run": "a1", "outcome": "ok", "request": 101, "text": "Synchronised"}],
  "toDo": {"queueLimit": 8, "initiatives": [{"name": "Exports", "themes": ["export"], "weight": 2}], "otherWeight": 1},
  "share": {"token": "invented-share-token", "base": "https://hermes.example.org"},
  "snapshots": [{"day": "2026-03-16", "releases": {"1.2": {"open": 5, "closed": 3}}}],
  "settings": {"deliveryTracker.project": "group/app"}
}"""

class ExportTest {
    /**
     * cutover-import R1, R2: an export of every kind is read; what is not JSON, not an object, of another format,
     * a missing key, a key the format does not have, a value of another type, a request given twice, a time, a
     * day and an outcome that are none are each named by their path, without any value of the file.
     */
    @Test
    fun readsTheExport() {
        val export = parseExport(SAMPLE_EXPORT)
        assertEquals("2026-03-17T18:00:00Z" to "group/app", export.exportedAt to export.project)
        assertEquals(
            ExportedLink(
                101, "1, 2;x,0,2", null, "Export fails", "Open", "Batch A", "1.2", null, "2026-03-01T09:00:00Z", mapOf("Severity" to "major"), mapOf("Severity" to "minor"),
                null, "2026-03-16T07:30:00Z", mapOf("support" to Review(0, "Blocks a customer"), "sales" to Review(), "legal" to Review(2)), 1,
            ),
            export.links[0],
        )
        assertEquals(101L to "request not found", export.links[1].parent to export.links[1].error)
        assertEquals("2026-03-10T08:00:00Z", export.workbookImportedAt)
        assertEquals(
            listOf(
                ExportedNote(
                    listOf(7, 9), "Version 1.2", "What changes", listOf(NoteSection(8, "Exports", "Faster", 1, false)), listOf(mapOf("software" to "app", "version" to "1.2")),
                    "Thanks", "2026-02-02T10:00:00Z", "2026-02-03T11:30:00Z",
                ),
            ),
            export.releaseNotes,
        )
        assertEquals(listOf(ExportedDays(1, "1.2", "2026-01-10", "State::Doing", "2026-02-20", true, "2026-03-01")), export.entryDays)
        assertEquals(listOf(ExportedDuration("state::ready", 4, "2026-02-20")), export.stateDurations)
        assertEquals(ExportedBackups(listOf(ExportedBackup(1, "Before", "2026-01-05T10:00:00Z")), listOf(ExportedBackup(101, "Before", "2026-01-06T10:00:00Z"))), export.descriptionBackups)
        assertEquals(listOf(ExportedEntry("2026-03-16T07:30:00Z", "a1", "ok", 101, "Synchronised")), export.history)
        assertEquals(ExportedToDo(8, listOf(Initiative("Exports", listOf("export"), 2)), 1), export.toDo)
        assertEquals(ExportedShare("invented-share-token", "https://hermes.example.org"), export.share)
        assertEquals(listOf(ExportedSnapshot("2026-03-16", mapOf("1.2" to ReleaseCount(5, 3)))), export.snapshots)
        assertEquals(mapOf("deliveryTracker.project" to JsonPrimitive("group/app")), export.settings.toMap())

        fun refusal(text: String) = assertFailsWith<ExportException> { parseExport(text) }.message
        fun changed(old: String, new: String): String = SAMPLE_EXPORT.replace(old, new).also { assertEquals(1, SAMPLE_EXPORT.split(old).size - 1, old) }
        assertEquals("$: not JSON", refusal("{"))
        assertEquals("$: a JSON object is expected", refusal("[]"))
        assertEquals("$.format: 1 is expected", refusal(changed("\"format\": 1", "\"format\": 2")))
        assertEquals("$.format: 1 is expected", refusal(changed("\"format\": 1", "\"format\": \"1\"")))
        assertEquals("$.format: 1 is expected", refusal("{}"))
        assertEquals("$.share: required, and missing", refusal(changed("\"share\": {\"token\": \"invented-share-token\", \"base\": \"https://hermes.example.org\"},", "")))
        assertEquals("$.links[1].parent: required, and missing", refusal(changed("\"parent\": 101, ", "")))
        assertEquals("$.roles: not a key of the format", refusal(changed("\"format\": 1,", "\"format\": 1, \"roles\": {},")))
        assertEquals("$.share.secret: not a key of the format", refusal(changed("\"base\": \"https", "\"secret\": \"s\", \"base\": \"https")))
        assertEquals("$.links[0].request: a value of another type than the format gives", refusal(changed("\"request\": 101, \"workItems\"", "\"request\": \"A private text\", \"workItems\"")))
        assertEquals("$.toDo.initiatives: a value of another type than the format gives", refusal(changed("[{\"name\": \"Exports\", \"themes\": [\"export\"], \"weight\": 2}]", "3")))
        assertEquals("$.links[1].request: given twice", refusal(changed("\"request\": 102", "\"request\": 101")))
        assertEquals("$.exportedAt: a time in ISO 8601 is expected", refusal(changed("2026-03-17T18:00:00Z", "yesterday")))
        assertEquals("$.links[0].syncedAt: a time in ISO 8601 is expected", refusal(changed("\"syncedAt\": \"2026-03-16T07:30:00Z\"", "\"syncedAt\": \"2026-03-16\"")))
        assertEquals("$.releaseNotes[0].updatedAt: a time in ISO 8601 is expected", refusal(changed("2026-02-03T11:30:00Z", "")))
        assertEquals("$.descriptionBackups.workItems[0].savedAt: a time in ISO 8601 is expected", refusal(changed("2026-01-05T10:00:00Z", "5 January")))
        assertEquals("$.stateDurations[0].recordedOn: a day YYYY-MM-DD is expected", refusal(changed("\"recordedOn\": \"2026-02-20\"", "\"recordedOn\": \"2026-02-30\"")))
        assertEquals("$.snapshots[0].day: a day YYYY-MM-DD is expected", refusal(changed("\"day\": \"2026-03-16\"", "\"day\": \"2026-03-16T00:00:00Z\"")))
        assertEquals("$.history[0].outcome: ok, info or error is expected", refusal(changed("\"outcome\": \"ok\"", "\"outcome\": \"OK\"")))
        // The saved descriptions of requests are counted only: their times are not read.
        assertEquals(1, parseExport(changed("2026-01-06T10:00:00Z", "one day")).descriptionBackups.requests.size)
    }

    /**
     * cutover-import R9: a day is taken for the same release, the same state without case and the blocking the
     * cache shows; the day of the cache stays otherwise, for a day that is none or is after the import; an item the
     * cache does not hold is counted, and an item that takes no day is left as it is.
     */
    @Test
    fun plansTheEntryDays() {
        fun item(number: Long, milestone: String?, vararg labels: String) =
            WorkItem(number, "Item $number", WorkItemState.OPEN, "", labels = labels.toList(), milestone = milestone, releaseSince = "2026-03-01", stateSince = "2026-03-02", blockedSince = "2026-03-03")
        val held = { item: WorkItem -> Held(item.milestone, item.labels.firstOrNull { it.startsWith("state::") }, "blocked" in item.labels) }
        val cached = listOf(item(1, "1.2", "state::doing", "blocked"), item(2, "1.3", "state::ready"), item(3, null), item(4, "1.2", "state::doing", "blocked"), item(5, "1.2"))
        val plan = entryDayPlan(
            listOf(
                ExportedDays(1, "1.2", "2026-01-10", "State::Doing", "2026-02-20", true, "2026-02-25"),
                // Another release and another state since; the reference did not see it blocked.
                ExportedDays(2, "1.2", "2026-01-11", "state::doing", "2026-02-21", false, null),
                // Nothing held now, nothing exported.
                ExportedDays(3, null, null, null, null, false, null),
                // No day, a day after the import, and the day of the import itself.
                ExportedDays(4, "1.2", "2026-02-30", "state::doing", "2026-03-19", true, "2026-03-18"),
                // The reference said blocked, the cache does not.
                ExportedDays(5, "1.2", "2026-01-12", null, null, true, "2026-02-01"),
                ExportedDays(9, "1.2", "2026-01-13", null, null, false, null),
            ),
            cached, held, "2026-03-18",
        )
        assertEquals(
            mapOf(
                1L to EntryDays("2026-01-10", "2026-02-20", "2026-02-25"),
                4L to EntryDays("2026-03-01", "2026-03-02", "2026-03-18"),
                5L to EntryDays("2026-01-12", "2026-03-02", "2026-03-03"),
            ),
            plan.days,
        )
        assertEquals(Triple(5, 5, 1), Triple(plan.taken, plan.notTaken, plan.unknown))
    }
}
