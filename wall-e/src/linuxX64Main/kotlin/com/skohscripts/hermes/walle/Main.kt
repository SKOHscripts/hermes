package com.skohscripts.hermes.walle

import com.skohscripts.hermes.core.HermesBuild
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import io.ktor.client.HttpClient
import io.ktor.client.engine.curl.Curl
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import platform.posix.S_IFMT
import platform.posix.S_IFREG
import platform.posix.fputs
import platform.posix.getenv
import platform.posix.stat
import platform.posix.stderr
import kotlin.system.exitProcess

const val USAGE = """usage: wall-e --dry-run [--api-url URL] [--project ID_OR_PATH]
       wall-e --help | --version
The token is read from GITLAB_TRIAGE_TOKEN only; the API address and the project default to CI_API_V4_URL and
CI_PROJECT_ID."""

/** The CA bundle when SSL_CERT_FILE names no file (skeleton R17). */
const val DEFAULT_CA_BUNDLE = "/etc/ssl/certs/ca-certificates.crt"

private val VARIABLES = listOf("CI_API_V4_URL", "CI_PROJECT_ID", "GITLAB_TRIAGE_TOKEN", "SSL_CERT_FILE")

// A run of control characters in a title becomes one space on WALL-E's lines (skeleton R15).
private val CONTROL = Regex("[\\u0000-\\u001f\\u007f-\\u009f]+")

@OptIn(ExperimentalForeignApi::class)
fun main(args: Array<String>) {
    val env = VARIABLES.mapNotNull { name -> getenv(name)?.toKString()?.let { name to it } }.toMap()
    val code = runBlocking { run(args.toList(), env, ::println) { fputs("$it\n", stderr) } }
    exitProcess(code)
}

/** WALL-E's command line (skeleton R15 to R17, build R5); returns the exit code. libcurl reads the proxy variables itself. */
suspend fun run(args: List<String>, env: Map<String, String>, out: (String) -> Unit, err: (String) -> Unit): Int {
    var dryRun = false
    var apiOption: String? = null
    var projectOption: String? = null
    val rest = ArrayDeque(args)
    while (rest.isNotEmpty()) {
        when (val option = rest.removeFirst()) {
            "--help" -> return 0.also { out(USAGE) }
            "--version" -> return 0.also { out("wall-e ${HermesBuild.VERSION}") }
            "--dry-run" -> dryRun = true
            "--api-url", "--project" -> {
                val value = rest.removeFirstOrNull() ?: return usageError(err, "option $option needs a value")
                if (option == "--api-url") apiOption = value else projectOption = value
            }
            else -> return usageError(err, "unknown option $option")
        }
    }
    if (!dryRun) {
        err("wall-e: this version only reads: run it with --dry-run. Nothing was written.")
        return 2
    }
    val apiUrl = (apiOption ?: env["CI_API_V4_URL"])?.takeIf { it.isNotEmpty() }?.removeSuffix("/")
    val project = (projectOption ?: env["CI_PROJECT_ID"])?.takeIf { it.isNotEmpty() }
    val token = env["GITLAB_TRIAGE_TOKEN"]?.takeIf { it.isNotEmpty() }
    if (apiUrl == null || project == null || token == null) {
        val missing = listOfNotNull(
            "--api-url or CI_API_V4_URL".takeIf { apiUrl == null },
            "--project or CI_PROJECT_ID".takeIf { project == null },
            "GITLAB_TRIAGE_TOKEN".takeIf { token == null },
        )
        err("wall-e: missing ${missing.joinToString(", ")}")
        return 2
    }
    out("Mode: dry run, nothing is written.")
    val items = try {
        HttpClient(Curl) { engine { caInfo = caBundle(env) } }.use { GitLabTracker(apiUrl, project, token, it).workItems() }
    } catch (e: TrackerException) {
        err("wall-e: ${e.message}")
        return 2
    }
    for (item in items) {
        out("#${item.number}\t${if (item.state == WorkItemState.OPEN) "open" else "closed"}\t${item.title.replace(CONTROL, " ")}")
    }
    out("${items.size} work item(s) read from $project.")
    return 0
}

private fun usageError(err: (String) -> Unit, message: String): Int {
    err("wall-e: $message")
    USAGE.lines().forEach(err)
    return 2
}

/** The file of SSL_CERT_FILE when it names one, otherwise [DEFAULT_CA_BUNDLE] (skeleton R17). */
fun caBundle(env: Map<String, String>): String =
    env["SSL_CERT_FILE"]?.takeIf { it.isNotEmpty() && isRegularFile(it) } ?: DEFAULT_CA_BUNDLE

@OptIn(ExperimentalForeignApi::class)
private fun isRegularFile(path: String): Boolean = memScoped {
    val status = alloc<stat>()
    stat(path, status.ptr) == 0 && (status.st_mode.toInt() and S_IFMT) == S_IFREG
}
