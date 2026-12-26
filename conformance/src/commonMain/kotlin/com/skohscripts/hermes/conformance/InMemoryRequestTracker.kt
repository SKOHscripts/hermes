package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.RequestCapability
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException

/**
 * The in-memory request-tracker connector (providers R22): no capability, so that the abstraction tests do not quietly
 * become Redmine's.
 */
class InMemoryRequestTracker(requests: List<Request>) : RequestTracker {
    private val requests = requests.associateBy { it.id }

    override val capabilities: Set<RequestCapability> = emptySet()

    override suspend fun request(id: Long): Request = requests[id] ?: throw TrackerException(TrackerError.RequestNotFound(id))

    override suspend fun leafSubRequests(id: Long): List<Long> =
        throw TrackerException(TrackerError.NotSupported(RequestCapability.SUB_REQUESTS))

    override suspend fun updateDescription(id: Long, change: (String) -> String?): Boolean =
        throw TrackerException(TrackerError.NotSupported(RequestCapability.DESCRIPTION_WRITES))
}
