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
| REL-01 | From a parent item ID, fetch its child tasks through the work-item hierarchy (GraphQL), with fallback to related items (REST) | `app/release_notes.py` | ? |
| REL-02 | Editable draft persisted locally: title, introduction, title and body per section; a section can be excluded without being lost; pre-filled with description and human comments (system notes filtered) | `release_note_draft` table, `/release-notes/{id}` | ? |
| REL-03 | "Resync" fetches the children again without overwriting edits (merge by ID); new children are added | `POST /release-notes/{id}/refresh` | ? |
| REL-04 | PDF export: cover page and one section per item | `app/pdf.py`, `/release-notes/{id}/export.pdf` | ? |
| REL-05 | Images pasted in descriptions and comments are downloaded through the API and embedded as `data:` URIs, best effort (an unreachable image keeps its link) | `app/release_images.py` | ? |
| REL-06 | Drafts list, creation and deletion; nothing is written to the tracker; absent from the shared view | `/release-notes`, `POST /release-notes`, `POST /release-notes/{id}/delete` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- REL-01 depends on the "hierarchy" capability; the fallback becomes the generic path.
