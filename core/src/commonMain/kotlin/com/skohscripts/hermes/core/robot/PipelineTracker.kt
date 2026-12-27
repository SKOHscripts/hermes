package com.skohscripts.hermes.core.robot

import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.ProfileException

/**
 * The tracker of this product, one of several, that is the project of a pipeline (ci-robot R18): its address is that of the option
 * [apiUrl] and its project that of the option [project], else those of the variables [env] of GitLab CI, else of GitHub Actions.
 * The profile is refused when none is, or several (R20).
 */
fun Product.trackerOfPipeline(apiUrl: String?, project: String?, env: Map<String, String>): Profile {
    fun given(vararg names: String) = names.mapNotNull { name -> env[name]?.takeIf { it.isNotEmpty() } }
    fun refuse(why: String): Nothing = throw ProfileException(listOf("product: $why"))
    // The address of one system never goes with the project of the other.
    val gitLab = given("CI_API_V4_URL", "CI_PROJECT_ID", "CI_PROJECT_PATH").isNotEmpty()
    val address = (apiUrl ?: given(if (gitLab) "CI_API_V4_URL" else "GITHUB_API_URL").firstOrNull())?.removeSuffix("/")
    val projects = when {
        project != null -> listOf(project)
        // The profile holds the number or the path.
        gitLab -> given("CI_PROJECT_ID", "CI_PROJECT_PATH")
        else -> given("GITHUB_REPOSITORY")
    }
    val listed = "it lists " + trackers.joinToString { one -> one.deliveryTracker.let { "${it.name} (${it.project} at ${it.apiUrl})" } }
    if (address == null || projects.isEmpty()) {
        refuse("nothing says which of its delivery trackers is the project of this run: run WALL-E in its pipeline, or give --api-url and --project; $listed")
    }
    val run = "${projects.joinToString(" or ")} at $address, the project of this run"
    val found = trackers.filter { one ->
        one.deliveryTracker.let { it.apiUrl.equals(address, ignoreCase = true) && projects.any { name -> name.equals(it.project, ignoreCase = true) } }
    }
    return when (found.size) {
        0 -> refuse("none of its delivery trackers is $run: $listed")
        1 -> found.single()
        else -> refuse("${found.joinToString(" and ") { it.deliveryTracker.name }} are both $run: keep one of them")
    }
}
