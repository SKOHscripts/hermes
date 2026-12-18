package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState

/** The invented demo project shared by the demo, the page's tests and WALL-E's tests (skeleton R19). */
object DemoData {
    const val PROJECT = "example-group/example-project"
    const val TOKEN = "demo-token"

    private val titles = listOf(
        "Write the build specification",
        "Create the Gradle project and its seven modules",
        "Check the module dependencies in the build",
        "Define the profile format and its schema",
        "Read the work items of a GitLab project",
        "List the work items on a page",
        "Print the work items from native WALL-E in dry run",
        "Serve a synthetic tracker for the demo",
        "Package the application with its own Java runtime",
        "Release the application and WALL-E from one commit",
        "Replay the conformance fixtures on both targets",
        "Store the token of the delivery tracker in the keyring",
    )

    /** 12 work items numbered 1 to 12: the first 4 closed, the other 8 open. */
    val workItems: List<WorkItem> = titles.mapIndexed { index, title ->
        val number = index + 1L
        WorkItem(
            number = number,
            title = title,
            state = if (number <= 4) WorkItemState.CLOSED else WorkItemState.OPEN,
            webUrl = "https://gitlab.example.org/$PROJECT/-/issues/$number",
        )
    }

    /** A synthetic tracker holding the demo project, answering [token]. */
    fun fake(token: String = TOKEN): FakeGitLab = FakeGitLab(token).apply { addProject(PROJECT, workItems) }
}
