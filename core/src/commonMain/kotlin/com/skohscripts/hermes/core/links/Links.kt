package com.skohscripts.hermes.core.links

import com.skohscripts.hermes.core.priorities.Review
import kotlinx.serialization.Serializable

/**
 * The link of a request to the work items that answer it, none included (links R1), with what the last sync read of
 * the request (links R8): the dates are the tracker's texts, [syncedAt] the caller's.
 */
@Serializable
data class RequestLink(
    val request: Long,
    val workItems: List<Long> = emptyList(),
    /** The request this one was discovered under (links R9). */
    val parent: Long? = null,
    val subject: String = "",
    val status: String = "",
    val batch: String = "",
    val version: String? = null,
    val closedAt: String? = null,
    val updatedAt: String? = null,
    /** The followed custom fields, by the profile's names, and their values at the sync before. */
    val followed: Map<String, String> = emptyMap(),
    val followedBefore: Map<String, String> = emptyMap(),
    /** Why the last read failed; `null` after a read that succeeded. */
    val error: String? = null,
    val syncedAt: String? = null,
    /** What each stakeholder says of the request, by ID, and the owner's arbitration (collaborative-priorities R4). */
    val reviews: Map<String, Review> = emptyMap(),
    val arbitration: Int? = null,
)

/** The work item numbers of [text] (links R2): split at commas and semicolons, positive whole numbers only, each once. */
fun workItemIds(text: String): List<Long> = text.split(',', ';').mapNotNull { it.trim().toLongOrNull() }.filter { it > 0 }.distinct()
