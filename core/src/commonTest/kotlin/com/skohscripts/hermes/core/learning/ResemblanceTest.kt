package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.SectionFormat
import com.skohscripts.hermes.core.dependencies.SectionRequests
import com.skohscripts.hermes.core.dependencies.withBlockedBySection
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.MarkerSettings
import com.skohscripts.hermes.core.profile.RequestTrackerSettings
import com.skohscripts.hermes.core.profile.SteeringSectionSettings
import com.skohscripts.hermes.core.profile.parseProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ResemblanceTest {
    private val texts = listOf("Export the timesheet to a spreadsheet", "Print the timesheet", "Show the map of the stations", "Show the list of the stations")
    private val resemblance = Resemblance(texts.asSequence())
    private fun close(one: String, other: String) = closeness(resemblance.read(one), resemblance.read(other))

    /** product R21: a text is as close as can be to itself, whatever its case and its accents, and is far from another; a rare word counts more than a common one, and a word close to another more than none. */
    @Test
    fun weighsTheRareWords() {
        for (text in texts) assertEquals(1.0, close(text, text), 1e-5)
        assertEquals(1.0, close("Exporter le relevé", "EXPORTER LE RELEVE"), 1e-5)
        assertEquals(0.0, close("Print", "Show"), 1e-9)
        assertEquals(0.0, close("", "Show"), 1e-9)
        assertTrue(close("the spreadsheet", "a spreadsheet") > close("the spreadsheet", "the map"))
        assertTrue(close("station", "stations") > 0.2, "${close("station", "stations")}")
        assertEquals(listOf("Export"), resemblance.shared("the Export of a list", "the spreadsheet: an export", 2))
        assertEquals(emptyList(), resemblance.shared("Print", "Show", 3))
    }

    /** product R21: the text compared is the title and the description, without code, comments of a template, addresses nor references, up to 5,000 characters. */
    @Test
    fun leavesOutWhatIsNotTheText() {
        fun compared(description: String) = wordsOf(comparedText(WorkItem(1, "Title", WorkItemState.OPEN, "", description))).drop(1)
        assertEquals(listOf("before", "after"), compared("Before `some code` after"))
        assertEquals(listOf("before", "after"), compared("Before\n```kotlin\nval code = 1\n```\nafter <!-- say what\nyou see --> https://tracker.example.org/group/app/-/issues/12"))
        assertEquals(listOf("see", "the", "guide", "and"), compared("See [the guide](https://docs.example.org/a) #12, group/lib#7 and !3"))
        assertEquals(1_000, compared("word ".repeat(3_000)).size, "5,000 characters of the description, less those of the title")
    }

    /**
     * machine-learning R32: what HERMES wrote itself is never compared: its blocks between the default markers or those of the profile, the section of a request,
     * the blocked-by section under any heading that the profile accepts, and the line of a related work item, alone on its line; a start without an end leaves out nothing but itself.
     */
    @Test
    fun leavesOutWhatHermesWrote() {
        fun compared(description: String, wrote: OwnWriting = OwnWriting()) = wordsOf(comparedText(WorkItem(1, "Title", WorkItemState.OPEN, "", description), wrote)).drop(1)
        val dependencies = DependencySettings(headings = listOf("Blocked by", "Waits for"))
        fun format(of: DependencySettings) = SectionFormat(
            of.headings, of.columns, of.workItemSource, of.requestSource, of.liftedWords, of.blockingWord, of.openWord, of.developmentFinishedWord, of.closedWord, of.help,
            Markers(of.tableMarkers.start, of.tableMarkers.end), of.syncMarker, Markers(of.contextMarkers.start, of.contextMarkers.end),
            Regex("/issues/(\\d+)"), Regex("/requests/(\\d+)"), workItemUrl = null, requestUrl = null,
        )
        fun written(of: DependencySettings) = withBlockedBySection(
            "Before\n\n${of.steeringMarkers.start}\n### Steering\nPriority: high\n${of.steeringMarkers.end}\n", listOf(4L), emptyMap(), listOf(4L), format(of), Markers(of.steeringMarkers.start, of.steeringMarkers.end),
            SectionRequests(added = listOf(7L)),
        ) + "\nAfter"
        val profile = parseProfile("""{"name": "own", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://tracker.example/api/v4", "project": "group/app"}}""")
        val text = written(dependencies)
        assertTrue("Request" in text && "blocking" in text && "Steering" in text, text)
        assertEquals("Title\nBefore", linesOf(comparedText(WorkItem(1, "Title", WorkItemState.OPEN, "", text.removeSuffix("After")), OwnWriting(listOf(profile.copy(dependencies = dependencies))))).joinToString("\n"))
        // Without the profile, the heading and the help line stay.
        assertTrue(compared(text).none { it in setOf("steering", "high", "blocking", "status") }, text)
        assertEquals(listOf("before", "after"), compared(text, OwnWriting(listOf(profile.copy(dependencies = dependencies)))))
        assertEquals(listOf("before"), compared("Before\n\n## waits for:\n\n- https://tracker.example/requests/7 to be done", OwnWriting(listOf(profile.copy(dependencies = dependencies)))))

        val other = dependencies.copy(steeringMarkers = MarkerSettings("<!-- S -->", "<!-- /S -->"), tableMarkers = MarkerSettings("<!-- T -->", "<!-- /T -->"))
        assertEquals(listOf("before", "after"), compared(written(other), OwnWriting(listOf(profile.copy(dependencies = other)))))
        val section = { markers: MarkerSettings -> "Before\n${markers.start}\nh3. Priorities\n| Priority | high |\n${markers.end}\nafter" }
        val markers = MarkerSettings("<!-- P -->", "<!-- /P -->")
        assertEquals(listOf("before", "after"), compared(section(MarkerSettings("<!-- STEERING-REQUEST:START -->", "<!-- STEERING-REQUEST:END -->"))))
        val requests = RequestTrackerSettings("redmine", "https://requests.example", steeringSection = SteeringSectionSettings(markers, emptyList()))
        assertEquals(listOf("before", "after"), compared(section(markers), OwnWriting(listOf(profile.copy(requestTracker = requests)))))
        assertEquals(listOf("before", "after"), compared("Before ${dependencies.steeringMarkers.start} after"))
        assertEquals(listOf("before", "after"), compared("Before\r\n\r\nRelated to https://requests.example/issues/7\r\n\r\nEn rapport avec https://requests.example/issues/8\nafter"))
        assertEquals(listOf("related", "to", "the", "form"), compared("Related to the form https://requests.example/issues/7"))
    }
}
