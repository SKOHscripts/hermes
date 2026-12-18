package com.skohscripts.hermes.core

/** A delivery tracker as the skeleton reads it: the work items of one project, read only (skeleton R1, R4). */
interface DeliveryTracker {
    /** Every work item of the project, open and closed, sorted by number; throws [TrackerException]. */
    suspend fun workItems(): List<WorkItem>
}

/** Why a tracker could not be read (skeleton R5) or refused a write (R4). The messages never hold the token. */
sealed class TrackerError(val message: String) {
    class Unreachable(host: String, cause: String) : TrackerError("cannot reach $host: $cause")
    class TokenRefused : TrackerError("the token was refused (HTTP 401)")
    class AccessDenied(project: String) : TrackerError("access to $project is denied (HTTP 403)")
    class ProjectNotFound(project: String) : TrackerError("project $project was not found (HTTP 404)")
    class Redirection(location: String) : TrackerError("unexpected redirection to $location")
    class HttpStatus(status: Int) : TrackerError("the tracker answered HTTP $status")
    class UnexpectedAnswer(detail: String) : TrackerError("unexpected answer from the tracker: $detail")
    class TooManyItems : TrackerError("more than 10,000 work items: not supported by this version")
    class WritesNotAvailable : TrackerError("writes are not available in this version")
}

class TrackerException(val reason: TrackerError) : Exception(reason.message)
