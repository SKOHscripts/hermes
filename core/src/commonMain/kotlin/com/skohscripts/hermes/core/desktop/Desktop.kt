package com.skohscripts.hermes.core.desktop

/** The browsers that open an application window, in the order they are tried (desktop R1). */
val APP_BROWSERS = listOf(
    "google-chrome-stable", "google-chrome", "chromium-browser", "chromium", "brave-browser", "microsoft-edge", "microsoft-edge-stable", "vivaldi-stable", "vivaldi",
)

/** The window class of the application window, the same in the desktop entry so that the desktop pairs them (desktop R1, R12). */
const val WINDOW_CLASS = "HERMES"

/** The browser of the application window among the [installed] commands (desktop R1), or the [forced] one when it is installed and no other (desktop R2). */
fun appBrowser(forced: String?, installed: Collection<String>): String? =
    if (forced != null) forced.takeIf { it in installed } else APP_BROWSERS.firstOrNull { it in installed }

/** The name of the icon in the entries that HERMES wrote until 0.7.0 (desktop R12). */
const val OLD_ICON = "hermes"

// Of the entry format: a backslash of any value is doubled.
private fun String.asValue() = replace("\\", "\\\\")

/**
 * The command of an entry that starts [executable]: between its quotes, the quote, the backtick, the dollar and the
 * backslash are escaped, before the rule of every value, and the percent, which starts a code, is doubled. GNOME looks
 * for the program before it reads the codes, and finds none with a percent in its name: `env` starts it then.
 */
// shortcut: env takes a path that holds "=" for a variable, so a path with both "%" and "=" starts nothing; a script if one is met.
private fun command(executable: String): String {
    val quoted = "\"" + executable.replace(Regex("[\"`$\\\\]")) { "\\" + it.value } + "\""
    return (if ('%' in executable) "env " else "") + quoted.asValue().replace("%", "%%")
}

/** The fields of the desktop entry that starts [executable] and shows the image file [icon] (desktop R12), in their order. */
fun desktopEntryFields(executable: String, icon: String): Map<String, String> = linkedMapOf(
    "Type" to "Application",
    "Name" to "HERMES",
    "Exec" to command(executable),
    "Icon" to icon.asValue(),
    "StartupWMClass" to WINDOW_CLASS,
    "Terminal" to "false",
    "Categories" to "Utility;Development;",
)

/** The desktop entry of [executable] and [icon] as the text of its file (desktop R12). */
fun desktopEntry(executable: String, icon: String): String =
    desktopEntryFields(executable, icon).entries.joinToString("\n", prefix = "[Desktop Entry]\n", postfix = "\n") { "${it.key}=${it.value}" }
