package com.skohscripts.hermes.core.profile

import kotlin.test.Test
import kotlin.test.assertEquals

class ExampleWordsTest {
    private val dependencies = DependencySettings(
        headings = emptyList(), columns = emptyList(), workItemSource = "", requestSource = "", liftedWords = emptyList(), blockingWord = "", openWord = "",
        developmentFinishedWord = "", closedWord = "", help = "", tableMarkers = MarkerSettings("", ""), syncMarker = "", contextMarkers = MarkerSettings("", ""),
        steeringMarkers = MarkerSettings("", ""), nearFinalStates = listOf("review"), workflowStates = listOf("ready", "blocked"), releaseSuffix = "",
        blockedLabel = "blocked", fallbackState = "ready", priorityScale = listOf("p1", "p2"),
    )
    private val example = Profile(
        "example",
        deliveryTracker = DeliveryTrackerSettings("gitlab", "https://gitlab.example.org/api/v4", "example-group/example-project"),
        requestTracker = RequestTrackerSettings("redmine", "https://requests.example.org", versionLabelPrefix = "version:"),
        dependencies = dependencies,
        forecast = ForecastSettings("FR", listOf("2026-05-15")),
        priorities = PrioritySettings(listOf("amy=Amy Lind*2", "bo=Bo Chen"), arbitrateLabel = "to-arbitrate"),
    )

    private fun words(profile: Profile, vararg borne: String) = profile.copy(example = example).exampleWords(borne.toSet()).groupBy({ it.key }, { it.text })

    /** skeleton R25: a word of the example is a value that the profile still holds as the example writes it, by key: not one that was replaced, nor a label that a work item bears. */
    @Test
    fun givesTheWordsStillHeld() {
        val labels = mapOf(
            "dependencies.priorityScale" to listOf("p1", "p2"),
            "dependencies.blockedLabel" to listOf("blocked"),
            "dependencies.fallbackState" to listOf("ready"),
            "requestTracker.versionLabelPrefix" to listOf("version:"),
            "priorities.arbitrateLabel" to listOf("to-arbitrate"),
        )
        val others = mapOf(
            "priorities.stakeholders" to listOf("Amy Lind", "Bo Chen"),
            "forecast.holidayCountry" to listOf("FR"),
            "forecast.extraHolidays" to listOf("2026-05-15"),
        )
        assertEquals(labels + others, words(example))
        // The demo is the example on purpose: it is compared with nothing.
        assertEquals(emptyList(), example.exampleWords())
        assertEquals(emptyMap(), words(Profile("bare", deliveryTracker = example.deliveryTracker)))

        // One label that a work item bears makes its key the project's, another label that holds it does not.
        assertEquals(labels - "dependencies.priorityScale" + others, words(example, "p2", "blocked by the team"))
        assertEquals(labels - "requestTracker.versionLabelPrefix" + others, words(example, "version:2.0"))
        assertEquals(others, words(example, "p1", "blocked", "ready", "version:1.0", "to-arbitrate"))

        // What somebody wrote is no word of the example, beside those that are left.
        val mine = example.copy(
            dependencies = dependencies.copy(blockedLabel = null, fallbackState = "To Do", priorityScale = listOf("high", "p2")),
            forecast = ForecastSettings("FR", listOf("2026-12-24")),
            priorities = PrioritySettings(listOf("amy=Amy Lind", "bo=Bo Chen", "dan=Dan Roe")),
        )
        assertEquals(
            mapOf(
                "dependencies.priorityScale" to listOf("p2"),
                "requestTracker.versionLabelPrefix" to listOf("version:"),
                "priorities.stakeholders" to listOf("Bo Chen"),
            ),
            words(mine),
        )
        // The day off stays invented under another country.
        assertEquals(mapOf("forecast.extraHolidays" to listOf("2026-05-15")), words(Profile("bare", deliveryTracker = example.deliveryTracker, forecast = ForecastSettings("BE", listOf("2026-05-15")))))
    }
}
