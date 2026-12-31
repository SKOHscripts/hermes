# Desktop application

_Role: HERMES as an application of the desktop: its window, one instance per data folder, how it quits, its desktop
entry, and what a failed start leaves. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/desktop/Desktop.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Desktop.kt`, `AppWindow.kt`, `WebWindow.kt` and `MenuEntry.kt` beside
it, `app/src/jvmMain/resources/assets/window/`. Tests: `DesktopTest.kt`, `AppWindowTest.kt`, `MenuEntryTest.kt`,
`LaunchTest.kt`, `ConformanceReplayTest.kt`._

Status: implemented on 2026-12-19 (#164), with a window of its own (#303, decision 0023) and the entry of the menu
proposed (#304) since 2026-12-26, the restart from a page (#348) and the demo opened from a page (#344) since 2026-12-27.
The application image and its release are in `build.md`; the command
line, the port and the host rule in `skeleton.md`; the network mode in `exports-and-sharing.md`.
Tickets: #24, #164, #303, #304, #344, #348.

## 1. Business need

### Problem and goal

The application image starts a server and prints an address. Its user opens a browser by hand, finds HERMES among
the tabs, cannot pin it to the desktop, may start it twice on the same data, and stops it with Ctrl+C in a
terminal that must stay open. The goal: HERMES starts from the desktop as an application, in a window of its own,
once, and stops from its window.

### Users and roles

- **The owner of an installation**, who starts HERMES from the desktop.
- **Whoever has "own settings"** quits it, and restarts it to apply what they saved.

### Requirements

#### The window

- **R1.** `hermes` starts (`skeleton.md` R10), then opens the home page in a window of its own, which needs no browser
  (DSK-03, DSK-08). `--no-window` serves the pages and opens nothing, as a service asks (DSK-16); so does a start on
  Linux without a display, where `DISPLAY` and `WAYLAND_DISPLAY` are both empty. The other commands (`token`, `import`,
  `shadow`, `--help`, `--version`, `--check-keyring`) open none. `--window`, the option of 0.7.0, asks for what is the
  default. The window has the title of its page, the icon of HERMES and the window class `HERMES`. On an encrypted
  installation it opens on the unlock page, which leads to the home page (`encryption.md` R2, R3). Its first page
  shown, HERMES prints "The window is open.".
- **R2.** When the window of R1 cannot open, a browser does: the first installed among `google-chrome-stable`,
  `google-chrome`, `chromium-browser`, `chromium`, `brave-browser`, `microsoft-edge`, `microsoft-edge-stable`,
  `vivaldi-stable` and `vivaldi` (DSK-13), started with the address as its application, a profile of its own in the data
  folder (`browser`) and the window class of R1 (DSK-14); without one, or when it does not start, the default browser. The
  variable `HERMES_BROWSER` asks for a browser of the Chromium family instead of the window: a path to an executable file,
  used as it is, or a command of the path; a value that names neither opens the default browser. The variable `HERMES_NO_BROWSER`, when not
  empty, opens nothing (DSK-12).
- **R8.** The window shows the pages of HERMES only. A link to another address, a work item in its tracker for example,
  opens in the default browser when it is an address of the web or of a mail, and nowhere otherwise; the page stays.
- **R9.** A file that a page gives to save (an export, a copy of the learning base) is asked for in the save dialog of the
  system, under the name the page gives it, first in the folder of the downloads; the page stays. Giving up writes nothing.
  A file that cannot be written leaves nothing behind, and a dialog says why. A browser that reads the same HERMES
  downloads its files as before.
- **R10.** The window follows the light or dark setting of the desktop, read when it opens, and is light when the desktop
  gives none. It has the fonts of the theme (`application-theme.md` R1) and its fields in the colours of the theme; a date
  field, which its engine shows as a text, says the format of a day.
- **R11.** Keys of the window: Ctrl with `+`, `-` and `0` for the zoom, F5 or Ctrl+R to load the page again, Alt with the
  left and right arrows to go back and forward.

#### One instance

- **R3.** HERMES runs once per data folder. A second launch on the same data folder starts nothing: it prints
  "HERMES already runs at http://127.0.0.1:<port>/ (data folder <folder>)." and exits 0. Unless it is told not to open
  a window, it brings to the front the window of the instance that runs; one that runs without a window opens in a browser,
  as R2 says. With `--dry-run` it adds that the dry run of that instance is unchanged (`dry-run.md` R3). The demo, which has data of its own, is not counted
  (DSK-02, DSK-09). `hermes import` holds the same lock while it works, and is refused while HERMES runs
  (`cutover-import.md` R5). What it says of the version and the profile is in R14 to R16.
- **R14.** The instance that runs writes in `instance.lock` its port, whether it has a window, its version and the path
  of its profile. Taking the lock empties the file, so that it never says what a former run was. A file of an older
  version, which holds neither version nor profile, is still read.
- **R15.** When the version or the profile of a second launch is not that of the instance that runs, it prints after
  the line of R3: "The one that runs is HERMES <version> with the profile <path>; you asked for HERMES <version> with
  the profile <path>. Quit the one that runs, then start HERMES again." For an older instance, which does not say its
  version, the first part is "The one that runs is an older HERMES, which does not say its version".
- **R16.** A second launch that opens a window says R15 there too, since a start from the menu has no terminal. The
  instance that runs with a window goes back to its home page, which says "You asked for HERMES <version> with the
  profile <path>. This window is still HERMES <version> with the profile <path>: quit it, then start HERMES again."
  until it stops, or until a launch that matches calls it. It says it to the machine itself only, never in a shared
  view (`exports-and-sharing.md` R11). An instance that cannot say it, older or without a window, is left as it is:
  the second launch writes the lines of R15 in `already-running.txt` of the data folder and opens that file.

#### Quitting

- **R4.** Closing the window stops HERMES, as "Quit" does. Started with a window, the navigation shows "Quit" to who has
  "own settings". `POST /quit`, for that right, answers the page "HERMES is stopping: you can close this window.", then
  stops the application, and the window with it. A start that opens nothing (R1, R2) has neither the button nor the address: a
  service is not stopped from a page (DSK-05). While an
  installation waits for its passphrase, or for the choice of its protection, the pages of `encryption.md` show the
  button, and `POST /quit` is answered to the machine itself.

#### Restarting

- **R13.** Started with a window, and not as a demo, HERMES restarts when who has "own settings" presses the button of
  "Settings" (`settings.md` R4) on the machine itself. The page "HERMES is restarting" follows, and comes back to
  "Settings" by itself, in the window as in a browser, with the notice "HERMES restarted: what you saved applies."
  HERMES stops, then starts again in the same process, with the command line it was started with: the same profile, the
  same data folder, the same options. It keeps its port and its window, and opens no other browser. The passphrase of an
  encrypted installation is asked again first (`encryption.md` R1).
  The page of the labels has the same button after a save, and HERMES then comes back to "Settings"
  (`label-words.md` R8). So has each other page while what was saved waits, in one line at its top (`settings.md` R4).

  Nothing that writes is cut. HERMES does not restart while a synchronisation is not over ("HERMES did not restart: a
  synchronisation is not over. Try again once it ends."), nor while it does what another page asked ("HERMES did not
  restart: it is still doing what another page asked. Try again in a moment."): "Settings" says so, as a failure. Once
  the restart is accepted, a request that may write does nothing and is answered 503, "HERMES is restarting, and nothing
  was done. Go back and try again in a moment." A page that only reads is cut. So is what HERMES reads by itself
  (`storage.md` R28, R30), which it reads again once it is back, or from the next page when the restart was refused.

#### The demo opened from a page

- **R18.** Started with a window of its own from an application image, and not as a demo, HERMES opens the demo
  (`skeleton.md` R14) when who has "own settings" presses "Try HERMES on an invented project" on the machine itself
  (`POST /demo`). The answer is the page it was pressed on, which says "The demo is starting: its window opens in a
  moment.", "The demo is already open: it is in its own window." or, when the launcher could not be started, "The demo
  did not start." without anything else. There is neither button nor address without a window of its own (`--no-window`,
  a service, an image that runs without display, `HERMES_BROWSER`), outside an application image, nor in a demo: the
  demo is then `hermes --demo`. A view shared by a link and another machine have no button, and are refused.
- **R19.** The demo so opened is a second program, the launcher of the image with `--demo` alone: it takes the first
  free port (`skeleton.md` R10) and stops when its window closes (R4). One is open at a time for a HERMES, a restart of
  it included (R13). It stays when the first stops. Every demo, this one or one started from a terminal, keeps its
  store, its learning base, what its window writes and the profile of a browser in one temporary folder of its own, deleted when it stops:
  it takes no lock (R3), reads no setting and no profile file, asks nothing of the keyring and offers no entry of the
  menu (R5), so the first installation is as it was. A demo that fails to start writes its trace (R6) outside the data
  folder too.
- **R20.** The button of R18 stands on the page "Features", beside its title, and on the home page under what fills the
  pages (`feature-guide.md` R8), while HERMES has no token or has never read its project, and nowhere else.

#### The entry of the applications menu

- **R5.** HERMES has an entry in the applications menu when its user asks for it (DSK-15). Started with a window from an
  application image, and not as a demo, on Linux, it looks at what the menu opens and gives to who has "own settings", on
  the machine itself:
  - on the home page, a banner: without an entry, "Add HERMES to the applications menu, with its icon?" and the button
    "Add"; when the entry opens another copy, a version extracted elsewhere for example, "The applications menu opens
    another copy of HERMES. Make it open this one?" and the button "Update"; with either, "No thanks", after which the
    banner does not come back; the card of the guided tour stands under it, and does not wait for its answer,
    while no tip shows beside it (`feature-guide.md` R15);
  - on the settings page, under "Applications menu", which of the three states applies, and the buttons "Add" or "Update"
    when the menu does not open this copy, and "Remove" when it opens one.

  Each button says what it did, or why it could not. Removing counts as "No thanks"; adding and updating take the refusal
  back, so that the next copy is proposed.
- **R12.** On Linux the entry is the file `applications/hermes.desktop` of the user's data home (`$XDG_DATA_HOME`,
  `~/.local/share` by default), executable: the type "Application", the name "HERMES", the launcher that started this copy
  as command, the icon that the image holds, `lib/hermes.png`, the window class of R1, no terminal, and the categories
  "Utility" and "Development". The entry starts a copy whose path holds spaces or the characters that the format reserves. The entry opens this copy when its
  command starts with that launcher, options after it included. A file of that name without the window class of HERMES is
  another application's: HERMES neither counts it, nor replaces it, nor removes it. Replacing or removing an entry written
  by HERMES 0.7.0 or before also deletes its icon, `icons/hicolor/scalable/apps/hermes.svg`.

#### A start that fails

- **R6.** A start with a window that is refused writes the lines of the error output in `start-failure.txt` of the data
  folder, and opens the file when no terminal shows them. A failure that HERMES did not foresee writes its trace in the
  same file, with or without window, says where on the error output, opens the file in the same case, and exits 1
  (DSK-11).

#### The roles file of an image

- **R7.** The roles file of `roles-permissions.md` R16 is read from the data folder, or else from the folder of
  the application image, `roles.json` next to `bin`: an image handed with its roles asks for a sign-in from its
  first start (CFG-21, DSK-22).

### Business rules and data

- **An installed browser** is an executable file of that name in a folder of `PATH`.
- **The lock of an instance** is the file `instance.lock` of the data folder, locked by the application while it
  runs, which holds its port, followed by ` window` when it has a window of its own; then, a line each, its version
  and the path of its profile (R14).
- **A request of the window** carries in its `User-Agent` a mark drawn at each start: what the window alone receives (R9,
  R10) is given to no other browser.

### Errors and edge cases

- **The application was killed**: the system frees its lock; the next launch starts.
- **A second launch while the first has not written its port yet**: it waits one second for it, then says
  "HERMES already runs (data folder <folder>)." without address.
- **A desktop on Wayland** shows the window through XWayland, which knows the window class. Without XWayland the window
  cannot open: R2.
- **HERMES is closed while it writes to the tracker**: it stops as with "Quit", cuts what runs, and waits for its end, 5
  seconds at most. What was written stays, the rest is not.
- **HERMES cannot start again**, a restart being a start (R13): R6 applies, and HERMES ends with its window.
- **The window is closed while HERMES restarts**: HERMES stops.
- **Another launch takes the data folder while HERMES restarts**: this one ends, as a second launch does (R3).
- **Another program takes the port while HERMES restarts**: without `--port`, HERMES takes the next free one, where its
  window follows; without a window of its own, it opens a browser there. With `--port`, it cannot start again.
- **A browser asks for its page before HERMES is back**: it shows its own error, and the page is to be loaded again, as
  "HERMES is restarting" says. The window has no such wait: HERMES loads its page once it is back.
- **Another version of HERMES was extracted beside this one**: a restart goes on with the version that runs. "Quit",
  then the other copy, starts the other.
- **A second launch may not take the focus**: a desktop may announce that HERMES is ready instead of bringing its window
  to the front.
- **The Python version writes the same file at each start of its window**: the menu then opens that version, which HERMES
  sees as another copy, and proposes to update.
- **The copy that the entry opens was deleted**: the entry stays in the menu and opens nothing, until another copy is
  started, which proposes to update it.
- **A demo whose window cannot open** shows in a browser (R2), which does not stop it: "Quit" does.
- **A demo that was killed** leaves its temporary folder, which the system clears with its other temporary files.
- **The demo beside HERMES** opens in the language of its profile, English, whatever the language of the first (`demo.md` R20).

### Non-functional requirements

- **Security.** `POST /quit` and `POST /restart` are refused from another site (`work-queues.md` R34) and ask for a
  right; a restart is refused from another machine (R13); the window keeps the session cookie apart from the user's own
  browser, in memory. It loads no page of another site (R8). No token, key or passphrase goes from a run to the one that
  follows a restart.
- **Nothing outside the data folder**: what the engine of the window writes goes to its folder `window`.
- Opening the window never delays or fails a start.

### Success criteria

- R1, R2: the starts that open a window and those that do not (`DesktopTest.kt::asksForTheWindow`); the window of the packaged
  application shows a page of the demo on a virtual screen, in CI (`build.md` R8).
- R1, R2: the window first, then the browser chosen for each case of the fixture, a forced path, the command of the browser,
  the default browser when none starts, nothing opened on demand (`DesktopTest.kt::opensTheWindow`, and the replay of the
  fixture `desktop/appBrowser` by `ConformanceReplayTest.kt`).
- R3: a second launch on the same data folder, with and without window, beside an instance that has one or not; the lock
  freed at stop (`LaunchTest.kt::runsOncePerDataFolder`).
- R14: the version and the profile written beside the port, the file emptied at the lock, and the file of an older
  version read (`LaunchTest.kt::saysWhichVersionAndWhichProfileRun`, `LaunchTest.kt::runsOncePerDataFolder`).
- R15, R16: a second launch with another profile, beside an instance that shows it and beside an older one: the lines,
  the file opened, the call of the window (`LaunchTest.kt::saysWhichVersionAndWhichProfileRun`); the call that carries
  what was asked (`DesktopTest.kt::callsTheWindowWithWhatWasAsked`); the sentence of the home page, for the machine
  alone (`HomePageTest.kt::saysWhichOtherHermesWasAsked`).
- R4: the button, the page, the application stopped by it and by closing the window; neither button nor address without
  window; the right asked (`LaunchTest.kt::quitsFromTheWindow`).
- R13: the restart asked on the page: the same port, though a start would take another, the same options and the same
  window, back on "Settings" with what was saved in use; no file of the data folder left open; closing the window
  afterwards, which stops HERMES; another site refused; neither button nor address without window
  (`LaunchTest.kt::restartsFromThePage`). What it refuses, and what it stops once it is accepted
  (`DesktopTest.kt::cutsNothingThatWrites`), during a synchronisation too
  (`SyncPageTest.kt::doesNotRestartDuringASynchronisation`), and while HERMES reads by itself
  (`AutoRefreshTest.kt::makesWayForARestart`). No browser opened again (`DesktopTest.kt::opensTheWindow`).
- R18, R20: the button and its notices, on "Features" and on a home page that nothing fills yet; no button nor address
  without window, outside an image, in a demo, for a view shared by a link or a role without "own settings"; another
  site refused; the launcher started with `--demo` alone, once while it runs (`LaunchTest.kt::opensTheDemo`).
- R19: the window of a demo writes outside the data folder, where nothing is created, and its folder is gone once it
  stops (`LaunchTest.kt::keepsADemoOutOfTheData`); the demo started
  without the mark of the launcher that runs (`LaunchTest.kt::startsTheDemoWithoutTheMarkOfTheLauncher`). By hand, on a virtual screen: the two windows, and the demo gone
  with its own.
- By hand, on a virtual screen: the window that comes back by itself, and one closed during a restart (R13). By hand
  too, in the network mode: neither button nor restart from another machine.
- R8: the addresses that stay in the window, those that go to the browser, and those that go nowhere
  (`AppWindowTest.kt::sendsOtherAddressesToTheBrowser`).
- R9: each kind of file saved whole under its name, the page kept, a browser that downloads as before
  (`AppWindowTest.kt::savesTheFilesOfAPage`).
- R10: the stylesheets of the window, light and dark, and those of a browser unchanged
  (`AppWindowTest.kt::givesTheWindowItsStyle`).
- R11: what each key does, on a French keyboard too (`AppWindowTest.kt::readsTheKeys`).
- By hand, on a virtual screen, as they need a toolkit: the save dialog of R9, given up and accepted; the window brought
  back by a second launch (R3); the look of the pages, light and dark (R10).
- R5: the banner and the part of the settings page in each state, what each button does and says, the refusal kept, the
  right asked, another site refused (`MenuEntryTest.kt::proposesTheEntryOfTheMenu`); nothing written by a start, nothing
  proposed by a demo, without window or outside an image (`LaunchTest.kt::proposesTheMenuEntryOfAnImage`).
- R12: the entry written, updated and removed, that of 0.7.0 with its icon, a path of reserved characters, the entry of
  another application left as it is (`MenuEntryTest.kt::writesTheEntryOfTheMenu`, and the replay of the fixture
  `desktop/desktopEntry` by `ConformanceReplayTest.kt`).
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
- **Installers, Windows and macOS**: #305. An installer brings its own entry; until then every image is a portable copy.
- **An icon on the desktop itself**: each Linux desktop has its own way; the entry can be pinned to the dock.
- **Searching in the page, and printing it**: the engine of the window has neither; the exports are there to be printed,
  and a browser can open the address that HERMES prints.
- **Remembering the size of the window**: it opens at 1280 × 900, or at the size of a smaller screen.

## 2. Technical solution

### Design

- `core`, package `desktop`, `Desktop.kt`: `APP_BROWSERS` and `appBrowser`, the choice of R1 and R2;
  `desktopEntryFields` and `desktopEntry`, the text of the entry of R12.
- `app`, `Desktop.kt`: `Machine`, what a launch asks of the machine (the launcher of the image, its window, starting a
  program), replaced in tests; `withWindow`, the starts of R1; `openWindow`; `InstanceLock`; `startFailure`. `Main.kt` takes the lock before the store, and waits for the quit; `quitRoute` of `Desktop.kt` is R4.
  `Restart` says whether HERMES may restart, and `restartRoutes` serves its page and its address (R13).
- `app`, `Main.kt`: `hermes` launches the command line, waits for its `Ending`, stops it, and launches it again for a
  restart. `Launch.Running.stop` frees all that the next launch takes: the port, the files of the data folder, the
  connections to the trackers, and the lock last. Only `Machine`, which holds the window, and the port go from one
  launch to the next.
- `app`, `MenuEntry.kt`: `MenuEntry`, what a system does its own way: the state, creating, removing; `LinuxEntry`, the one
  there is, given by `menuEntry`; `MenuOffer`, the refusal, kept in the store as the setting `menuEntryRefused` of the
  application; the banner, the part of the settings page and the route, which know no system.
- `app`, `AppWindow.kt`: `AppWindow`, what the rest of HERMES knows of the window, and what the server does for it: R9 is
  a step of the answers, which gives the body of an attachment to the window and answers 204, so that the page stays,
  whatever the method of the request; R10 is `tokens.css` with its dark values taken out of their condition, and `app.css`
  followed by `window/window.css`.
- `app`, `WebWindow.kt`: the window itself, with JavaFX (decision 0023), the only file that names it.

### Data model and migrations

Files of the data folder: `instance.lock`, `activate` (written by a second launch, R3), `window/` (what the engine of the
window keeps), `browser/` (the profile of the browser of R2), `start-failure.txt`.

### Interfaces

| Interface | Detail |
|---|---|
| `hermes` | Starts and opens the window (R1). |
| `hermes --no-window` | Starts and opens nothing (R1). |
| `HERMES_BROWSER`, `HERMES_NO_BROWSER` | R2. |
| `POST /quit` | Stops the application started with a window (R4). |
| `POST /restart` | Restarts the application started with a window (R13): 303 to `/restart`, or to `/settings`, which says why not. |
| `GET /restart` | The page that waits for the restart; 303 to `/settings` when HERMES is not restarting, so once it is back (R13). |
| `POST /settings/menu-entry` | Fields `do` (`create`, `remove` or `refuse`; 400 otherwise) and `from`, the page to come back to, `/` or `/settings` (R5). |

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1, R2 | `core/.../desktop/Desktop.kt`, `app/.../Desktop.kt`, `WebWindow.kt` | `DesktopTest.kt`, `ConformanceReplayTest.kt` |
| R8, R9, R10, R11 | `app/.../AppWindow.kt`, `WebWindow.kt` | `AppWindowTest.kt` |
| R3, R4, R7 | `app/.../Desktop.kt`, `Main.kt` | `LaunchTest.kt` |
| R14, R15, R16 | `app/.../Desktop.kt` (`InstanceLock`, `Instance`, `callWindow`, `answerCalls`), `Main.kt`, `HomePage.kt` | `LaunchTest.kt`, `DesktopTest.kt`, `HomePageTest.kt` |
| R13 | `app/.../Desktop.kt`, `Main.kt`, `WebWindow.kt`, `Network.kt` (`Outbound.close`), `AutoRefresh.kt` (`cut`) | `LaunchTest.kt`, `DesktopTest.kt`, `SyncPageTest.kt`, `AutoRefreshTest.kt` |
| R5, R12 | `core/.../desktop/Desktop.kt`, `app/.../MenuEntry.kt`, `HomePage.kt`, `SettingsPage.kt` | `MenuEntryTest.kt`, `LaunchTest.kt`, `ConformanceReplayTest.kt` |
| R6 | `app/.../Desktop.kt`, `Main.kt` | `DesktopTest.kt` |
| R18 to R20 | `app/.../Desktop.kt`, `Main.kt`, `HomePage.kt`, `FeaturesPage.kt`, `Features.kt`, `RoleGate.kt` | `LaunchTest.kt` |

### Decisions and pitfalls

- **Who says which version runs** (2026-12-27, #352): the second launch is the newer one, and the instance that runs
  may be too old to say anything. So it prints the lines, and writes a file that it opens when the window of the first
  cannot say them, as R6 does for a start that fails. The home page keeps the sentence while it runs, as long as it is
  true; a locked installation shows it once unlocked. Set aside: a notice taken once, which a page of a shared view
  could take; asking the network whether a newer version exists (decision 0014).
- **A call that differs sends the window home** (2026-12-27, #352): what was typed in a form and not saved is lost.
  Accepted: the window would otherwise come back without saying why.
- **The lock file is emptied when it is taken** (2026-12-27, #352): a launch read the port and the version of a former
  run while the new one was starting, or while `hermes import` held the lock.

- **The window is the default, and one launcher** (2026-12-26, #303): from 2026-12-19, `hermes` served and
  `hermes-desktop` opened the window. The owner started the first, saw nothing, and had no button to quit. Who starts a
  program from a desktop expects a window; who writes a service writes its options.
- **A window of its own rather than a browser found on the machine** (2026-12-26, decision 0023).
- **The demo of the pages is a second program** (2026-12-27, #344): a restart (R13) starts again in the same
  process, which has one window and one language of the pages; the demo needs its own of each. No button without a
  window of its own, where nobody would see the demo, nor outside an image, which has no launcher to start.
- **The launcher of an image marks its own process** with `_JPACKAGE_LAUNCHER` (2026-12-27, #344): a launcher started
  with the mark takes `--demo` for an option of Java and ends at once. The demo is started without it.
- **The server saves the files of the window** (2026-12-26): the engine drops an answer that it cannot show, without its
  body, and asking for it again would not work for a form. Rejected: a download from the window with a copy of its cookies.
- **A restart in the same process** (2026-12-27, #348). What started HERMES goes on: the launcher with its options and
  its working folder, the terminal and its Ctrl+C, the service that watches the program, and the window, which stays on
  the screen. It is the same on every system, so that Windows and macOS (#305) need nothing more. The price is that a
  launch must give back all that it takes. Over 80 restarts in a row of the image with its window, twice, one took 0.35
  s, and 0.6 s at most; the files, the connections, the threads and the heap after a collection stayed the same. The
  memory of the process ended 24 MB lower the first time and 104 MB higher the second. Rejected: starting the launcher
  of the image again, then leaving. The new process would wait for the lock and the port of the former, would escape the
  terminal or the service, and would need its own way on each system and outside an image, where there is no launcher.
- **A person asks for the restart** (2026-12-27, #348). Rejected: restarting by itself after a save, which would ask for
  the passphrase again and cut the pages that other people read in the network mode (`exports-and-sharing.md` R13).
- **Only the machine itself restarts HERMES** (2026-12-27, #348), as for the entry of the menu (R5): an encrypted
  installation then waits for its passphrase, which is typed there and nowhere else (`encryption.md` R4). From another
  machine, the button would lock out everybody, whoever pressed it included.
- **A restart is refused, not put off** (2026-12-27, #348): a synchronisation can last minutes, and HERMES would then
  stop at a moment that nobody chose. What HERMES reads by itself does not refuse it: a first reading can last minutes
  too, at the very moment when somebody restarts HERMES for what they have just saved, and it writes nothing in the
  tracker.
- **A browser has its page before HERMES stops** (2026-12-27, #348): the restart begins when `GET /restart` is asked
  for, or 5 seconds after it was accepted, for a browser that does not follow the redirection. The page asks for itself
  again after 3 seconds, and a restart takes less.
- **The mark in the `User-Agent`**: the window sends it by itself with every request, the stylesheets included. It is no
  protection: it only keeps a browser on the same machine from having its downloads taken by the dialog.
- **The fonts of the window are files of their own**, in `assets/window/`: the engine reads no WOFF2 and no variable font.
  They are the fonts of the `wip` pin, cut to four weights and written as TrueType: `fonttools varLib.instancer
  Inter-Variable.woff2 wght=<weight>`, then `pyftsubset` with the features `kern`, `liga`, `calt`, `ccmp`, `locl`,
  `mark`, `mkmk`, `tnum` and `case`. To write again when the pin changes them.
- **A file in the data folder to call the window** (2026-12-26), as Kairos does, not a route: it asks for no right, and
  works on a locked installation.
- **A lock of the system, not a probe**: the reference wrote its port and its process in a file and asked the
  port whether HERMES answered; a file locked by the process cannot be left behind by a crash. The file is never
  deleted: deleting a lock file lets two launches each lock one of its two lives.
- **The entry is proposed, no longer written at each start** (2026-12-26, #304, the owner's request: as Kairos does, its
  `raccourci-portable.md`). Writing at each start repaired an image that moved, as the reference does (DSK-15), but it
  gave the menu to whichever copy started last, a build under test included, and to people who had not asked.
- **What the entry says, not a file of state**: Kairos notes what it created. The window class says that HERMES wrote the
  entry, and its command which copy it opens: the entries of the versions before this one are recognised too.
- **The icon is a file of the image**, by its path, as in Kairos: a name of icon needs a copy in the icon theme, which a
  desktop may read at the next session only. It goes with the copy, as the command does.
- **The name of the entry is "HERMES"**, without the accent of the reference's: the name of the rewrite
  everywhere. The replay of `desktop/desktopEntry` compares the fields other than the name and the icon.
- **A failed start opens a text file**, not a dialog: no toolkit to start, and the file is the one R6 writes.
- **No delay before the window** (DSK-08): the server listens when the launch returns.
- **Pitfall**: a client of Ktor made from another one with `config`, as each connector makes its own, keeps the engine
  of the first open after its `close`. `Outbound.close` ends the engine itself; without it each restart left a selector
  and its sockets behind (R13). Each start has an `Outbound` of its own, a demo
  too (2026-12-31, #490): one that they shared was closed by the first that stopped.
- **Pitfall**: the engine takes the name of the window class from an internal class of JavaFX,
  `com.sun.glass.ui.Application`; the check of the image in CI reads the class of the window.
- **Pitfall**: GNOME looks for the program of an entry before it reads the codes of its command, so it finds none when the
  path holds a percent, `hermes%200.8` for example, although the format writes it `%%`. The command of such a path starts
  with `env` (seen with GLib 2.90, 2026-12-26).
- **Pitfall**: a browser of the family already running under the same profile takes the new window in its
  process; the profile of its own in the data folder avoids it.

### Open questions

None.
