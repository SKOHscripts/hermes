package com.skohscripts.hermes.core

/**
 * A request tracker: the requests of the stakeholders, read by their ID (providers R17, R18, R21). Every function
 * throws [TrackerException]; one whose capability the tracker lacks throws it before reading anything.
 */
interface RequestTracker {
    /** What the tracker supports beyond reading a request (R21). */
    val capabilities: Set<RequestCapability>

    suspend fun request(id: Long): Request

    /** The IDs of the leaves of the tree below request [id], depth first; none when it has no sub-request (R18). */
    suspend fun leafSubRequests(id: Long): List<Long>
}

/** What a request tracker supports beyond reading a request (decision 0005, providers R21). */
enum class RequestCapability(val label: String) {
    SUB_REQUESTS("sub-requests"),
}

/**
 * A request of a stakeholder (providers R17, decision 0004): [batch] is its project in the request tracker; the dates
 * are the tracker's text (ISO 8601); [customFields] gives a value as text per name.
 */
data class Request(
    val id: Long,
    val subject: String = "",
    val status: String = "",
    val batch: String = "",
    val targetVersion: String? = null,
    val closedAt: String? = null,
    val updatedAt: String? = null,
    val description: String = "",
    val customFields: Map<String, String> = emptyMap(),
)
