# Instance configuration stays outside the repository

Status: accepted on 2026-12-17. Issue: #7.

## Context

The repository is public (`CLAUDE.md`), but parity is measured against a real instance. That instance has its own
label names and workflow states, milestone convention, request-tracker custom fields, stakeholders and server
addresses. None of this may be committed.

## Decision

Owner's decision of 2026-12-17: the proposal of 2026-12-03, and the two points left open.

- **Reference profile**: the configuration that reproduces the current instance. It lives only on the user's machine
  (settings file and keyring) and is never committed.
- **Example profile**, committed: the same structure with invented names (labels, states, milestones, fields). It
  drives the demo, the documentation and the conformance fixtures.
- Golden fixtures in the repository are **synthetic**. They are built from the mock server and the demo seed of the
  reference implementation, never from real exports.
- The shadow run against real data (Phase 5) runs locally. Its outputs are never committed: only the verdict "zero
  difference" is reported in the slice issue.

- **A profile is a file of its own**, apart from the settings file: an instance is described in one place, and the
  example profile is that same file with invented names. Rejected: sections of the settings file, which would mix the
  instance with the user's preferences.
- **One schema describes a profile.** It is committed; CI validates the example profile against it, and the application
  validates any profile it loads against the same schema, the reference profile included, where it lives. That keeps
  the example in step with the reference without the reference ever leaving the user's machine.
