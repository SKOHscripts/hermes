package com.skohscripts.hermes.core.desktop

/** The browsers that open an application window, in the order they are tried (desktop R1). */
val APP_BROWSERS = listOf(
    "google-chrome-stable", "google-chrome", "chromium-browser", "chromium", "brave-browser", "microsoft-edge", "microsoft-edge-stable", "vivaldi-stable", "vivaldi",
)

/** The window class of the application window, the same in the desktop entry so that the desktop pairs them (desktop R1, R5). */
const val WINDOW_CLASS = "HERMES"

/** The browser of the application window among the [installed] commands (desktop R1), or the [forced] one when it is installed and no other (desktop R2). */
fun appBrowser(forced: String?, installed: Collection<String>): String? =
    if (forced != null) forced.takeIf { it in installed } else APP_BROWSERS.firstOrNull { it in installed }

/** The fields of the desktop entry that starts [executable] (desktop R5), in their order. */
fun desktopEntryFields(executable: String): Map<String, String> = linkedMapOf(
    "Type" to "Application",
    "Name" to "HERMES",
    // Between quotes, the entry format escapes the quote, the backtick, the dollar and the backslash.
    "Exec" to "\"" + executable.replace(Regex("[\"`$\\\\]")) { "\\" + it.value } + "\"",
    "Icon" to "hermes",
    "StartupWMClass" to WINDOW_CLASS,
    "Terminal" to "false",
    "Categories" to "Utility;Development;",
)

/** The desktop entry of [executable] as the text of its file (desktop R5). */
fun desktopEntry(executable: String): String =
    desktopEntryFields(executable).entries.joinToString("\n", prefix = "[Desktop Entry]\n", postfix = "\n") { "${it.key}=${it.value}" }
