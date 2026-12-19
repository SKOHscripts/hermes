package com.skohscripts.hermes.core.priorities

import kotlinx.serialization.Serializable
import kotlin.math.round

/** Somebody who rates the requests (collaborative-priorities R1): [weight] is the share of the rating in the mean. */
data class Stakeholder(val id: String, val name: String, val weight: Double = 1.0, val owner: Boolean = false)

/** What a stakeholder says of a request (collaborative-priorities R4): [priority] 0 is the most urgent, `null` no rating. */
@Serializable
data class Review(val priority: Int? = null, val comment: String = "")

/** The stakeholders of a profile that declares none (collaborative-priorities R2). */
val DEFAULT_STAKEHOLDERS = listOf(
    Stakeholder("lead", "Lead", 2.0),
    Stakeholder("reviewer1", "Reviewer 1"),
    Stakeholder("reviewer2", "Reviewer 2"),
    Stakeholder("reviewer3", "Reviewer 3"),
)

/** What the reference ends the name of a weight with: an ID that ends so is none (collaborative-priorities R1). */
const val WEIGHT_SUFFIX = "_WEIGHT"

private val ID = Regex("[A-Za-z0-9_]+")

/**
 * The stakeholder that [id], [name] and [weight] declare (collaborative-priorities R1): `null` when the ID is not
 * made of letters, digits and underscores, ends with [WEIGHT_SUFFIX], or the name is blank; a weight that is no
 * number of 0 or more is 1.
 */
fun declaredStakeholder(id: String, name: String, weight: String?): Stakeholder? {
    val key = id.trim()
    if (!ID.matches(key) || key.endsWith(WEIGHT_SUFFIX) || name.isBlank()) return null
    return Stakeholder(key, name.trim(), weight?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: 1.0)
}

/** The stakeholder of a profile text, "<ID>=<name>" or "<ID>=<name>*<weight>" (collaborative-priorities R1). */
fun stakeholderOf(text: String): Stakeholder? {
    val named = text.substringAfter('=', "")
    return declaredStakeholder(text.substringBefore('='), named.substringBefore('*'), named.substringAfter('*', "").ifBlank { null })
}

/**
 * The stakeholders to rate with (collaborative-priorities R2, R3): the [declared] ones, the owner first then by
 * ID, the owner being [ownerId] or the first ID; without any, the defaults in their order, the owner being
 * [ownerId] or the first.
 */
fun stakeholders(declared: List<Stakeholder>, ownerId: String?): List<Stakeholder> {
    val listed = declared.ifEmpty { DEFAULT_STAKEHOLDERS }
    val owner = listed.firstOrNull { it.id == ownerId }?.id ?: if (declared.isEmpty()) listed.first().id else listed.minOf { it.id }
    val marked = listed.map { it.copy(owner = it.id == owner) }
    return if (declared.isEmpty()) marked else marked.sortedWith(compareBy({ !it.owner }, { it.id }))
}

/** The mean of the ratings of [stakeholders] among [reviews], by weight (collaborative-priorities R4). */
fun weightedMean(reviews: Map<String, Review>, stakeholders: List<Stakeholder>): Double? {
    val rated = stakeholders.mapNotNull { stakeholder -> reviews[stakeholder.id]?.priority?.let { it to stakeholder.weight } }
    val weights = rated.sumOf { it.second }
    return if (weights > 0) rated.sumOf { it.first * it.second } / weights else null
}

/** The priority that orders a request (collaborative-priorities R4): the arbitration, else the mean. */
fun finalPriority(arbitration: Int?, reviews: Map<String, Review>, stakeholders: List<Stakeholder>): Double? =
    arbitration?.toDouble() ?: weightedMean(reviews, stakeholders)

/** [value] as the pages show it (collaborative-priorities R5): two decimals at most, no zero at the end; empty for none. */
fun shownPriority(value: Double?): String = value?.let { (round(it * 100) / 100).toString().removeSuffix(".0") }.orEmpty()

/**
 * The priority that a form field or a cell holds (collaborative-priorities R7, R11): `null` inside the result for a blank one,
 * and a failure for a text that is no whole number of 0 or more.
 */
fun wholePriority(text: String): Result<Int?> = when {
    text.isBlank() -> Result.success(null)
    // "3.0" is 3: a spreadsheet writes a whole number so.
    else -> text.trim().toDoubleOrNull()?.takeIf { it >= 0 && it % 1.0 == 0.0 && it <= Int.MAX_VALUE }?.let { Result.success(it.toInt()) }
        ?: Result.failure(IllegalArgumentException(text))
}
