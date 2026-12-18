package com.skohscripts.hermes.core

/** A work item of a delivery tracker: the skeleton's part of the neutral model (decision 0004, skeleton R1). */
data class WorkItem(
    /** Unique in its project, from 1. */
    val number: Long,
    /** Any text, possibly empty. */
    val title: String,
    val state: WorkItemState,
    val webUrl: String,
)

enum class WorkItemState { OPEN, CLOSED }
