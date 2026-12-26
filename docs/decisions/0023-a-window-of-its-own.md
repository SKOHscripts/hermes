# HERMES opens in a window of its own, drawn by JavaFX WebView

Status: accepted on 2026-12-26. Issue: #303.

Amends [0002](0002-ui-architecture.md): the pages are still those of the embedded server, no longer shown in the
browser of the user in app mode. Amends [0003](0003-technical-stack.md): one more library, and Linux is no longer the
only system that the desktop part prepares for.

## Context

The application window was a browser of the Chromium family started in app mode, as in the reference implementation. On
2026-12-26 the owner installed HERMES 0.7.0 on a machine whose browser comes from Flatpak: it is not a command of the
path, so `hermes-desktop` opened a tab of it, and `hermes` served its pages without showing anything. The owner asked
for an application that opens as Kairos does, on Linux now, and for a way that holds on macOS and Windows, which come
later. The means were left to the contributor.

## Options

- **A. JavaFX WebView, in the process of HERMES.** A free library published on Maven Central (0003), for the three systems,
  with a Java 21 line that is still maintained. No browser is needed, the page engine is the same everywhere, and closing
  the window can stop HERMES. About 55 MB more in the archive, and 125 MB more once extracted.
- **B. Chromium embedded (JCEF).** The most faithful pages, for more than 100 MB more, and a release of HERMES for each
  security update of Chromium.
- **C. Find more browsers** (Flatpak, Snap). A few lines, but a machine with Firefox alone still has no window, macOS
  has no Safari in app mode, and on Wayland the window has the icon of the browser.
- **D. The web view of the system** (WebKitGTK, WebView2, WKWebView). Light, but three engines to test, and a library to
  install on Linux.

## Decision

**Option A.** Measured on 2026-12-26 on the pages of the demo, with JavaFX 21.0.13: its engine is the WebKit of
Safari 18.4; every page renders, every form is accepted by the check of the origin, the rich copy reaches the clipboard
as HTML, and the class of the window can be set, so that the desktop gives it the icon of HERMES.

A browser remains the way to reach HERMES as a service, through a share link, and when the window cannot open.

## Consequences

- What the engine lacks is given by HERMES: the files to save, the dark theme, the fonts in a format it reads, the format
  of a day in a date field (`docs/spec/desktop.md`).
- JavaFX is raised with its security updates, as every library.
- The session of a signed-in person ends with the window, whose cookies are kept in memory.
- Releases for macOS and Windows are #305.
