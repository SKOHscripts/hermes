package com.skohscripts.hermes.core.robot

/** Where WALL-E's mode comes from (ci-robot R2). */
enum class ModeOrigin { FLAG, VARIABLE, VARIABLE_ABSENT }

/** WALL-E's mode: [simulate] for a dry run, and its [origin] (ci-robot R2). */
data class DryRunMode(val simulate: Boolean, val origin: ModeOrigin)

private val SIMULATE = setOf("1", "true", "yes", "y", "on")
private val WRITE = setOf("", "0", "false", "no", "n", "off")

/**
 * The mode from the dry-run [flag] and the value of the mode [variable], `null` when absent (ci-robot R2): the value,
 * trimmed and in any case, simulates or writes; any other value answers `null`, even with the flag, which otherwise
 * forces the dry run.
 */
fun dryRunMode(flag: Boolean, variable: String?): DryRunMode? {
    val value = variable?.trim()?.lowercase()
    if (value != null && value !in SIMULATE && value !in WRITE) return null
    return when {
        flag -> DryRunMode(true, ModeOrigin.FLAG)
        value == null -> DryRunMode(false, ModeOrigin.VARIABLE_ABSENT)
        else -> DryRunMode(value in SIMULATE, ModeOrigin.VARIABLE)
    }
}
