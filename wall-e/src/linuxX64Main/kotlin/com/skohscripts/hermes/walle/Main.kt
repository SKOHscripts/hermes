package com.skohscripts.hermes.walle

import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.NoAnswer
import com.skohscripts.hermes.core.HermesBuild
import com.skohscripts.hermes.core.PlannedWrite
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.dependencies.DependencyRun
import com.skohscripts.hermes.core.dependencies.RunStep
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.profile.Access
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.ProfileException
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.robot.DryRunMode
import com.skohscripts.hermes.core.robot.ModeOrigin
import com.skohscripts.hermes.core.robot.ReminderRun
import com.skohscripts.hermes.core.robot.dryRunMode
import com.skohscripts.hermes.core.robot.linksAround
import com.skohscripts.hermes.core.robot.trackerOfPipeline
import com.skohscripts.hermes.providers.ERROR_OUTPUT
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.providers.requestLink
import io.ktor.client.HttpClient
import io.ktor.client.engine.curl.Curl
import io.ktor.http.Url
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.runBlocking
import platform.posix.S_IFMT
import platform.posix.S_IFREG
import platform.posix.fclose
import platform.posix.ferror
import platform.posix.fopen
import platform.posix.fputs
import platform.posix.fread
import platform.posix.getenv
import platform.posix.stat
import platform.posix.stderr
import kotlin.system.exitProcess
import kotlin.time.Clock
import kotlin.time.Instant

const val USAGE = """usage: wall-e --profile PATH [--dry-run] [--force] [--max-writes N] [--max-reminders N] [--api-url URL] [--project ID_OR_PATH]
       wall-e --help | --version
The token is read from GITLAB_TRIAGE_TOKEN only, the mode from TRIAGE_DRY_RUN; the API address and the project
default to CI_API_V4_URL and CI_PROJECT_ID, then to the profile's. When the profile lists several trackers, they
say which one this run is for."""

/** The CA bundle when SSL_CERT_FILE names no file (ci-robot R7). */
const val DEFAULT_CA_BUNDLE = "/etc/ssl/certs/ca-certificates.crt"

/** Planned writes above which WALL-E stops without --force (ci-robot R4). */
const val ALERT_THRESHOLD = 500

/** Writes sent per run without --max-writes (ci-robot R4). */
const val DEFAULT_MAX_WRITES = 50

/** First reminders and follow-ups sent per run without --max-reminders (ci-robot R15). */
const val DEFAULT_MAX_REMINDERS = 30

private val VARIABLES = listOf(
    "CI_API_V4_URL", "CI_PROJECT_ID", "CI_PROJECT_PATH", "GITHUB_API_URL", "GITHUB_REPOSITORY", "GITLAB_TRIAGE_TOKEN", "SSL_CERT_FILE", "TRIAGE_DRY_RUN",
    "https_proxy", "HTTPS_PROXY", "http_proxy", "all_proxy", "ALL_PROXY",
)

@OptIn(ExperimentalForeignApi::class)
fun main(args: Array<String>) {
    val env = VARIABLES.mapNotNull { name -> getenv(name)?.toKString()?.let { name to it } }.toMap()
    val code = runBlocking { run(args.toList(), env, ::println, { fputs("$it\n", stderr) }) }
    exitProcess(code)
}

/**
 * WALL-E's command line (ci-robot R1 to R8, R15 to R20, build R5); returns the exit code. [now] is the instant the reminders
 * are planned at. libcurl reads the proxy variables itself: those of [env] only name one (R21).
 */
suspend fun run(args: List<String>, env: Map<String, String>, out: (String) -> Unit, err: (String) -> Unit, now: Instant = Clock.System.now()): Int {
    var dryRun = false
    var force = false
    val values = mutableMapOf<String, String>()
    val rest = ArrayDeque(args)
    while (rest.isNotEmpty()) {
        when (val option = rest.removeFirst()) {
            "--help" -> return 0.also { out(USAGE) }
            "--version" -> return 0.also { out("wall-e ${HermesBuild.VERSION}") }
            "--dry-run" -> dryRun = true
            "--force" -> force = true
            "--profile", "--max-writes", "--max-reminders", "--api-url", "--project" ->
                values[option] = rest.removeFirstOrNull() ?: return usageError(err, "option $option needs a value")
            else -> return usageError(err, "unknown option $option")
        }
    }
    val (maxWrites, maxReminders) = listOf("--max-writes" to DEFAULT_MAX_WRITES, "--max-reminders" to DEFAULT_MAX_REMINDERS).map { (option, default) ->
        values[option]?.let { it.toIntOrNull()?.takeIf { n -> n >= 0 } ?: return fail(err, "$option must be a whole number of 0 or more") } ?: default
    }
    val variable = env["TRIAGE_DRY_RUN"]
    val mode = dryRunMode(dryRun, variable) ?: return fail(
        err,
        "TRIAGE_DRY_RUN=\"$variable\" is not recognised: 1, true, yes, y or on simulate; 0, false, no, n, off, empty or absent write. Nothing was written.",
    )
    val path = values["--profile"]
    val token = env["GITLAB_TRIAGE_TOKEN"]?.trim()?.takeIf { it.isNotEmpty() }
    if (path == null || token == null) {
        return fail(err, "missing " + listOfNotNull("--profile".takeIf { path == null }, "GITLAB_TRIAGE_TOKEN".takeIf { token == null }).joinToString(", "))
    }
    val (product, profile) = try {
        val product = parseProduct(readText(path) ?: return fail(err, "profile $path: cannot be read"))
        product to if (product.trackers.size == 1) product.single() else product.trackerOfPipeline(values["--api-url"], values["--project"], env)
    } catch (e: ProfileException) {
        e.problems.forEach { err("wall-e: profile $path: $it") }
        return 2
    }
    val several = product.trackers.size > 1
    profile.retired.forEach { err("wall-e: profile $path: $it: no longer used, it can stay") }
    val delivery = profile.deliveryTracker
    // The requests of a GitLab, with its token, must not leave for another tracker (providers R39).
    if (delivery.provider != "gitlab") return fail(err, "the tracker ${if (several) "${delivery.name} " else ""}of the profile is ${delivery.provider}: this command knows GitLab only")
    if (!mode.simulate && delivery.access == Access.READ) return fail(err, "${delivery.name} is read-only in the profile")
    val settings = profile.dependencies ?: return fail(err, "profile $path: no dependencies settings")
    // One of several is reached where the profile says, which is where the run says (ci-robot R18).
    val apiUrl = if (several) delivery.apiUrl else (values["--api-url"] ?: env["CI_API_V4_URL"]?.takeIf { it.isNotEmpty() } ?: delivery.apiUrl).removeSuffix("/")
    val project = if (several) delivery.project else values["--project"] ?: env["CI_PROJECT_ID"]?.takeIf { it.isNotEmpty() } ?: delivery.project
    out(modeLine(mode, variable))
    if (several) out("Tracker: ${delivery.name}, $project at $apiUrl.")
    val writes = DescriptionWrites(Markers(settings.steeringMarkers.start, settings.steeringMarkers.end), settings.headings) { _, _ -> }
    val requests = if (mode.simulate) mutableListOf<PlannedWrite>() else null
    return HttpClient(Curl) {
        engine { caInfo = caBundle(env) }
        install("failures") { attributes.put(ERROR_OUTPUT) { err("wall-e: $it") } }
    }.use { client ->
        val tracker = GitLabTracker(apiUrl, project, token, client, writes, plan = requests)
        fun unread(e: TrackerException, what: String): Int {
            val code = fail(err, what + e.message)
            wayHint(e, apiUrl, env)?.let { err("wall-e: $it") }
            return code
        }
        val (run, plan, links) = try {
            // Read once, for the run and for what this tracker says of the others (ci-robot R18).
            val items = tracker.workItems()
            val native = if (!several || Part.LINKS !in delivery.parts) emptyList() else try {
                tracker.nativeLinks()
            } catch (e: TrackerException) {
                return@use unread(e, "the links of ${delivery.name} with other projects cannot be read: ")
            }
            val links = if (several) product.linksAround(profile, items, native, GitLabTracker.WORK_ITEM_LINK, profile.requestLink) else null
            val run = DependencyRun(tracker, settings, GitLabTracker.WORK_ITEM_LINK, profile.requestLink, across = links, believesRows = true)
            Triple(run, run.plan(items), links)
        } catch (e: TrackerException) {
            return@use unread(e, "")
        }
        plan.notes.forEach { out("Note: ${it.english}") }
        // The robot is given no link, so the step of the request blockers plans nothing (dependencies R28).
        val counts = (RunStep.entries - RunStep.REQUESTS).map { step -> plan.writes.count { it.step == step } }
        out(
            "${plan.items} work item(s) read from $project: ${plan.writes.size} write(s) planned (${counts[0]} ancestor labels and " +
                "must-have milestone, ${counts[1]} native links, ${counts[2]} propagation, ${counts[3]} blocked-by sections, ${counts[4]} derived states).",
        )
        if (plan.writes.size > ALERT_THRESHOLD && !force) {
            if (!mode.simulate) {
                err("wall-e: ${plan.writes.size} writes planned, above the alert threshold of $ALERT_THRESHOLD: the settings are probably wrong. Run again with --force if this is intended.")
                plan.writes.take(20).forEach { err("  #${it.item}: ${it.text}") }
                err("Nothing was written.")
                return@use 3
            }
            out("Dry run: in write mode, this run would stop here.")
        }
        // The sort is stable: an item's link writes stay before its rewrite, whose sync marker reads them (ci-robot § Decisions).
        val ordered = plan.writes.sortedByDescending { it.item }
        val kept = if (force) ordered else ordered.take(maxWrites)
        if (kept.size < ordered.size) out("Slice of this run: ${kept.size} write(s), ${ordered.size - kept.size} postponed to the next run.")
        var failed = 0
        // One write of the run or one action of the reminders: printed, sent, then the requests a dry run recorded for it.
        suspend fun send(item: Long, text: String, apply: suspend () -> String?) {
            out(if (mode.simulate) "dry run: #$item: $text" else "#$item: $text")
            val recorded = requests?.size ?: 0
            val error = apply()
            requests?.drop(recorded)?.forEach { out("  ${it.method} ${it.path}" + (it.body?.let { body -> " $body" } ?: "")) }
            if (error != null) {
                failed++
                err("wall-e: #$item: $error")
            }
        }
        for (write in kept) send(write.item, write.text) { run.apply(listOf(write)).singleOrNull()?.error }
        val categorisation = profile.categorisation
        if (categorisation?.reminders != null) {
            val reminders = ReminderRun(tracker, categorisation, settings, GitLabTracker.WORK_ITEM_LINK, profile.requestLink, links?.reader)
            val journal = reminders.plan(plan.planned, now, maxReminders, force, ordered.size - kept.size)
            journal.problems.forEach { err("wall-e: $it") }
            journal.lines.forEach(out)
            for (action in journal.actions) send(action.item, action.text) { reminders.apply(action) }
            journal.coverage.forEach(out)
        }
        if (failed == 0) return@use 0
        err("wall-e: $failed write(s) failed: they are tried again at the next run.")
        1
    }
}

/**
 * What to check when [error] is a tracker at [apiUrl] that did not answer (ci-robot R21, R22), or `null`. It names
 * variables, never their values: a proxy address may hold a password.
 */
internal fun wayHint(error: TrackerException, apiUrl: String, env: Map<String, String>): String? {
    val why = (error.reason as? TrackerError.Unreachable ?: return null).why
    val url = Url(apiUrl)
    val detail = (error.description as? ErrorDescription.Network)?.detail.orEmpty()
    if (why == NoAnswer.UNTRUSTED_CERTIFICATE) return certificateHint(url.host, "CURLE_SSL_CACERT" in detail, env)
    // The order of libcurl (R7); it matches no_proxy itself, so the line does not say whether the host is exempt.
    val secure = url.protocol.name == "https"
    val own = if (secure) listOf("https_proxy", "HTTPS_PROXY") else listOf("http_proxy")
    val variable = (own + listOf("all_proxy", "ALL_PROXY")).firstOrNull { !env[it].isNullOrEmpty() }
        ?: return "no proxy variable is set for this address: where the runner reaches ${url.host} through a proxy only, set ${own.first()}."
    if ("CURLE_COULDNT_RESOLVE_PROXY" in detail) return "the name of the proxy in $variable is not known here: check $variable."
    return "the run goes by the proxy of $variable, unless no_proxy lists ${url.host}: check the address in $variable, " +
        "that this proxy runs and lets ${url.host} through, and the user name and password it may ask for."
}

private fun certificateHint(host: String, unreadable: Boolean, env: Map<String, String>): String {
    val named = !env["SSL_CERT_FILE"].isNullOrEmpty()
    if (named && caBundle(env) == env["SSL_CERT_FILE"]) {
        return if (unreadable) "no certificate can be read from the file that SSL_CERT_FILE names: give it the certificates of the authorities, in PEM."
        else "check that the file SSL_CERT_FILE names holds the authority that signed the certificate of $host, and that this certificate is in date and made for this name."
    }
    val advice = if (unreadable) {
        "no certificate can be read from $DEFAULT_CA_BUNDLE: install ca-certificates in the image of the job, or give a file of authorities in SSL_CERT_FILE."
    } else {
        "where an authority of your company signed the certificate of $host, give its file in SSL_CERT_FILE; a certificate out of date or made for another name is refused too."
    }
    return if (named) "SSL_CERT_FILE names no file, so $DEFAULT_CA_BUNDLE was used: $advice" else advice
}

private fun modeLine(mode: DryRunMode, variable: String?): String {
    val origin = when (mode.origin) {
        ModeOrigin.FLAG -> "--dry-run"
        ModeOrigin.VARIABLE_ABSENT -> "TRIAGE_DRY_RUN absent"
        ModeOrigin.VARIABLE -> "TRIAGE_DRY_RUN=\"$variable\""
    }
    return if (mode.simulate) "Mode: dry run, nothing is written ($origin)." else "Mode: write ($origin)."
}

private fun fail(err: (String) -> Unit, message: String): Int {
    err("wall-e: $message")
    return 2
}

private fun usageError(err: (String) -> Unit, message: String): Int {
    err("wall-e: $message")
    USAGE.lines().forEach(err)
    return 2
}

/** The whole file at [path] as UTF-8, or `null` when it cannot be read (ci-robot R6). */
@OptIn(ExperimentalForeignApi::class)
private fun readText(path: String): String? {
    val file = fopen(path, "rb") ?: return null
    try {
        val buffer = ByteArray(65_536)
        var bytes = ByteArray(0)
        while (true) {
            val count = buffer.usePinned { fread(it.addressOf(0), 1u, buffer.size.convert(), file) }.toInt()
            if (count <= 0) break
            bytes += buffer.copyOf(count)
        }
        return if (ferror(file) != 0) null else bytes.decodeToString()
    } finally {
        fclose(file)
    }
}

/** The file of SSL_CERT_FILE when it names one, otherwise [DEFAULT_CA_BUNDLE] (ci-robot R7). */
fun caBundle(env: Map<String, String>): String =
    env["SSL_CERT_FILE"]?.takeIf { it.isNotEmpty() && isRegularFile(it) } ?: DEFAULT_CA_BUNDLE

@OptIn(ExperimentalForeignApi::class)
private fun isRegularFile(path: String): Boolean = memScoped {
    val status = alloc<stat>()
    stat(path, status.ptr) == 0 && (status.st_mode.toInt() and S_IFMT) == S_IFREG
}
