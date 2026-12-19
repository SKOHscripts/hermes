# Exports and read-only sharing (EXP)

Prefix: EXP. Issue: #22. Spec to write: `exports-and-sharing.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| EXP-01 | PDF prioritisation report by batch, on the filtered selection | `app/pdf.py::render_report_pdf`, `app/main.py::export_pdf`, `templates/pdf_report.html` | rare |
| EXP-02 | CSV export of the links, with one priority/comment column pair per stakeholder | `app/csv_export.py::export_csv`, `app/main.py::export_csv_route` | rare |
| EXP-03 | "Copy the table": the table as displayed, copied as inline-styled HTML plus plain text, with the applied filters recalled; fallback chain: rich clipboard, then copy of an off-screen selection, then opening `/export/html` | `app/html_export.py`, `templates/export_table.html`, `templates/dashboard.html` (script) | rare |
| EXP-04 | Followed custom fields as a column right after the version in the four exports (PDF, Excel, CSV, e-mail table) | `app/pdf.py`, `app/excel.py`, `app/csv_export.py`, `app/html_export.py` | monthly |
| EXP-05 | Read-only share link with a token: links dashboard, backlog, weekly report, roadmap, themes, theme report; no write possible. An empty token disables sharing and a wrong token answers "not found". The token routes are not exempt from the login redirect: once an administrator role exists, a visitor without a session is sent to the login screen first | `app/main.py::_check_share_token`, `shared_dashboard`, `shared_gitlab_pilotage`, `_require_login` | never |
| EXP-06 | Share base URL setting (trailing slash removed; empty means the browser's own origin) and a local diagnostic of network sharing | `app/config.py::share_base`, `scripts/diagnose-share.sh`, `make hermes-share` | never |
| EXP-07 | "Share" button on the links dashboard (shown only when a token is set and not in the shared view): copies `<base>/shared/<token>/?<active filters>&view=<grouping>`, base = share base URL, else the browser origin; if the clipboard is refused, a dialog shows the link to copy; the button briefly says the link was copied | `templates/dashboard.html` (script) | never |
| EXP-08 | Export menu with PDF, Excel, CSV and "copy the table"; every export takes the dashboard filters (batch, status, version, my priority including "unrated by me", remaining only, resolved only, drift only, without work item) and the copied table also takes the grouping view; each export needs the links-read capability; PDF, Excel and CSV are attachments with fixed file names, the e-mail table is served inline | `app/main.py::export_pdf`, `export_excel`, `export_csv_route`, `export_html_route` | monthly |
| EXP-09 | PDF layout: A4 cover page with title, generation date, request count and the filters recalled ("all" for each unfiltered batch, status and version); one section per batch with its count (never by version); footer with page n of N | `templates/pdf_report.html`, `app/pdf.py::render_report_html` | rare |
| EXP-10 | PDF table columns: final priority, mean, request ID (link; arrow and parent reference for sub-requests), subject, status with a closed badge, version, followed custom fields, work items (links and a state badge, a dash when none); a comments line under a request lists each stakeholder's comment; a request closed while its work item is open is highlighted; sub-requests are shaded | `templates/pdf_report.html` | rare |
| EXP-11 | CSV format: semicolon separator, UTF-8 with a byte-order mark; columns: request ID, parent request, batch, subject, status, version, followed fields (titled by field name), work item IDs joined by commas, work item state, final priority, weighted mean, then a priority and a comment per stakeholder; numbers rounded to 2 decimals and blank when unrated | `app/csv_export.py::export_csv` | rare |
| EXP-12 | CSV formula neutralisation: a text cell starting with an equals sign, a plus sign, an at sign, a tab or a carriage return gets a leading apostrophe; a leading minus sign is left as is | `app/csv_export.py::_csv_safe` | rare |
| EXP-13 | E-mail table columns: final, request (link, arrow for sub-requests), subject, status (closed tag), version, followed fields, last-modified date (10 characters), work items (links with the state in brackets, or plain IDs when no tracker URL), one priority per stakeholder (a dot when unrated), mean, arbitration, owner's comment; group header rows by batch or by version according to the view, each with its count; "no request" row when empty | `templates/export_table.html`, `app/html_export.py::export_html` | rare |
| EXP-14 | E-mail table footer: request count, the ordering rule, the filters recalled as text (batch, status, version, my priority with "unrated" for none, then the active flags, joined by a dot) and the export time; styles are inline only, no style block, no CSS variable, no external resource | `app/html_export.py::filter_summary`, `templates/export_table.html` | rare |
| EXP-15 | Shared views use a fixed read-only capability set whatever the role, are computed from the local cache without any tracker call or refresh, and hide editing lists (members, milestones, dependencies, themes); a banner says the view is read-only; their sidebar offers only links, backlog, roadmap, themes and weekly report | `app/main.py::_render_dashboard`, `_render_gitlab_pilotage`, `templates/_sidebar.html` | never |
| EXP-16 | The export routes are not covered by the share token: they stay reachable from the shared dashboard's export menu under the ordinary login rule | `app/main.py::export_pdf`, `templates/dashboard.html` | never |
| EXP-17 | Diagnostic script, inspection: reads token and base URL through the application's settings; reports an empty token; reports the listening scope of the port (all interfaces, loopback only, one address, none, unknown when the inspection tool is missing); lists every IPv4 address with its interface class (physical, VPN, virtual, other) and the HTTP status of its share link (200 usable, 404 token doubtful, unreachable) | `scripts/diagnose-share.sh` | never |
| EXP-18 | Diagnostic script, recommendation: prefers the physical address used as the default route, then any physical, then VPN, then other; prints the link to distribute, checks the share base URL matches it and says what to set, warns that a VPN link only works for colleagues on that VPN, and prints the command a colleague can run to test the port; the port comes from the option, else from the share base URL, else 8000 | `scripts/diagnose-share.sh` | never |
| EXP-19 | Diagnostic script, options: watch mode retries until a link works (interval and attempt limit options), an option writes the recommended base URL into the settings through the application's own save path, help; exit 0 when a link works, 1 otherwise, 2 when a prerequisite (the HTTP client or the application's environment) is missing | `scripts/diagnose-share.sh` | never |
| EXP-20 | Defect to decide: in a shared view the sidebar's "links" entry points to a path under the share link for which no route exists (the shared links page is the share link itself), so it cannot open | `templates/_sidebar.html`, `app/main.py` | never |

## Decisions

- **Reference defects are fixed, not reproduced** (owner, 2026-12-18): the rewrite corrects EXP-20. The corrected behaviour is written in the
  domain's spec, and the parity oracle does not pin the defect ([conformance spec](../spec/conformance.md)).
- **The share link and its read-only views are kept** (recommended, owner's delegation of 2026-12-19): EXP-05 to EXP-07, EXP-15, EXP-16
  and EXP-20 are `never` used so far, because sharing is not usable yet in the reference (S10). Keep:
  [decision 0002](../decisions/0002-ui-architecture.md) chose the architecture that keeps share links, and the
  read-only set costs little once roles exist. The sharing spec settles whether a link works without a login (EXP-05,
  EXP-16) and corrects EXP-20.
- **The network-sharing diagnostic script is deferred** (recommended, owner's delegation of 2026-12-19): EXP-17 to EXP-19 are `never`
  used for a share that worked. Defer to after cutover (#28), as an improvement once a share link works on a real
  network: it is a shell script tied to one system's network tools, costly to rewrite before the need is confirmed.

## Done when

- [x] Every row confirmed and its usage filled
- [x] A decision recorded for every row marked `never`
- [x] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- Sharing depends on the UI decision (#3).
- EXP-05 and EXP-16: whether a share link should work without a login once roles exist is an open question; the reference behaviour requires a session.
- EXP-11 and EXP-13: the export column titles are in the reference language; the parity fixtures pin the exact titles.
