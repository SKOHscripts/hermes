# HERMES is released for Linux, Windows and macOS

Status: accepted on 2026-12-27. Issue: #305.

Amends [0003](0003-technical-stack.md): Linux is no longer the only desktop target. The rest of the stack, jpackage
included, stays.

## Context

Decision 0003 built the desktop part for Linux only, until a user needed another system. On 2026-12-26 the owner said
that Windows and macOS would come, once the application itself was stable (#305), and
[decision 0023](0023-a-window-of-its-own.md) chose a window that exists on the three systems. Version 1.0.0 is out since
2026-12-27. Most of the people who could try HERMES are on Windows or on macOS and do not open a terminal: for them,
installing must be downloading one file and opening it. The means were left to the contributor, with two limits: nothing
that costs money, and nothing that needs an account.

## Options

- **A. The installation file of each system, written by jpackage, without a signature**: an `.msi` for Windows, a `.dmg`
  for each processor of macOS. The Java kit already in use writes them, on a machine of the system. Windows and macOS warn
  before they open a file whose author they do not know.
- **B. The folder of the application in an archive**, as on Linux. Nothing to install, but the person extracts it, finds
  the program in it, makes the shortcut and replaces the folder at each version. Windows and macOS warn all the same.
- **C. A store or a package manager.** The stores ask for an account, a review and, on macOS, a yearly payment. winget and
  Homebrew are used from a terminal.
- **D. Wait for a signature.** It has a price each year ([`systems.md`](../spec/systems.md) § Open questions), and nobody
  can try HERMES meanwhile.

## Decision

**Option A.** HERMES installs for the person who opens the file, without an administrator right. The profile and the data
are in the folders that each system gives for them, apart from the application, so that an update and a removal leave them
as they are. Linux keeps its archive, its folders and its file names. The robot WALL-E stays a Linux program: it runs in a
pipeline.

The machines of GitHub build and try each file: it is installed, started, updated and removed there, as nobody develops
HERMES on Windows or on macOS.

## Consequences

- The first opening shows a warning on Windows and on macOS. The user page says what it is and what to press.
- All that depends on the system is in one spec, [`systems.md`](../spec/systems.md), and in one file of the application.
- A library with native code needs its files for the three systems, and their checksums.
- A release builds on four machines and publishes three files more.
- The signature stays a choice of the owner, with its price.
