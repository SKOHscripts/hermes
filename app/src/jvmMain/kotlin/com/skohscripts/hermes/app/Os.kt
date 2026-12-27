package com.skohscripts.hermes.app

import java.io.IOException
import java.nio.file.Path
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit

/** The system HERMES runs on, and all that each does its own way (docs/spec/systems.md); a value, so that the tests read the three on any of them. */
internal enum class Os {
    LINUX, WINDOWS, MACOS;

    companion object {
        /** The system that Java calls [name]. */
        fun of(name: String): Os = if (name.startsWith("Windows")) WINDOWS else if (name.startsWith("Mac")) MACOS else LINUX

        val CURRENT: Os = of(System.getProperty("os.name"))
    }
}

/** The folder "hermes" of the one that [variable] names, when it is set (systems R4). */
private fun xdg(env: Map<String, String>, variable: String): Path? = env[variable]?.takeIf { it.isNotEmpty() }?.let { Path.of(it, "hermes") }

private fun home(env: Map<String, String>): Path = Path.of(env["HOME"] ?: System.getProperty("user.home"))

/** The folder of the profile (systems R4). */
internal fun configDirectory(env: Map<String, String>, os: Os = Os.CURRENT): Path = xdg(env, "XDG_CONFIG_HOME") ?: when (os) {
    Os.LINUX -> home(env).resolve(".config/hermes")
    Os.WINDOWS -> (env["APPDATA"]?.let(Path::of) ?: home(env).resolve("AppData/Roaming")).resolve("HERMES")
    Os.MACOS -> home(env).resolve("Library/Application Support/HERMES")
}

/** The folder of the data (storage R14, systems R4). */
internal fun dataDirectory(env: Map<String, String>, os: Os = Os.CURRENT): Path = xdg(env, "XDG_DATA_HOME") ?: when (os) {
    Os.LINUX -> home(env).resolve(".local/share/hermes")
    Os.WINDOWS -> (env["LOCALAPPDATA"]?.let(Path::of) ?: home(env).resolve("AppData/Local")).resolve("HERMES")
    Os.MACOS -> home(env).resolve("Library/Application Support/HERMES/data")
}

/** Where the roles file is looked for, in this order (desktop R7): outside Linux, the folder of the application is the system's (systems R8). */
internal fun rolesFiles(dataFolder: Path, appPath: Path?, os: Os = Os.CURRENT): List<Path> =
    listOfNotNull(dataFolder, appPath?.parent?.parent?.takeIf { os == Os.LINUX }).map { it.resolve("roles.json") }

/** The command that opens [what], an address or a file, with what the person chose for it (systems R5). */
internal fun Os.opener(what: String): List<String> = when (this) {
    Os.LINUX -> listOf("xdg-open", what)
    // Not `start`, a word of cmd.exe, which reads the & of an address as the end of the command.
    Os.WINDOWS -> listOf("rundll32", "url.dll,FileProtocolHandler", what)
    Os.MACOS -> listOf("open", what)
}

/** Whether the system is dark, by what a command of its own prints (systems R6). */
internal fun Os.dark(said: (List<String>) -> String = ::said): Boolean = when (this) {
    Os.LINUX -> "uint32 1" in said(
        listOf(
            "gdbus", "call", "--session", "--timeout", "2", "--dest", "org.freedesktop.portal.Desktop", "--object-path", "/org/freedesktop/portal/desktop",
            "--method", "org.freedesktop.portal.Settings.Read", "org.freedesktop.appearance", "color-scheme",
        ),
    )
    Os.WINDOWS -> said(listOf("reg", "query", """HKCU\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize""", "/v", "AppsUseLightTheme")).endsWith("0x0")
    Os.MACOS -> said(listOf("defaults", "read", "-g", "AppleInterfaceStyle")) == "Dark"
}

/** The certificates that the system trusts, when it keeps them in a store and not in a file (systems R10); none when it does not answer. */
internal fun Os.certificates(): List<X509Certificate> {
    val type = when (this) {
        Os.LINUX -> return emptyList()
        Os.WINDOWS -> "Windows-ROOT"
        Os.MACOS -> "KeychainStore"
    }
    return runCatching {
        val store = KeyStore.getInstance(type).apply { load(null, null) }
        store.aliases().toList().filter(store::isCertificateEntry).map { store.getCertificate(it) as X509Certificate }
    }.getOrDefault(emptyList())
}

/** What [command] prints; nothing when it is not there, fails, or takes more than three seconds. */
internal fun said(command: List<String>): String = try {
    val process = ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    if (process.waitFor(3, TimeUnit.SECONDS) && process.exitValue() == 0) process.inputReader().readText().trim() else "".also { process.destroy() }
} catch (e: IOException) {
    ""
}
