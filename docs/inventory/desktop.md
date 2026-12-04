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
| DSK-01 | Single-file Linux executable built in CI on a version tag | `packaging/hermes.spec`, `.github/workflows/release.yml` | ? |
| DSK-02 | Free port in 8000–8019, loopback only; launching it again while it runs reopens the window on the running instance | `app/launcher.py` | ? |
| DSK-03 | Application window through a Chromium-family browser in app mode, with its own icon, falling back to the default browser; installs a `.desktop` entry so it can be pinned | `app/desktop_browser.py` | ? |
| DSK-04 | Environment cleaned for subprocesses launched from the frozen executable | `app/subprocess_env.py` | ? |
| DSK-05 | "Quit" button that shuts the server down | `POST /shutdown` | ? |
| DSK-06 | Service mode: systemd user unit with automatic start | dotfiles `make hermes-service` | ? |
| DSK-07 | Network sharing mode: listen on every interface for read-only share links | README, `docs/partage-lecture-seule.md` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- Packaging becomes jpackage (Linux first). Other systems come for free with the JVM. To decide: in scope or not.
