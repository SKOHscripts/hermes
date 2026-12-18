package com.skohscripts.hermes.core.guards

/**
 * True when a tracker request may be sent (guards R11): a read ([method] GET, HEAD or OPTIONS, any case, or a [path]
 * ending with one of [readOnlyPaths]) always passes; a write passes outside an interactive request
 * ([roleCapabilities] `null`), or when the role holds at least one of the [required] capabilities.
 */
fun writeAllowed(
    method: String,
    path: String,
    required: Set<String>,
    roleCapabilities: Set<String>?,
    readOnlyPaths: List<String>,
): Boolean =
    method.uppercase() in READ_METHODS ||
        readOnlyPaths.any { path.endsWith(it) } ||
        roleCapabilities == null ||
        required.any { it in roleCapabilities }

private val READ_METHODS = setOf("GET", "HEAD", "OPTIONS")
