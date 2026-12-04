# Instance configuration stays outside the repository

Status: proposed on 2026-12-03. Issue: #7.

## Context

The repository is public (`CLAUDE.md`), but parity is measured against a real instance. That instance has its own
label names and workflow states, milestone convention, request-tracker custom fields, stakeholders and server
addresses. None of this may be committed.

## Proposal

- **Reference profile**: the configuration that reproduces the current instance. It lives only on the user's machine
  (settings file and keyring) and is never committed.
- **Example profile**, committed: the same structure with invented names (labels, states, milestones, fields). It
  drives the demo, the documentation and the conformance fixtures.
- Golden fixtures in the repository are **synthetic**. They are built from the mock server and the demo seed of the
  reference implementation, never from real exports.
- The shadow run against real data (Phase 5) runs locally. Its outputs are never committed: only the verdict "zero
  difference" is reported in the slice issue.

## To decide

- [ ] Profile format and location (settings file sections or a separate profile file).
- [ ] How the example profile is kept in step with the reference profile's structure, for example with a schema check.
