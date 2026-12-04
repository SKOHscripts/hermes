# UI architecture: embedded server with server-rendered HTML

Status: accepted on 2026-12-03. Issue: #3.

## Context

The reference implementation is a local HTTP server, used in a browser window opened in app mode. Several usages
depend on HTML pages served over HTTP:

- read-only share links;
- role login;
- copying rich HTML blocks into an e-mail;
- streamed progress pages;
- a service mode reachable from the network.

This decision shapes every later spec, so it came first.

## Options

### A. Embedded Ktor server, server-rendered HTML, packaged as a desktop application (jpackage)

- Same usage as today: browser window in app mode, share links, roles, rich copy, streamed progress.
- Pages are rendered with kotlinx.html or a JVM template engine.
- The rich copy keeps the same constraint as today: inline styles only, because mail clients drop classes.
- A small amount of plain JavaScript stays: clipboard, progress countdown.

### B. Compose Desktop native UI

- Native widgets and one language end to end.
- **Breaks usage parity**: no share link, no multi-user access, and the rich e-mail copy has to be rebuilt by hand.
- Keeping these would require running a server next to the UI, which brings back option A's surface anyway.

## Decision

**Option A**: embedded Ktor server, server-rendered HTML, packaged as a desktop application. Usage parity is the
primary goal, and only this option keeps share links, multi-user roles, the rich e-mail copy and the streamed
progress pages unchanged.
