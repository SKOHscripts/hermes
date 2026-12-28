package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.PlannedWrite
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.guards.DescriptionProblem
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.guards.replaceOrAppendBlock
import com.skohscripts.hermes.core.product.productOf
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest

/**
 * The change of the shadow run (providers R33): the line of its neutral block and its two labels. The command of the
 * reference plans the same ones, so none of them is an option.
 */
internal const val SHADOW_LINE = "Shadow run: a neutral block in place of the steering block."
internal const val SHADOW_ADDED_LABEL = "hermes-shadow-added"
internal const val SHADOW_REMOVED_LABEL = "hermes-shadow-removed"

/** The shadow run says where it is each time it has planned this many work items (providers R33). */
internal const val SHADOW_PROGRESS_STEP = 50

/**
 * `hermes shadow <file> [--profile PATH]` (providers R33): plans one neutral change for each work item of the
 * profile's project, with a connector that sends no write, and writes to the file what the guard says and what would
 * be sent. It reads every work item again, closed ones included: on a large project it lasts, and says on the error
 * output where it is every [progressStep] work items. The exit code: 0 when the file was written, 2 otherwise.
 */
internal suspend fun shadowCommand(
    args: List<String>,
    env: Map<String, String>,
    keyring: Keyring,
    out: (String) -> Unit,
    err: (String) -> Unit,
    progressStep: Int = SHADOW_PROGRESS_STEP,
): Int {
    var file: String? = null
    var profilePath: String? = null
    fun usage(message: String): Int {
        err(message)
        err(USAGE)
        return 2
    }
    val rest = ArrayDeque(args)
    while (rest.isNotEmpty()) {
        val option = rest.removeFirst()
        when {
            option == "--profile" -> profilePath = rest.removeFirstOrNull() ?: return usage("option --profile needs a value")
            option.startsWith("--") || file != null -> return usage("unknown option $option")
            else -> file = option
        }
    }
    if (file == null) return usage("shadow needs the file to write")
    val profile = loadProfile(profilePath ?: defaultProfilePath(env), err) ?: return 2
    // The commands of a GitLab, with its token, must not leave for another tracker (providers R39).
    if (profile.deliveryTracker.provider != "gitlab") {
        err("the tracker of the profile is ${profile.deliveryTracker.provider}: this command knows GitLab only")
        return 2
    }
    val dependencies = profile.dependencies
    if (dependencies == null) {
        err("profile ${profile.name} names no managed region: the shadow run needs its steering markers")
        return 2
    }
    val token = try {
        resolveToken(env, keyring, productOf(profile), err = err)
    } catch (e: TokenException) {
        e.message!!.lines().forEach(err)
        return 2
    }
    val settings = profile.deliveryTracker
    val outbound = try {
        Outbound.of(env).also { it.lines(listOf(settings.apiUrl)) }
    } catch (e: NetworkException) {
        err(e.message!!)
        return 2
    }
    val markers = Markers(dependencies.steeringMarkers.start, dependencies.steeringMarkers.end)
    val block = "${markers.start}\n$SHADOW_LINE\n${markers.end}"
    val plan = mutableListOf<PlannedWrite>()
    val client = outbound.client(settings.apiUrl, err)
    val records = try {
        // A connector of its own, outside the lock of the dry run: with a plan it sends no write (providers R15),
        // and takes no backup, so the store is not opened.
        val tracker = GitLabTracker(settings.apiUrl, settings.project, token, client, DescriptionWrites(markers, dependencies.headings) { _, _ -> }, plan = plan)
        err("shadow run: reading the work items of the project, open and closed...")
        val items = tracker.workItems()
        err("shadow run: ${items.size} work item(s) to plan; nothing is sent to the tracker")
        items.mapIndexed { index, item ->
            val planned = plan.size
            val change = WorkItemChange(replaceOrAppendBlock(item.description, block, markers), listOf(SHADOW_ADDED_LABEL), listOf(SHADOW_REMOVED_LABEL))
            val problems = try {
                tracker.update(item.number, change)
                null
            } catch (e: TrackerException) {
                (e.reason as? TrackerError.DescriptionRefused)?.problems ?: throw e
            }
            val done = index + 1
            if (done % progressStep == 0 && done < items.size) err("shadow run: $done / ${items.size} work item(s)")
            record(item, problems, plan.subList(planned, plan.size).toList())
        }
    } catch (e: TrackerException) {
        err("shadow run: ${e.message}")
        return 2
    } finally {
        client.close()
    }
    val text = buildJsonObject {
        put("format", 1)
        putJsonArray("items") { records.forEach(::add) }
    }.toString()
    val path = Path.of(file)
    try {
        withContext(Dispatchers.IO) { writeOwnerOnly(path, text) }
    } catch (e: IOException) {
        err("cannot write $file: ${e.message}")
        return 2
    }
    val refused = records.count { it.getValue("verdict").toString() == "\"refused\"" }
    out("shadow run: ${records.size} work item(s), ${records.size - refused} written, $refused refused; nothing was sent to the tracker")
    out("$path")
    return 0
}

/** What the shadow run keeps of one work item: [problems] is `null` when the guard let the change pass. */
private fun record(item: WorkItem, problems: List<DescriptionProblem>?, writes: List<PlannedWrite>): JsonObject = buildJsonObject {
    put("number", item.number)
    // The fingerprint of the text the change was planned from: the comparison sees an item edited between the two runs.
    put("live", MessageDigest.getInstance("SHA-256").digest(item.description.encodeToByteArray()).joinToString("") { "%02x".format(it) })
    put("verdict", if (problems == null) "written" else "refused")
    putJsonArray("problems") {
        problems.orEmpty().forEach { problem ->
            add(
                when (problem) {
                    DescriptionProblem.Erased -> "erased"
                    is DescriptionProblem.LostAttachments -> "lostAttachments"
                    is DescriptionProblem.LostLines -> "lostLines"
                },
            )
        }
    }
    putJsonArray("writes") {
        writes.forEach { write ->
            addJsonObject {
                put("method", write.method)
                put("path", write.path)
                put("body", write.body ?: JsonNull)
            }
        }
    }
}

/** Writes [text] to [path], replaced if it exists, for its owner alone: the planned bodies hold descriptions (decision 0006). */
private fun writeOwnerOnly(path: Path, text: String) {
    Files.deleteIfExists(path)
    try {
        Files.createFile(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
    } catch (e: UnsupportedOperationException) {
        Files.createFile(path) // a file system without POSIX permissions
    }
    try {
        Files.writeString(path, text)
    } catch (e: IOException) {
        Files.deleteIfExists(path)
        throw e
    }
}
