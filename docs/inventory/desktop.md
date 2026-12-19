# Desktop application and running modes (DSK)

Prefix: DSK. Issue: #24. Spec to write: `desktop.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| DSK-01 | Single-file Linux executable built in CI on a version tag (or by manual trigger, which builds without publishing) | `packaging/hermes.spec`, `../.github/workflows/release.yml` (at the root of the private repository) | rare |
| DSK-02 | Free port in 8000–8019, loopback only; launching it again while it runs reopens the window on the running instance | `app/launcher.py::_pick_port`, `main` | daily |
| DSK-03 | Application window through a Chromium-family browser in app mode, with its own icon, falling back to the default browser; installs a `.desktop` entry so it can be pinned | `app/desktop_browser.py`, `app/launcher.py::_open_browser` | daily |
| DSK-04 | Environment cleaned for subprocesses launched from the frozen executable | `app/subprocess_env.py` | daily |
| DSK-05 | "Quit" button in the top bar that shuts the server down; shown only in the packaged executable, and the route answers 403 elsewhere (so a shared service cannot be stopped by a reader); needs the own-settings capability; the server stops through an interrupt signal so the instance lock is cleaned, and the page says it is stopping | `app/routes_settings.py::shutdown`, `templates/base.html` | daily |
| DSK-06 | Service mode: systemd user unit with automatic start | `deploy/hermes.service`, `../makefile::hermes-service`, `docs/demarrage-automatique.md` | rare |
| DSK-07 | Network sharing mode: listen on every interface for read-only share links | README, `docs/partage-lecture-seule.md`, `deploy/hermes.service` | never |
| DSK-08 | Launch sequence: pick the port, write the instance lock, open the window about 1.2 seconds later, then serve without auto-reload; the standard streams are replaced by null streams when the executable has no console | `app/launcher.py::main`, `_open_browser_later`, `_ensure_std_streams` | daily |
| DSK-09 | Instance lock: a file in the data directory holds the port and process ID; a running instance is recognised by probing the icon route on that port (0.5 second timeout), not by process ID; a stale lock is overwritten; the lock is removed on a clean stop | `app/launcher.py::_read_lock_port`, `_instance_already_running`, `_write_lock`, `_clear_lock` | daily |
| DSK-10 | When none of the 20 ports from 8000 is free the first port is used anyway and the server fails to start with a clear error | `app/launcher.py::_pick_port` | rare |
| DSK-11 | A startup failure writes its trace to a fixed-name crash file in the data directory, logs where, and re-raises | `app/launcher.py::main` | rare |
| DSK-12 | Environment switches: one disables opening any browser (automated launches); one forces a browser by path or command name (an unusable value gives no window and falls back to the default browser) | `app/launcher.py::_open_browser`, `app/desktop_browser.py::find_app_capable_browser` | rare |
| DSK-13 | Browser detection on Linux only, first match in a fixed order of Chromium-family commands (stable and plain Chrome, Chromium, Brave, Edge, Vivaldi); none found means the default browser | `app/desktop_browser.py::find_app_capable_browser` | daily |
| DSK-14 | The app window runs with a dedicated browser profile in the data directory (separate from the user's own), a fixed window class and the app-mode flag, as a detached process with its output discarded; any launch failure falls back silently to the default browser | `app/desktop_browser.py::launch_app_window` | daily |
| DSK-15 | Desktop entry and icons: only from the packaged executable on Linux; rewritten at each launch (so a moved executable repairs itself); the entry has a name, the executable as command, an icon name, the same window class as the window, no terminal and utility/development categories; two icon sizes are copied into the user icon theme; every error is swallowed | `app/desktop_browser.py::install_linux_desktop_entry`, `_desktop_entry_content` | daily |
| DSK-16 | The application window opens only from the desktop executable; the service and a manual server start serve over HTTP and open nothing | `app/launcher.py`, `packaging/README.md` | rare |
| DSK-17 | Service installation: the make target writes the unit with the absolute project path, enables and starts it for the user, then tries to enable lingering without elevated rights; without systemd or a user session it only copies the unit and says how to enable it; the uninstall target removes the unit and keeps lingering | `../makefile::hermes-service`, `hermes-service-uninstall` | rare |
| DSK-18 | Service unit: starts after the network is online, listens on all interfaces on port 8000, restarts on failure after 3 seconds, starts at login (or at boot with lingering), takes no environment file (all configuration comes from the settings file) | `deploy/hermes.service` | rare |
| DSK-19 | Release workflow steps: system libraries of the PDF engine, install, the full test suite as a gate, optional default administrator role file injected from a repository secret, packaging, smoke test, artifact named for Linux x86-64; on a version tag only, a draft release with generated notes | `../.github/workflows/release.yml` | rare |
| DSK-20 | Smoke test of the packaged executable: isolated data directory, a disposable administrator role created there with a random password, waits up to 30 seconds for the lock then the icon route (aborts early if the process died), logs in, requests the PDF export and checks the PDF header, then terminates the process | `packaging/smoke_test.py` | rare |
| DSK-21 | Package content: templates, static files, the README (home page documentation), the specification file, the PDF engine's native libraries, the source text of a few engine modules (the exported automation script embeds them), the optional default roles file; windowed mode with no console | `packaging/hermes.spec` | rare |
| DSK-22 | A default administrator role file embedded at build (opt-in, from a secret) makes the packaged executable ask for a login from the first launch instead of starting in open mode | `packaging/hermes.spec`, `app/auth.py::_roles_import_candidates` | rare |
| DSK-23 | Developer launch: the same launcher is reachable as a console command after an editable install; `--check-keyring` runs the diagnostic only (CFG-04) | `pyproject.toml`, `app/launcher.py::main` | rare |

## Decisions

- **DSK-07 is kept** (recommended, owner's delegation of 2026-12-19): `never` used so far, because the share link it serves is not
  usable yet in the reference (S10). Keep: it is one launch option, off by default, and
  [decision 0002](../decisions/0002-ui-architecture.md) chose the embedded server to keep a service reachable from
  the network.

## Done when

- [x] Every row confirmed and its usage filled
- [x] A decision recorded for every row marked `never`
- [x] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- Packaging becomes jpackage (Linux first). Other systems come for free with the JVM. To decide: in scope or not.
