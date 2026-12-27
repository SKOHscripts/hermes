# HERMES on Linux, Windows and macOS

_Role: all that depends on the system HERMES runs on, in one place: the file that installs it, its update and its removal,
the folders of its profile and of its data, and what it asks of the system. Files covered:
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Os.kt`, `app/build.gradle.kts` (the image and the installer),
`app/icons/`, `.github/workflows/installers.yml`, `.gitattributes`. Tests: `OsTest.kt`, `tools/test_ci.py`,
`tools/test_release.py`, and the runs of `installers.yml`, which installs, starts, updates and removes HERMES._

Status: implemented on 2026-12-27 ([decision 0024](../decisions/0024-linux-windows-and-macos.md)). Ticket: #305.

## 1. Business need

### Problem and goal

Until 1.0.0, HERMES ran on Linux only, from an archive that is extracted in a terminal. Most of the people who could try
it are on Windows or macOS, and do not open a terminal. The goal: there, installing HERMES is downloading one file and
opening it; HERMES then behaves as on Linux, with the folders, the browser, the light or dark setting, the keyring and the
certificates of the system. An installation on Linux goes on without a change: same file, same folders, same names.

### Users and roles

- **Whoever installs HERMES** on their machine, with the rights of an ordinary account.
- **Contributors**, who may have none of these systems at hand: the machines of GitHub try each change there.
- **The owner**, who releases.

### Requirements

#### Installing, updating, removing

- **R1.** A release has one file for each system (table below), which holds everything HERMES needs, Java included. The build
  writes the file of the system it runs on: `./gradlew :app:packageInstaller` on Windows and on macOS, the archive of
  `build.md` R10 on Linux.
- **R2.** On Windows, opening the file installs HERMES for the person who opens it, without a question of HERMES nor an
  administrator right, with the entry "HERMES" in the Start menu and an icon on the desktop. Opening the file of a later
  version replaces the one installed. The page "Installed apps" of the settings of Windows
  removes it. An update and a removal leave the profile and the data as they are.
- **R3.** On macOS, opening the file shows HERMES beside the folder Applications: dragging the one onto the other installs
  it, dragging another version replaces it, and the Trash removes it; the profile and the data stay. The application is
  signed without an identity, and its signature is whole: macOS says that it cannot check HERMES, and lets the person open it
  from its settings, instead of saying that it is damaged, which leaves nothing to press.

#### What HERMES asks of the system

- **R4.** HERMES keeps the profile (`skeleton.md` R10) and the data (`storage.md` R14) in the folders of the table. On every
  system, `XDG_CONFIG_HOME` and `XDG_DATA_HOME`, when they are set, come first, as they do on Linux.
- **R5.** An address that leaves the window, the pages without a window and the file of a failed start (`desktop.md` R8, R2, R6)
  open with what the person has chosen for them, by the command of the table.
- **R6.** The window reads whether the system is light or dark (`desktop.md` R10) by the command of the table.
- **R7.** HERMES keeps its secrets (`skeleton.md` R8, R9, `encryption.md` R10) in the keyring of the session, that of the
  table, under the service "HERMES".
- **R8.** The entry of the applications menu (`desktop.md` R5) is proposed on Linux only: the installation brings it on Windows,
  and the folder Applications is the menu on macOS. The roles file of an image (`desktop.md` R7) is read on Linux only:
  elsewhere the system owns the folder of the application.
- **R9.** On macOS the keys of the window (`desktop.md` R11) use Cmd in the place of Ctrl, and Cmd with `[` and `]` goes back
  and forward: Option with an arrow moves by a word in a field.
- **R10.** On Windows and on macOS, HERMES trusts the authorities that the system trusts, those that a company adds to its
  machines among them, beside those of its Java runtime (`providers.md` R30). The file of `SSL_CERT_FILE`, when it is set,
  takes the place of both, as it does on Linux.
- **R11.** A second launch reads where the first one runs (`desktop.md` R3) on the three systems.

#### Checks

- **R12.** The workflow "HERMES for Windows and macOS" runs, on a machine of each system and processor of the table but Linux,
  the tests of the JVM, writes the file of R1, and uses it as a person does. It fails when:
  - the file does not install, or the signature of the application is not whole on macOS;
  - the application installed, started on its demo, does not serve the work items or open its window within 90 s;
  - its first start writes the profile or the data elsewhere than in the folders of the table, or its keyring does not give a
    token back;
  - on Windows, a later version does not install over it, the removal leaves the application or its entry of the menu, or one
    of the two changes the profile or the data.

  It keeps a picture of the window and the file for 7 days. It runs on each push to `main` that changes more than the
  documents, on the pull requests that change what the file is made of, on demand, and in a release, which publishes the files
  that it tried (`build.md` R10).

### Business rules and data

| | Linux | Windows | macOS |
|---|---|---|---|
| File of the release | `hermes-X.Y.Z-linux-x64.tar.gz` (`build.md` R10) | `hermes-X.Y.Z-windows-x64.msi` | `hermes-X.Y.Z-macos-arm64.dmg` (Apple chip), `hermes-X.Y.Z-macos-x64.dmg` (Intel processor) |
| Machines | x86-64 | Windows 10 or 11, x86-64 | macOS 11 or later |
| Application | where the archive is extracted | `%LOCALAPPDATA%\HERMES-app` | `HERMES.app`, in Applications |
| Command | `bin/hermes` | `HERMES.exe` | `HERMES.app/Contents/MacOS/HERMES` |
| Example profile, notices | `profiles/`, `THIRD-PARTY-NOTICES.txt` | the same, in the folder of the application | the same, in `HERMES.app/Contents/Resources` |
| Entry of the menu | proposed by HERMES (`desktop.md` R5) | the Start menu and the desktop, by the installation | Applications |
| Profile | `~/.config/hermes/profile.json` | `%APPDATA%\HERMES\profile.json` | `~/Library/Application Support/HERMES/profile.json` |
| Data | `~/.local/share/hermes` | `%LOCALAPPDATA%\HERMES` | `~/Library/Application Support/HERMES/data` |
| Keyring | Secret Service or KWallet | Credential Manager, the entries `HERMES\|<account>` | the keychain of the session, "login" |
| Opens an address or a file | `xdg-open` | `rundll32 url.dll,FileProtocolHandler` | `open` |
| Dark | the portal of the desktop, asked by `gdbus` | `AppsUseLightTheme` at 0, read by `reg query` | `AppleInterfaceStyle` at `Dark`, read by `defaults` |
| Folder of the downloads | `xdg-user-dir DOWNLOAD`, else `~/Downloads` | `Downloads` | `~/Downloads` |
| Authorities trusted | `/etc/ssl/certs/ca-certificates.crt`, else those of Java | the store "Root" of Windows, with those of Java | the keychains, with those of Java |
