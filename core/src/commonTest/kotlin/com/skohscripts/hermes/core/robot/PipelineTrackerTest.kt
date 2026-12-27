package com.skohscripts.hermes.core.robot

import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.ProfileException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PipelineTrackerTest {
    private fun tracker(name: String, project: String, address: String = GITLAB, provider: String = "gitlab") =
        """{"name": "$name", "provider": "$provider", "apiUrl": "$address", "project": "$project"}"""

    /** Two projects of one GitLab, one of another GitLab with the path of the first, and a repository. */
    private val four = arrayOf(tracker("app", "group/app"), tracker("lib", "group/lib"), tracker("far", "group/app", FAR), tracker("site", "group/site", GITHUB_API, "github"))

    private fun settings(vararg env: Pair<String, String>, apiUrl: String? = null, project: String? = null, trackers: Array<String> = four) =
        parseProduct("""{"name": "team", "product": {"trackers": [${trackers.joinToString()}]}}""").trackerOfPipeline(apiUrl, project, env.toMap()).deliveryTracker

    private fun chosen(vararg env: Pair<String, String>, apiUrl: String? = null, project: String? = null) = settings(*env, apiUrl = apiUrl, project = project).name

    /** ci-robot R18: the tracker is the one at the address and of the project of the options, else of the variables of GitLab CI or of GitHub Actions. */
    @Test
    fun takesTheTrackerOfItsPipeline() {
        val ofApp = arrayOf("CI_API_V4_URL" to GITLAB, "CI_PROJECT_ID" to "7", "CI_PROJECT_PATH" to "group/app")
        val ofLib = arrayOf("CI_API_V4_URL" to GITLAB, "CI_PROJECT_ID" to "42", "CI_PROJECT_PATH" to "group/lib")
        assertEquals("app", chosen(*ofApp))
        assertEquals("lib", chosen(*ofLib))
        assertEquals("app", chosen("CI_API_V4_URL" to "https://GitLab.example.org/api/v4/", "CI_PROJECT_PATH" to "Group/App"))
        // The same path and the same number at another address are another project.
        assertEquals("far", chosen("CI_API_V4_URL" to FAR, "CI_PROJECT_ID" to "42", "CI_PROJECT_PATH" to "group/app"))

        val onGitHub = arrayOf("GITHUB_API_URL" to GITHUB_API, "GITHUB_REPOSITORY" to "group/site")
        assertEquals("site", chosen(*onGitHub))
        assertEquals("site", chosen("CI_API_V4_URL" to "", "CI_PROJECT_ID" to "", "CI_PROJECT_PATH" to "", *onGitHub))
        assertEquals("app", chosen(*ofApp, *onGitHub))

        // An option replaces the variables of what it gives: neither the number nor the path of the pipeline is kept beside --project.
        assertEquals("app", chosen(*ofLib, project = "group/app"))
        assertEquals("far", chosen(*ofApp, apiUrl = "$FAR/"))
        assertEquals("far", chosen(apiUrl = FAR, project = "group/app"))

        // A number in the profile gives way to the path that the run says; a path stays as the profile writes it.
        val numbered = arrayOf(tracker("app", "group/app"), tracker("lib", "42"))
        assertEquals("lib" to "group/lib", settings(*ofLib, trackers = numbered).let { it.name to it.project })
        assertEquals("group/app", settings("CI_API_V4_URL" to GITLAB, "CI_PROJECT_PATH" to "Group/App").project)
    }

    /** ci-robot R20: no tracker, several, a run that does not say its address or its project, or a project whose path is not known: the profile is refused with what the run says and what it lists. */
    @Test
    fun stopsWithoutOneTracker() {
        fun refusal(vararg env: Pair<String, String>, project: String? = null, trackers: Array<String> = four) =
            assertFailsWith<ProfileException> { settings(*env, project = project, trackers = trackers) }.problems.single()
        val listed = "it lists app (group/app at $GITLAB), lib (group/lib at $GITLAB), far (group/app at $FAR), site (group/site at $GITHUB_API)"
        assertEquals(
            "product: none of its delivery trackers is 9 or group/other at $GITLAB, the project of this run: $listed",
            refusal("CI_API_V4_URL" to "$GITLAB/", "CI_PROJECT_ID" to "9", "CI_PROJECT_PATH" to "group/other"),
        )
        // The path of the pipeline does not stand in for a project that the option names.
        assertEquals(
            "product: none of its delivery trackers is group/other at $GITLAB, the project of this run: $listed",
            refusal("CI_API_V4_URL" to GITLAB, "CI_PROJECT_PATH" to "group/app", project = "group/other"),
        )
        assertEquals(
            "product: app and same are both 7 or group/app at $GITLAB, the project of this run: keep one of them",
            refusal("CI_API_V4_URL" to GITLAB, "CI_PROJECT_ID" to "7", "CI_PROJECT_PATH" to "group/app", trackers = arrayOf(tracker("app", "group/app"), tracker("same", "7"))),
        )
        val unsaid = "product: nothing says which of its delivery trackers is the project of this run: run WALL-E in its pipeline, or give --api-url and --project; $listed"
        assertEquals(unsaid, refusal())
        // One project of that path only: the project alone never chooses.
        assertEquals(unsaid, refusal("CI_PROJECT_PATH" to "group/lib"))
        // Nor does the address of one system with the project of the other.
        assertEquals(unsaid, refusal("CI_API_V4_URL" to GITHUB_API, "GITHUB_REPOSITORY" to "group/site"))
        // The number of another project, then that of the run, which says no path.
        val numbered = arrayOf(tracker("app", "group/app"), tracker("lib", "42"))
        val pathless = "product: lib gives its project by a number, 42: give its path, by which the texts name it"
        assertEquals(pathless, refusal("CI_API_V4_URL" to GITLAB, "CI_PROJECT_ID" to "7", "CI_PROJECT_PATH" to "group/app", trackers = numbered))
        assertEquals(pathless, refusal("CI_API_V4_URL" to GITLAB, "CI_PROJECT_PATH" to "group/app", project = "42", trackers = numbered))
    }
}

private const val GITLAB = "https://gitlab.example.org/api/v4"
private const val FAR = "https://gitlab.example.com/api/v4"
private const val GITHUB_API = "https://api.github.com"
