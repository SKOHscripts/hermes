# Release notes (REL)

Prefix: REL. Issue: #20. Spec to write: `release-notes.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| REL-01 | From a parent item ID, fetch its child tasks through the work-item hierarchy (GraphQL), with fallback to related items (REST) | `app/release_notes.py::fetch_parent`, `app/clients/gitlab.py::fetch_release_material` | monthly |
| REL-02 | Editable draft persisted locally: title, introduction, title and body per section; a section can be excluded without being lost; pre-filled with description and human comments (system notes filtered) | `release_note_draft` table, `/release-notes/{id}`, `app/release_notes.py::update_draft`, `templates/release_note_edit.html` | monthly |
| REL-03 | "Resync" fetches the children again without overwriting edits (merge by ID); new children are added; a section whose item is no longer returned is dropped | `POST /release-notes/{id}/refresh`, `app/release_notes.py::refresh_draft` | monthly |
| REL-04 | PDF export: title block (no separate cover page) and one section per included item, in section order | `app/pdf.py::render_release_note_pdf`, `/release-notes/{id}/export.pdf`, `templates/release_note_pdf.html` | monthly |
| REL-05 | Images pasted in descriptions and comments are downloaded through the API and embedded as `data:` URIs, best effort (an unreachable image keeps its link) | `app/release_images.py::inline_images` | monthly |
| REL-06 | Drafts list, creation and deletion; nothing is written to the tracker; absent from the shared view | `/release-notes`, `POST /release-notes`, `POST /release-notes/{id}/delete` | monthly |
| REL-07 | Creation form: one or more parent item numbers (rows can be added and removed, the last row stays), optional title (500 characters); non-numeric, zero, negative and duplicate numbers are dropped; at least one number is required (error otherwise); a tracker that is not configured disables the form with a banner and refuses the creation | `POST /release-notes`, `app/release_notes.py::normalize_iids`, `templates/release_notes.html` | monthly |
| REL-08 | Several parents are aggregated into one draft: each parent gives a section for itself (description and comments) followed by one section per child, in that order; an item met twice (shared parent, child of two parents) is kept once; sections are numbered in this order | `app/release_notes.py::build_sections_multi`, `create_draft` | monthly |
| REL-09 | Section content: heading "#number title"; body = the description, then, when there are human comments, a "Comments" heading and one "author — date : text" paragraph per comment in arrival order (author falls back to the username, then "?"; date omitted when unknown) | `app/release_notes.py::_format_body_parts`, `app/clients/gitlab.py::_parse_comments` | monthly |
| REL-10 | Default draft title: "Release Note — <parent title>" for one parent with a title, "Release Note (#a, #b)" for several, "Release Note" otherwise; a title typed at creation (trimmed) wins; the draft stores the project, the parent numbers, an empty summary, creation and modification dates | `app/release_notes.py::_default_title`, `create_draft` | monthly |
| REL-11 | Fallback source when the hierarchy is unavailable or has no child: the parent title and description are read through the item API when the hierarchy did not give a title; the children are the items related to the parent, each read individually (an unreadable one is skipped), without comments; a failing relation lookup gives no child | `app/release_notes.py::fetch_parent` | monthly |
| REL-12 | Draft edit page: parents and project, section count, title, optional summary, header table, sections sorted by order (an "include" checkbox, an editable heading, an editable body), a final free section, "Save", "Export as PDF", "Resync", "Back to drafts" and a delete button with a confirmation; a missing draft gives "not found" | `GET /release-notes/{id}`, `templates/release_note_edit.html` | monthly |
| REL-13 | Save: title, summary, final section, header table and every section (heading, body, order, included flag from the checkbox) are replaced by the posted values, the modification date is updated, then the page reloads; a missing draft gives "not found" | `POST /release-notes/{id}`, `app/release_notes.py::update_draft` | monthly |
| REL-14 | Header table: one column per delivered component with seven fields (software, url, version, type, format, release-note url, date); components are added or removed (the last card stays); a component with every field empty is dropped on save; field text accepts Markdown links; the table is printed transposed in the PDF | `app/release_notes.py::COMPONENT_FIELDS`, `build_components`, `templates/release_note_edit.html` | monthly |
| REL-15 | Final free section ("additional elements", Markdown): content outside any item, printed after the sections when not blank | `templates/release_note_edit.html`, `templates/release_note_pdf.html` | monthly |
| REL-16 | Resync scope: only the sections are merged (heading, body, included flag and order of known items are kept; the tracker's newer description of a known item is not pulled); title, summary, final section and header table are untouched; a new item is appended with its own order number; the draft is updated; a tracker that is not configured refuses | `app/release_notes.py::refresh_draft`, `POST /release-notes/{id}/refresh` | monthly |
| REL-17 | Drafts list: most recently modified first; columns title (link), parent numbers, number of sections, modification date and time; per row edit, PDF and delete (confirmation naming the draft); "no draft yet" message | `app/release_notes.py::list_drafts`, `templates/release_notes.html` | monthly |
| REL-18 | Access: reading drafts and exporting the PDF need the release-notes read capability, creating, saving, resyncing and deleting the write capability (which implies read); the section is a navigation entry and has no shared (read-only link) copy | `app/auth.py` (`RELEASE_NOTES_READ`, `RELEASE_NOTES_WRITE`), `app/main.py` | monthly |
| REL-19 | PDF layout: A4, footer "Release Note - page N / M", title and subtitle with the generation date, header table when components exist, a "Summary" section when the summary is not blank, a "Details" section with one heading and body per included item (an empty body prints "no content for this item"; no included item prints a placeholder), then the "additional elements" section when not blank | `templates/release_note_pdf.html`, `app/pdf.py::render_release_note_html` | monthly |
| REL-20 | Markdown in the PDF: headings, lists, bold, links, tables, code blocks, quotes and line breaks are rendered; the content is not sanitised (it comes from internal items); header-table cells use inline Markdown | `app/pdf.py::_markdown`, `_markdown_inline` | monthly |
| REL-21 | PDF download: attachment named after the draft number, `application/pdf`; a missing draft gives "not found"; rendering needs the PDF library at call time | `GET /release-notes/{id}/export.pdf`, `app/pdf.py` | monthly |
| REL-22 | Image embedding scope: Markdown images and HTML `img` sources found in section bodies, the summary and the final section are rewritten at render time (the draft itself is not changed) | `app/pdf.py::render_release_note_html`, `app/release_images.py::inline_images` | monthly |
| REL-23 | Image sources: a tracker upload reference (relative or absolute) is fetched first through the project API with the token, then (when absolute) from its original URL; another http(s) URL is fetched as is; other references (data URIs, unknown relative paths) are left; a file whose type is not an image is left as a link; one download is shared by repeated references | `app/release_images.py::_candidate_urls`, `inline_images` | monthly |
| REL-24 | Image diagnostics: a log line gives the found, embedded, unresolved, failed and skipped counts; a warning is logged when uploads are present but no tracker client is available (tracker not configured), or when upload paths exist but none is recognised as an image reference | `app/release_images.py` | monthly |

## Decisions

- **Reference defects are fixed, not reproduced** (owner, 2026-12-18): the rewrite corrects REL-16 (on resync, a new item can take the same order number as a kept item). The corrected behaviour is written in the
  domain's spec, and the parity oracle does not pin the defect ([conformance spec](../spec/conformance.md)).

## Done when

- [x] Every row confirmed and its usage filled
- [x] A decision recorded for every row marked `never`
- [x] Golden fixtures planned for the rows that compute or write (#25)
- [x] Spec issue opened (Phase 3)

## Genericity notes

- REL-01 depends on the "hierarchy" capability; the fallback becomes the generic path.
