# HERMES on Linux, Windows and macOS

_Role: all that depends on the system HERMES runs on, in one place: the file that installs it, its update and its removal,
the folders of its profile and of its data, and what it asks of the system. Files covered:
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Os.kt`, `app/build.gradle.kts` (the image and the installer),
`app/icons/`, `.github/workflows/installers.yml`, `tools/try_installer.sh`. Tests: `OsTest.kt`, `tools/test_ci.py`, and
`tools/try_installer.sh`, which installs, starts, updates and removes HERMES on each system._

Status: implemented on 2026-12-27 ([decision 0024](../decisions/0024-linux-windows-and-macos.md)). Ticket: #305.

## 1. Business need

### Problem and goal

Until 1.0.0, HERMES runs on Linux only, from an archive that is extracted in a terminal. Most of the people who could try
it are on Windows or macOS, and do not open a terminal. The goal: there, installing HERMES is downloading one file and
opening it; HERMES then behaves as on Linux, with the folders, the browser, the light or dark setting, the keyring and the
certificates of the system. An installation on Linux goes on without a change: same file, same folders, same names.

### Users and roles

- **Whoever installs HERMES** on their machine, with the rights of an ordinary account.
- **The owner**, who releases.

### Requirements

#### Installing, updating, removing

- **R1.** A release has one file for each system (table below), which holds everything HERMES needs, Java included. The build
  writes the file of the system it runs on: `./gradlew :app:packageInstaller` on Windows and on macOS.
- **R2.** On Windows, opening the file installs HERMES for the person who opens it, without an administrator right, with the
  entry "HERMES" in the Start menu and an icon on the desktop. Opening the file of another version replaces the version
  installed. The page "Installed apps" of the settings of Windows removes it. An update and a removal leave the profile and
  the data as they are.
- **R3.** On macOS, opening the file shows HERMES beside the folder Applications: dragging the one onto the other installs
  it, dragging another version replaces it, and the Trash removes it; the profile and the data stay. The application is
  signed without an identity, and its signature is whole: macOS says that it cannot check HERMES, and lets the person open it
  from its settings, instead of saying that it is damaged, which leaves nothing to click.

#### What HERMES asks of the system

- **R4.** HERMES keeps the profile (`skeleton.md` R10) and the data (`storage.md` R14) in the folders of the table. On every
  system, `XDG_CONFIG_HOME` and `XDG_DATA_HOME`, when they are set, come first, as they do on Linux.
- **R5.** An address that leaves the window, the pages without a window and the file of a failed start (`desktop.md` R8, R2, R6)
  open with what the person has chosen for them, by the command of the table.
- **R6.** The window reads whether the system is light or dark (`desktop.md` R10) by the command of the table.
- **R7.** HERMES keeps its secrets (`skeleton.md` R8, R9, `encryption.md` R10) in the keyring of the session, that of the
  table, under the service "HERMES".
- **R8.** The entry of the applications menu (`desktop.md` R5) is proposed on Linux only: the installation brings it on Windows,
  and the folder Applications is the menu on macOS. The roles file of an image (`desktop.md` R7) is read on Linux only: elsewhere
  the system owns the folder of the application.
- **R9.** On macOS the keys of the window (`desktop.md` R11) use Cmd in the place of Ctrl, and Cmd with `[` and `]` goes back and
  forward: Option with an arrow moves by a word in a field.
- **R10.** A second launch reads where the first one runs (`desktop.md` R3) on the three systems.

#### Checks

- **R11.** On each system, the workflow of the checks runs the tests of the JVM, writes the file of R1, installs it as a person
  does, starts the application installed on its demo, and fails when it does not serve the work items or open its window within
  90 s. It keeps a picture of the window and the file. A token given to the application installed is found by its keyring
  diagnostic. Then it installs a later version over the first, and removes it: the profile and the data must be there after
  both. The release runs the same workflow, and publishes the files that it tried.

### Business rules and data

| | Linux | Windows | macOS |
|---|---|---|---|
| File of the release | `hermes-X.Y.Z-linux-x64.tar.gz` (`build.md` R10) | `hermes-X.Y.Z-windows-x64.msi` | `hermes-X.Y.Z-macos-arm64.dmg` (Apple chip), `hermes-X.Y.Z-macos-x64.dmg` (Intel processor) |
| Machines | x86-64 | Windows 10 or 11, x86-64 | macOS 11 or later |
| Application | where the archive is extracted | `%LOCALAPPDATA%\Programs\HERMES` | `HERMES.app`, in Applications |
| Command | `bin/hermes` | `HERMES.exe` | `HERMES.app/Contents/MacOS/HERMES` |
| Profile | `~/.config/hermes/profile.json` | `%APPDATA%\HERMES\profile.json` | `~/Library/Application Support/HERMES/profile.json` |
| Data | `~/.local/share/hermes` | `%LOCALAPPDATA%\HERMES` | `~/Library/Application Support/HERMES/data` |
| Opens an address or a file | `xdg-open` | `rundll32 url.dll,FileProtocolHandler` | `open` |
| Dark | the portal of the desktop, asked by `gdbus` | `AppsUseLightTheme` at 0, read by `reg query` | `AppleInterfaceStyle` at `Dark`, read by `defaults` |
| Folder of the downloads | `xdg-user-dir DOWNLOAD`, else `~/Downloads` | `Downloads` | `~/Downloads` |
| Keyring | Secret Service or KWallet | Credential Manager, the entries `HERMES\|<account>` | the keychain of the session |
| Entry of the menu | proposed by HERMES (`desktop.md` R5) | the Start menu and the desktop, by the installation | Applications |
