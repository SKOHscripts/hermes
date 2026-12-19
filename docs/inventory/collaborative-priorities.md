# Collaborative prioritisation (PRI)

Prefix: PRI. Issue: #21. Spec to write: `collaborative-priorities.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| PRI-01 | Dynamic stakeholders in settings: stable ID, display name, weight (1.0 by default); an owner selected by radio button | `app/participants.py`, `app/routes_settings.py::_participants_from_form`, `templates/settings.html` | rare |
| PRI-02 | Per request: a priority (whole number, 0 is the most urgent) and a comment per stakeholder; final priority = weighted mean of the filled priorities (an unrated stakeholder is skipped, never counted as 0), or an arbitration value that overrides it; no final priority when nobody rated and there is no arbitration | `app/models.py::Ticket.weighted_average`, `priority_final` | monthly |
| PRI-03 | Inline entry on the links dashboard: the owner's own priority, comment and arbitration (other stakeholders are read-only there); a blank field clears the value, the only way to clear one since the import never erases | `app/main.py::update_ticket`, `templates/_ticket_row.html` | monthly |
| PRI-04 | Excel export respecting the filters: one priority/comment column pair per stakeholder, plus a visible greyed technical header row with stable keys | `app/excel.py::export_workbook`, `app/main.py::export_excel` | monthly |
| PRI-05 | Excel import with streamed progress (read, merge, sync). It is additive (an empty cell never erases), creates the missing requests (without syncing them), flags undeclared stakeholders and diagnoses a file that starts with the labels row | `app/main.py::import_excel`, `_stream_excel_import`, `app/excel.py::import_workbook` | monthly |
| PRI-06 | Import report: updated count, created requests, undeclared stakeholders, applied divergences (old → new), row errors, and the sync result with its failures. A full sync of all links runs automatically, and only when the import has at least one update, no created request, and both trackers are configured; otherwise the report says why it did not run. The report is shown once (a reload returns to the dashboard) | `app/main.py::import_report`, `templates/import_report.html` | monthly |
| PRI-07 | Staleness indicator next to the import control, shown only to roles that can write links: date of the last import and its age in days, plus a "to re-import" badge from N days (5 by default, setting); a "never imported" badge when no import was recorded | `app/main.py::_excel_import_status`, `templates/dashboard.html` | monthly |
| PRI-08 | Followed custom fields of the request tracker come only from sync: the import never reads them | `app/excel.py` | monthly |
| PRI-09 | When no stakeholder is declared, four defaults exist: the owner (weight 2.0) and three reviewers (weight 1.0 each); the owner is the declared owner when it is one of them, else the first. The default list is not reordered | `app/participants.py::_DEFAULTS`, `parse_participants` | monthly |
| PRI-10 | Declared stakeholders are ordered with the owner first, then by ID; the owner is the chosen owner ID when it exists, else the lowest ID. A stakeholder weight that is not a number falls back to 1.0; weight 0 is allowed and counts for nothing (no mean when the total weight of the rated stakeholders is 0) | `app/participants.py::parse_participants`, `app/models.py::Ticket.weighted_average` | monthly |
| PRI-11 | Only IDs made of letters, digits and underscores take effect, and an ID ending with the reserved weight suffix is misread as a weight; the settings form accepts any text, so another ID silently disappears from the stakeholder list | `app/participants.py`, `app/config.py::Settings._participant_env` | monthly |
| PRI-12 | Stakeholder form rules (administrators only, never read from a non-administrator's form): empty rows are ignored; ID and name are both required; the weight is a number (empty means 1.0); two stakeholders cannot share an ID; an error blocks the whole save and is shown in the section | `app/routes_settings.py::_participants_from_form`, `settings_save` | monthly |
| PRI-13 | Stakeholders declared through environment variables (ID, name, weight, owner) are merged over the persisted ones and win on conflict | `app/config.py::Settings._participant_env`, `app/settings_store.py::participants` | monthly |
| PRI-14 | Display of the mean: rounded to 2 decimals and shown without trailing zeros in every output; an empty cell or a dash when nobody rated; the final priority is shown the same way | `app/models.py`, `templates/_ticket_row.html`, `app/csv_export.py::_round_or_blank` | monthly |
| PRI-15 | Request order, shared by the dashboard and the four exports: by batch, then final priority ascending (0 first), unrated last, then request ID; a sub-request directly follows its parent, and a sub-request whose parent is filtered out goes after the others | `app/queries.py::filter_tickets`, `_group_by_parent` | monthly |
| PRI-16 | Excel export content: sheet "prioritisation"; context columns (request ID, batch, subject, status, version, followed custom fields, work item(s) with project, work item state), then a priority and a comment per declared stakeholder, the arbitration column, and the automatic weighted-mean column (empty when nobody rated); fixed download file name | `app/excel.py::export_workbook` | monthly |
| PRI-17 | Excel key scheme: row 1 holds stable technical keys (a request ID key, a priority key and a comment key per stakeholder ID, an arbitration key, a prefixed key per followed field); the import locates columns by these keys only, so renaming or adding or removing stakeholders between export and import is safe, and every stakeholder found in the file is imported whether or not declared | `app/excel.py` | monthly |
| PRI-18 | Excel sub-request cell: a sub-request shows an arrow, its own ID and its parent's ID in the ID cell; the import extracts the first number of the cell, which is the sub-request itself, never its parent | `app/excel.py::export_workbook`, `_extract_pid` | monthly |
| PRI-19 | Excel links and layout: the request ID cell links to the request tracker and the work item cell to the first linked work item (no link when the tracker URL is not set); header rows frozen; fixed column widths (wider for comments); labels row in a dark fill, keys row in small grey italics | `app/excel.py::export_workbook`, `_link` | monthly |
| PRI-20 | Text that starts with an equals sign (comment, subject) is exported as text, so a spreadsheet round trip loses nothing | `app/excel.py::_append_row` | monthly |
| PRI-21 | Excel import tolerates a deleted labels row: when row 2 is a real request, the first data row is not lost | `app/excel.py::import_workbook` | monthly |
| PRI-22 | Excel import refuses a file without the request ID key column with an error on row 1 (a specific message when the file starts with the labels row, a generic one otherwise); an empty file gives an empty report | `app/excel.py::import_workbook` | monthly |
| PRI-23 | Excel import errors are per row and non-blocking: an unreadable request ID or a non-numeric priority is reported with its row number and skipped, the other rows are applied; blank-ID rows are ignored; a priority written as 3.0 is accepted | `app/excel.py::import_workbook`, `_to_int_or_none` | monthly |
| PRI-24 | Excel import divergences: reported only for requests that already existed, when a non-empty file value replaces a different stored priority, comment or arbitration (old value shown as a dash when none); a new request never counts as a divergence; the stakeholder name is used when declared, else its ID | `app/excel.py::import_workbook`, `ImportChange` | monthly |
| PRI-25 | Excel import never removes requests absent from the file and never touches work item links | `app/excel.py::import_workbook` | monthly |
| PRI-26 | The import date (used by PRI-07) is recorded at the end of every import that could read the file, even when some rows had errors; a refused file does not update it | `app/excel.py::import_workbook`, `app/models.py::ExcelImportMeta` | monthly |
| PRI-27 | Import progress steps: reading, analysis and merge, a summary line (requests processed, divergences), then the sync step or the note that created requests must be synced manually, then done; an unexpected failure ends the stream with an "error during import, see the logs" step and a report carrying an internal-error line | `app/main.py::_stream_excel_import` | monthly |
| PRI-28 | Import and inline entry need the links-write capability; without it the import control, the staleness indicator and every editing input are absent | `app/main.py::import_excel`, `templates/dashboard.html` | monthly |
| PRI-29 | Creating a link records the owner's first priority (form default 0) and comment | `app/main.py::create_ticket`, `templates/dashboard.html` | monthly |
| PRI-30 | Other stakeholders' priorities are read-only cells (a dot when unrated) with their comment as a hover text; under each request a comments line lists every stakeholder's comment, and the mean and arbitration cells show the computed values | `templates/_ticket_row.html` | monthly |
| PRI-31 | Saving a row happens in place: the row is replaced by the server-rendered fragment and briefly highlighted, filters and scroll stay; if the request fails the form is submitted normally | `app/main.py::update_ticket`, `templates/dashboard.html` | monthly |

## Decisions

- **Reference defects are fixed, not reproduced** (owner, 2026-12-18): the rewrite corrects PRI-12 (only the last error of the stakeholder form is reported) and PRI-23 (an import row reported as an error is still applied in part, and the report miscounts). The corrected behaviour is written in the
  domain's spec, and the parity oracle does not pin the defect ([conformance spec](../spec/conformance.md)).

## Done when

- [x] Every row confirmed and its usage filled
- [x] A decision recorded for every row marked `never`
- [x] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- The priority scale and the arbitration rule are configuration.
- PRI-11 and PRI-13: ID validation at entry and stakeholders declared outside settings are candidates for simplification (to decide).
