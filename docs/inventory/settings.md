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
| CFG-01 | Settings panel by sections: connections, labels and milestones, dependencies and automatic milestones, projections and throughput, author reminders, holidays, sharing, application, proxy; plus stakeholders and categorisation criteria | `/settings`, `app/settings_sections.py` | monthly |
| CFG-02 | Settings persisted as JSON in the OS data directory (mode 0600); data location shown in the panel | `app/settings_store.py` | daily |
| CFG-03 | Secrets in the system keyring by default and never duplicated in clear; a keyring write is checked by reading it back, else the file keeps the value (fallback, also when no keyring exists; the file value wins on read); an environment switch disables the keyring; only "clear this setting" deletes a secret (and any older keyring copy); an empty read never erases | `app/secret_store.py`, `app/settings_store.py::save` | daily |
| CFG-04 | `--check-keyring` diagnostic, without starting the server: settings file path, keyring back-end, whether it is usable or disabled, whether the session message bus variable is set, then for each secret present (with its length), absent or unreadable (with the error), never its value | `app/launcher.py::_check_keyring`, `app/secret_store.py::diagnose` | rare |
| CFG-05 | Settings saved under old names are migrated when loaded; one-shot import of a legacy `.env` file | `app/settings_store.py` | never |
| CFG-06 | Login screen once an administrator role has a password: choose a role among the active ones and enter its password; the session is a signed cookie whose secret is generated once and persisted, so a session survives restarts (it is not asked at every start). Six role presets (reader, release-notes writer, links editor, delivery editor, full editor, administrator) are templates offered by the role form, not roles created by default | `templates/login.html`, `app/auth.py`, `app/settings_store.py::session_secret` | daily |
| CFG-07 | Capability matrix: one read capability per panel (links, backlog, release notes, history), one write capability per action family (links, delivery items, repository management, release notes), plus "my settings" and "admin settings". Every route carries a capability except token-gated shared views, one-shot reports, login routes, static files and the home page; inventory tests fail on a route without one outside their allow-list | `app/auth.py::Cap`, `require_cap`, `tests/test_roles_matrix.py` | daily |
| CFG-08 | A navigation entry without read access is greyed with the missing right in a tooltip, never hidden | `templates/_sidebar.html` | never |
| CFG-09 | "Who can do what" matrix in settings | `templates/settings.html` | rare |
| CFG-10 | "My connections": every role enters its own tokens; the admin part is enforced server-side, not only at rendering | `app/routes_settings.py::_settings_candidate_from_form` | rare |
| CFG-11 | Roles administration: edit, delete, export `roles.json` (capabilities, scrypt hash and salt); old capability names are still interpreted | `app/routes_admin.py`, `app/auth.py::migrate_caps` | rare |
| CFG-12 | Home page: list of the application's pages and the documentation rendered with a table of contents | `app/routes_home.py`, `templates/home.html` | daily |
| CFG-13 | Role form: a name and a password are required (else an error banner); an existing name updates capabilities and password; a chosen preset overrides the ticked capabilities; no capability at all falls back to the reader set (every read plus own settings); the password is stored as a salted scrypt hash (per-role random salt, cost 2^14, block 8, parallelism 1), never in clear | `app/routes_admin.py::save_role`, `app/auth.py::set_role_password` | rare |
| CFG-14 | Capability implications and legacy names: a write capability implies the read of its panel, admin settings imply own settings; unknown capabilities are ignored (never a permissive fallback); legacy names translate (the single "view" becomes every read plus own settings, and the old edit and manage names map to the new write capabilities) | `app/auth.py::expand_caps`, `migrate_caps`, `LEGACY_CAPS` | daily |
| CFG-15 | Deleting the last active role that has admin settings is refused with a message; deleting asks for confirmation; deleting an unknown role does nothing | `app/routes_admin.py::delete_role` | rare |
| CFG-16 | Open first-run mode: until a role with admin settings has a password, every capability is granted and no login is required; a warning banner on every page except the login screen invites setting an administrator password | `app/auth.py::roles_configured`, `current_caps`, `templates/base.html` | rare |
| CFG-17 | First administrator: in open mode the login screen asks for a password (at least 8 characters) and its confirmation, with a message for each failure, then creates a role named "Admin" with every capability and signs in; once an administrator exists the route only redirects to login | `app/auth.py::setup_admin`, `templates/login.html` | rare |
| CFG-18 | Login and logout: a wrong role or password gives an "incorrect role or password" message (status 401); success stores the role in the session and goes to the home page; logout clears the session; the top bar shows the current role and a sign-out button | `app/auth.py::login_submit`, `logout`, `templates/base.html` | daily |
| CFG-19 | Login gate: with an administrator role present, every path except login, logout, first-administrator setup, the icon and static files redirects to the login screen when the session has no role | `app/main.py::_require_login` | daily |
| CFG-20 | Access refusal: a route whose capability the role lacks answers 403 with a message naming the role (when known) and the missing capability label(s) | `app/auth.py::_denied_message`, `require_cap`, `require_any_cap` | never |
| CFG-21 | Roles file auto-import at start: only when no role exists; candidates in order: next to the frozen executable, the data directory, a default file bundled at build; the first valid one wins; the source file is never deleted | `app/auth.py::import_roles_from_file`, `_roles_import_candidates` | rare |
| CFG-22 | Roles file validation is all-or-nothing: a non-empty object; each role with a non-empty list of known (or legacy) capabilities, hexadecimal hash and salt strings and a boolean enabled flag; at least one enabled role with admin settings; an unreadable or invalid file is skipped with a logged warning | `app/auth.py::_validate_roles_payload` | rare |
| CFG-23 | The settings page shows an audit line when roles were imported (source path and date); the digest is stored but not displayed | `app/settings_store.py::record_roles_import`, `templates/settings.html` | rare |
| CFG-24 | Roles section of the settings page (administrators only): table of roles with capability badges, active or inactive state and a delete button, saved and error banners, the "who can do what" matrix (CFG-09), a note that a role only restricts this application's interface and a read-only tracker token is advised for read-only profiles | `templates/settings.html`, `app/routes_settings.py::_settings_context` | rare |
| CFG-25 | Settings save: an invalid number gives an "invalid numeric value" error on the field; model rules (lower bounds, date pattern) give a per-field error; on any error the page is redisplayed with the entered values and the sections containing errors opened, secrets must be re-entered, nothing is saved; unchecked boxes mean false; success redirects with a "settings saved" banner | `app/routes_settings.py::settings_save`, `_settings_candidate_from_form` | monthly |
| CFG-26 | Settings apply at once without restart (the settings cache is dropped and proxy variables re-applied); only the database path needs a restart and carries a "restart required" badge | `app/config.py::invalidate_settings_cache`, `app/settings_sections.py::RESTART_REQUIRED_FIELDS` | monthly |
| CFG-27 | Secret fields in the form: a "defined / not defined" status, a password input that never shows the value (empty keeps it) and a "clear this setting" checkbox; a banner states whether the keyring is usable and how to disable it | `templates/settings.html`, `app/routes_settings.py::_settings_context` | monthly |
| CFG-28 | Settings file robustness: an unreadable or non-JSON file is treated as absent (first-start path, which rewrites defaults); invalid values after a manual edit give default settings for all fields; unknown keys are ignored; saving one part (settings, stakeholders, criteria, roles, planning initiatives) keeps the others | `app/settings_store.py::_read_envelope`, `load`, `save`, `save_roles` | rare |
| CFG-29 | Data directory: the OS user data directory for the application, or the directory named by an environment variable (portable mode); created when missing; holds settings, local database, instance lock, browser profile, crash log and a roles file candidate; the file is written through a temporary file then replaced | `app/settings_store.py::data_dir`, `_write_envelope` | daily |
| CFG-30 | First start without a settings file adopts a local database file found in the launch directory as the database path (no silent loss of existing data) unless an imported legacy file names another | `app/settings_store.py::_migrate_legacy_env_if_needed` | never |
| CFG-31 | Legacy settings migrations when loading: a renamed setting keeps its value unless the new name is present; settings that still use a retired label scope take the new workflow names and the "solvable" state is inserted before the "ready" state; a categorisation criterion on the retired scope is dropped when read | `app/settings_store.py::_migrate_renamed_fields`, `_migrate_dette_labels`, `triage_criteria` | never |
| CFG-32 | Legacy `.env` import details: only a `.env` in the launch directory, only at the first start, simple key=value lines (comments and surrounding quotes handled), unreadable values ignored, stakeholder variables imported too; the panel then shows the import date with advice to delete the file, which is never deleted | `app/settings_store.py::_parse_dotenv`, `_migrate_participants`, `templates/settings.html` | never |
| CFG-33 | Home page tiles: eight tiles (links, backlog, themes, roadmap, weekly report, release notes, history, settings), each with a title, a one-line description and the list of what can be done there | `app/routes_home.py::PAGE_TILES`, `templates/home.html` | daily |
| CFG-34 | Home page documentation: the project's README rendered at each request in a section collapsed by default, its level-1 heading removed, with a table of contents built from the headings of the first level | `app/routes_home.py::_render_readme`, `templates/home.html` | rare |
| CFG-35 | The side navigation can be collapsed and its state is remembered by the browser; the scroll position is restored when the same page is reloaded after a form submission or a link click | `templates/base.html` (scripts) | daily |

## Decisions

- **CFG-05, CFG-30, CFG-31 and CFG-32 are dropped from the application** (recommended, owner's delegation of 2026-12-19): `never` used
  any more, they only served installations older than the settings panel. The rewrite has no older setting names, no
  `.env` file and no database in the launch directory, so they mean nothing there. What a reference settings file
  still needs is done once by the import at cutover (#28), as the genericity notes say; their class in
  `conformance/features.json` changes with the settings spec.
- **CFG-08 and CFG-20 are kept** (recommended, owner's delegation of 2026-12-19): `never` met so far, because only a role without every
  right meets them and no colleague has been onboarded yet (S11). Keep: both are cheap, and they are what makes a
  restricted role safe and understandable.

## Done when

- [x] Every row confirmed and its usage filled
- [x] A decision recorded for every row marked `never`
- [x] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- CFG-05: replaced by the one-shot import of the reference implementation's settings at cutover (#28).
- CFG-31: the legacy migrations name a retired label scope; they are covered by the one-shot import at cutover (#28).
- Several settings ship defaults that are specific to one instance (a followed custom-field name, a milestone name, a flag label, the workflow list, one country's holidays enabled): the rewrite needs neutral defaults, with the values kept in the reference profile.
