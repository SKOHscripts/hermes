package com.skohscripts.hermes.core.links

import kotlinx.serialization.Serializable

/** The link of a request to the work items that answer it, none included (links R1). */
@Serializable
data class RequestLink(val request: Long, val workItems: List<Long> = emptyList())

/** The work item numbers of [text] (links R2): split at commas and semicolons, positive whole numbers only, each once. */
fun workItemIds(text: String): List<Long> = text.split(',', ';').mapNotNull { it.trim().toLongOrNull() }.filter { it > 0 }.distinct()
