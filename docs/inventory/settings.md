# Settings, secrets, roles and home page (CFG)

Prefix: CFG. Issue: #23. Spec to write: `settings.md`.

Part of #1. Spec to write: `docs/spec/settings.md` and `docs/spec/roles-permissions.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| CFG-01 | Settings panel by sections: connections, labels and milestones, dependencies and automatic milestones, projections and throughput, author reminders, holidays, sharing, application, proxy; plus stakeholders and categorisation criteria | `/settings`, `app/settings_sections.py` | ? |
| CFG-02 | Settings persisted as JSON in the OS data directory (mode 0600); data location shown in the panel | `app/settings_store.py` | ? |
| CFG-03 | Secrets in the system keyring by default and never duplicated in clear; file fallback; switch to disable the keyring; only "clear this setting" deletes a secret; an empty read never erases | `app/secret_store.py` | ? |
| CFG-04 | `--check-keyring` diagnostic: present, absent or unreadable for each secret, never its value | `app/launcher.py` | ? |
| CFG-05 | Settings saved under old names are migrated when loaded; one-shot import of a legacy `.env` file | `app/settings_store.py` | ? |
| CFG-06 | Login screen at each start: choose a role and enter its password; six default roles, editable by the administrator | `templates/login.html`, `app/auth.py` | ? |
| CFG-07 | Capability matrix: one read capability per panel, one write capability per action family, plus "my settings" and "admin settings". Every route carries a capability; inventory tests fail on a route without one | `app/auth.py`, `tests/test_roles_matrix.py` | ? |
| CFG-08 | A navigation entry without read access is greyed with the missing right in a tooltip, never hidden | `templates/_sidebar.html` | ? |
| CFG-09 | "Who can do what" matrix in settings | `templates/settings.html` | ? |
| CFG-10 | "My connections": every role enters its own tokens; the admin part is enforced server-side, not only at rendering | `app/routes_settings.py::_settings_candidate_from_form` | ? |
| CFG-11 | Roles administration: edit, delete, export `roles.json` (capabilities, scrypt hash and salt); old capability names are still interpreted | `app/routes_admin.py`, `migrate_caps` | ? |
| CFG-12 | Home page: list of the application's pages and the documentation rendered with a table of contents | `app/routes_home.py`, `templates/home.html` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- CFG-05: replaced by the one-shot import of the reference implementation's settings at cutover (#28).
