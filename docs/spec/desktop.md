# Desktop application

_Role: HERMES as an application of the desktop: the launcher that opens it in a window of its own, one instance
per data folder, the button that quits it, its desktop entry, and what a failed start leaves. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/desktop/Desktop.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Desktop.kt`. Tests: `DesktopTest.kt`, `LaunchTest.kt`,
`ConformanceReplayTest.kt`._

Status: implemented on 2026-12-19 (#164). The application image and its release are in `build.md`; the command
line, the port and the host rule in `skeleton.md`; the network mode in `exports-and-sharing.md`.
Tickets: #24, #164.

## 1. Business need

### Problem and goal

The application image starts a server and prints an address. Its user opens a browser by hand, finds HERMES among
the tabs, cannot pin it to the desktop, may start it twice on the same data, and stops it with Ctrl+C in a
terminal that must stay open. The goal: HERMES starts from the desktop as an application, in a window of its own,
once, and stops from its window.

### Users and roles

- **The owner of an installation**, who starts HERMES from the desktop.
- **Whoever has "own settings"** quits it.

### Requirements

#### The window

- **R1.** `hermes --window` starts as `hermes` does (`skeleton.md` R10), then opens the home page in an
  application window: the first installed browser among `google-chrome-stable`, `google-chrome`,
  `chromium-browser`, `chromium`, `brave-browser`, `microsoft-edge`, `microsoft-edge-stable`, `vivaldi-stable`
  and `vivaldi`, started with the address as its application, a profile of its own in the data folder
  (`browser`) and the window class `HERMES`. Without such a browser, or when it does not start, the default
  browser opens the address. The image has a second launcher, `bin/hermes-desktop`, which is `hermes --window`
  with the options it is given (DSK-03, DSK-08, DSK-13, DSK-14, DSK-16). On an encrypted installation the window
  opens on the unlock page, which leads to the home page (`encryption.md` R2, R3).
- **R2.** The variable `HERMES_BROWSER` names the browser of R1: a path to an executable file, used as it is, or
  a command of the path; a value that names neither gives no application window, and the default browser opens.
  The variable `HERMES_NO_BROWSER`, when not empty, opens nothing (DSK-12).

#### One instance

- **R3.** HERMES runs once per data folder. A second launch on the same data folder starts nothing: it prints
  "HERMES already runs at http://127.0.0.1:<port>/ (data folder <folder>)." and exits 0; with `--window` it
  opens the window of R1 on the instance that runs, and with `--dry-run` it adds that the dry run of that instance is
  unchanged (`dry-run.md` R3). The demo, which has data of its own, is not counted
  (DSK-02, DSK-09). `hermes import` holds the same lock while it works, and is refused while HERMES runs
  (`cutover-import.md` R5).

#### Quitting

- **R4.** Started with `--window`, the navigation shows "Quit" to who has "own settings". `POST /quit`, for that
  right, answers the page "HERMES is stopping: you can close this window.", then stops the application. Without
  `--window` the button and the address do not exist: a service is not stopped from a page (DSK-05). While an
  installation waits for its passphrase, or for the choice of its protection, the pages of `encryption.md` show the
  button, and `POST /quit` is answered to the machine itself.

#### The desktop entry

- **R5.** At each start with `--window` from an application image, HERMES writes the desktop entry
  `applications/hermes.desktop` of the user's data home (`$XDG_DATA_HOME`, `~/.local/share` by default), and its
  icon `icons/hicolor/scalable/apps/hermes.svg`: the type "Application", the name "HERMES", the launcher that
  started it as command, between quotes, the icon "hermes", the window class of R1, no terminal, and the
  categories "Utility" and "Development". The entry follows an image that moved; a failure to write it stops
  nothing (DSK-15).

#### A start that fails

- **R6.** With `--window`, where nobody reads the error output, a start that is refused writes the lines of the
  error output in `start-failure.txt` of the data folder, and opens the file. A failure that HERMES did not
  foresee writes its trace in the same file, with or without window, says where on the error output, opens the
  file with a window, and exits 1 (DSK-11).

#### The roles file of an image

- **R7.** The roles file of `roles-permissions.md` R16 is read from the data folder, or else from the folder of
  the application image, `roles.json` next to `bin`: an image handed with its roles asks for a sign-in from its
  first start (CFG-21, DSK-22).

### Business rules and data

- **An installed browser** is an executable file of that name in a folder of `PATH`.
- **The lock of an instance** is the file `instance.lock` of the data folder, locked by the application while it
  runs, which holds its port.

### Errors and edge cases

- **The application was killed**: the system frees its lock; the next launch starts.
- **A second launch while the first has not written its port yet**: it waits one second for it, then says
  "HERMES already runs (data folder <folder>)." without address.
- **A desktop on Wayland** may group the window with the browser's: the window class is an X11 notion.
- **`--window` on a machine without display**: no browser starts, and the application serves as without it.

### Non-functional requirements

- **Security.** `POST /quit` is refused from another site (`work-queues.md` R34) and asks for a right; the profile
  of the window keeps the session cookie apart from the user's own browser.
- Opening the window never delays or fails a start.

### Success criteria

- R1, R2: the browser chosen for each case of the fixture, a forced path, the command of the window, the default
  browser when none starts, nothing opened on demand (`DesktopTest.kt::opensTheWindow`, and the replay of the
  fixture `desktop/appBrowser` by `ConformanceReplayTest.kt`).
- R3: a second launch on the same data folder, with and without window; the lock freed at stop
  (`LaunchTest.kt::runsOncePerDataFolder`).
- R4: the button, the page, the application stopped; neither button nor address without window; the right asked
  (`LaunchTest.kt::quitsFromTheWindow`).
- R5: the entry and the icon written, rewritten for another launcher, nothing written outside an image
  (`DesktopTest.kt::writesTheDesktopEntry`, and the replay of the fixture `desktop/desktopEntry` by
  `ConformanceReplayTest.kt`).
- R6: the file of a refused start and of an unforeseen failure, opened with a window
  (`DesktopTest.kt::keepsWhyAStartFailed`).
- R7: the roles of the image taken when the data folder has none, and those of the data folder first
  (`LaunchTest.kt::takesTheRolesOfTheImage`).

### Out of scope

- **The environment cleaned for the programs HERMES starts** (DSK-04): a need of the reference's packager, which
  changed the library path of its process; the launcher of the image does not.
- **A service installed by a command** (DSK-06, DSK-17, DSK-18): the user page gives the unit to copy; the
  network mode is `exports-and-sharing.md` R13.
- **No free port** (DSK-10): `skeleton.md` R10 refuses to start and says so, where the reference started on a
  taken port and failed.
- **The release, its smoke test, the content of the image and the developer launch** (DSK-01, DSK-19, DSK-20,
  DSK-21, DSK-23): `build.md`.
- **Installers, Windows and macOS**: `build.md` § Out of scope (decision 0003).

## 2. Technical solution

### Design

- `core`, package `desktop`, `Desktop.kt`: `APP_BROWSERS` and `appBrowser`, the choice of R1 and R2;
  `desktopEntryFields` and `desktopEntry`, the entry of R5.
- `app`, `Desktop.kt`: `Machine`, what a launch asks of the machine (the launcher of the image, starting a
  program), replaced in tests; `openWindow`; `InstanceLock`; `installDesktopEntry`; `startFailure`. `Main.kt`
  reads `--window`, takes the lock before the store, and waits for the quit; `quitRoute` of `Desktop.kt` is
  R4. The image gains its second launcher in `app/build.gradle.kts` (`build.md` R6).

### Data model and migrations

Files of the data folder: `instance.lock`, `browser/` (the profile of the window), `start-failure.txt`.

### Interfaces

| Interface | Detail |
|---|---|
| `hermes --window`, `bin/hermes-desktop` | Starts and opens the window (R1). |
| `HERMES_BROWSER`, `HERMES_NO_BROWSER` | R2. |
| `POST /quit` | Stops the application started with a window (R4). |

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1, R2 | `core/.../desktop/Desktop.kt`, `app/.../Desktop.kt` | `DesktopTest.kt`, `ConformanceReplayTest.kt` |
| R3, R4, R7 | `app/.../Desktop.kt`, `Main.kt` | `LaunchTest.kt` |
| R5 | `core/.../desktop/Desktop.kt`, `app/.../Desktop.kt` | `DesktopTest.kt`, `ConformanceReplayTest.kt` |
| R6 | `app/.../Desktop.kt`, `Main.kt` | `DesktopTest.kt` |

### Decisions and pitfalls

- **A launcher of its own for the window**, not a guess: the reference opened a window whenever it ran packaged;
  here the same image is run by the smoke test of the release and as a service, which must open nothing. The
  option says it, and the second launcher carries the option, so the desktop entry starts a plain command.
- **A lock of the system, not a probe**: the reference wrote its port and its process in a file and asked the
  port whether HERMES answered; a file locked by the process cannot be left behind by a crash. The file is never
  deleted: deleting a lock file lets two launches each lock one of its two lives.
- **The name of the entry is "HERMES"**, without the accent of the reference's: the name of the rewrite
  everywhere. The replay of `desktop/desktopEntry` compares the other fields.
- **A failed start opens a text file**, not a dialog: no toolkit to start, and the file is the one R6 writes.
- **The second launcher sets the system property `hermes.window`**, which `main` reads as `--window` (but for
  `hermes token set`, `hermes import` and `hermes shadow`): the default arguments of a jpackage launcher are dropped as soon as the command line gives
  one, so `hermes-desktop --demo` would open no window.
- **No delay before the window** (DSK-08): the server listens when the launch returns.
- **Pitfall**: a browser of the family already running under the same profile takes the new window in its
  process; the profile of its own in the data folder avoids it.

### Open questions

None.
