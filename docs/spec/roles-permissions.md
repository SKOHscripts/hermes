# Roles and permissions

_Role: who may do what in the application: the rights, the roles and their passwords, signing in and out, the gate
that every page passes, the roles page and the roles file. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/roles/Roles.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/RoleGate.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/RolesPages.kt`. Tests: `RolesTest.kt`, `RolesPagesTest.kt`,
`LaunchTest.kt`, `ConformanceReplayTest.kt`._

Status: implemented on 2026-12-19 (#153). The application listens on the local machine only
(`skeleton.md` R21) unless the network mode is asked (`exports-and-sharing.md` R13): the roles are what a share link
and a colleague's access rest on. The open application
said by a chip of the header (the sentence of R4 as rewritten) implemented on 2026-12-25 (#245), the link back from the
page of the first password (a part of R5) on 2026-12-27 (#353).
Tickets: #23, #153, #245, #353. The right "load by person", its line in the table of R10 and in the presets, on 2026-12-30 (#223).

## 1. Business need

### Problem and goal

HERMES writes to the trackers of a team: it moves and closes work items, renames labels, closes milestones. Until now,
whoever reaches the application does all of it. The owner wants to show a dashboard to a colleague, or let a
writer edit the release notes, without handing over the rest. Each person signs in under a role, a role holds a
set of rights, and a page that a role may not use says so instead of acting.

### Users and roles

- **The administrator** creates the roles, gives each a password and rights, and hands the passwords over.
- **A person who signs in** chooses a role and enters its password; the application then lets them do what the
  role allows.

### Requirements

#### Rights and roles

- **R1.** HERMES knows eleven rights: four to read (the links, the delivery pages, the release notes, the history),
  four to write (the links, the work items, the management of the project, the release notes), "load by person", which
  reads the page "Load" and nothing else (`machine-learning.md` R33, R34), "own settings"
  and "settings and roles". No right gives "load by person": a role has it when somebody ticked it, or chose the preset of the
  administrator, and a role that was there before this right does not have it, an administrator included. A right to write gives the right to read the same pages: the links for the links,
  the release notes for the release notes, the delivery pages for the work items and for the management of the
  project; "settings and roles" gives "own settings". A right that HERMES does not know gives nothing (CFG-07,
  CFG-14).
- **R2.** A role has a name, rights, a password and a state, enabled or not. What a role may do is its rights and
  those they give (R1); a role that is not enabled, or that does not exist, may do nothing (CFG-07).
- **R3.** The password of a role is kept as a hash and a salt, never as it was typed: PBKDF2 with HMAC-SHA-256,
  a random salt of 16 bytes for each role, and the number of rounds kept with the role, 600,000 for a new
  password (CFG-13).

#### The open mode and the first administrator

- **R4.** Until an enabled role that has "settings and roles" has a password, the application is open: nobody
  signs in and everything is allowed. Every page then shows in the first row of its header the chip "No password",
  with an outline (`application-theme.md` R4, R8), which says "Anyone who reaches this application can do
  everything in it. Set an administrator password." to who points at it and to a screen reader, and is a link to
  the sign-in page (CFG-16). On an encrypted installation, "anyone" is anyone who typed its passphrase in their browser
  (`encryption.md` R16).
- **R5.** While the application is open, the sign-in page asks for a password and its confirmation, and leads back to
  the home page by the link "Go on without a password".
  `POST /login/setup` refuses a password of less than 8 characters ("The password needs 8 characters or more.")
  and two entries that differ ("The two passwords differ."), each with the form again; otherwise it creates the
  role "Admin" with every right, signs in under it and goes to the first page. Once an administrator exists, it
  only goes to the sign-in page (CFG-17). The first administrator, whichever way it is created, takes over what the
  open application answered to the guided tour (`feature-guide.md` R21).

#### Signing in and out

- **R6.** Once an administrator exists, `GET /login` asks for a role, among the enabled ones in the order of
  their names, and its password. `POST /login` with the right password signs in and goes to the first page;
  otherwise it answers 401 with "Incorrect role or password." and the form again, the same for an unknown role,
  a role that is not enabled and a wrong password (CFG-06, CFG-18).
- **R7.** A person stays signed in for 14 days, across restarts of the application, through a cookie that names
  the role and carries a signature made with a secret HERMES draws once and keeps. The cookie is not readable
  by a script and is not sent from another site. It stops being accepted when the role is deleted, disabled or
  given another password (CFG-06).
- **R8.** While somebody is signed in, every page says under its navigation "Signed in as <role>" with a button
  "Sign out". `POST /logout` forgets the cookie and goes to the sign-in page (CFG-18).

#### The gate

- **R9.** Once an administrator exists, every address but the sign-in page, its two forms and the sign-out goes
  to the sign-in page for a request that carries no accepted cookie, whatever its method (CFG-19). A share link
  and the view it opens are the exception (`exports-and-sharing.md` R10, R11). While an encrypted installation is
  locked, nobody signs in: the roles are in the store, which opens with the passphrase (`encryption.md` R2); a
  person signed in before stays so once it is unlocked.
- **R10.** Every address asks for one right, by its path and its method (§ Business rules and data), and an
  address that the table does not name asks for "settings and roles". A request whose role lacks the right is
  answered 403 with "The role <role> cannot do this: it lacks the right "<right>"." and nothing is done (CFG-07,
  CFG-20). The rights of the person go with everything the request does, a synchronisation that outlives it included
  (`dependencies.md` R41), to the write lock of the trackers (`guards.md` R11, `providers.md` R14), and end with it
  (GRD-18). An application without administrator gives every right (R4); what no request started has no role.
- **R11.** The navigation shows every page to everybody. The entry of a page the role may not read is not a link:
  it is greyed, marked as disabled, and says "Needs the right: <right>" (CFG-08). A heading of the navigation
  (`application-theme.md` R4) is greyed the same way only when the role may read none of its pages, and then says
  the right of the first; otherwise it leads to the first of its pages that the role may read.

#### The roles page

- **R12.** `GET /roles`, for "settings and roles", lists the roles in the order of their names, each with its
  rights, one plain chip per right, its state in a chip, outlined when the role is not enabled
  (`application-theme.md` R8, R12), and a form to delete it; under the list, the link to the file of R15, with the
  look of a neutral button. Then come the form of a role, a table "Who can do what" with a row per right and a
  column per role, and the note: "A role restricts this application only. Give a person who must only read a tracker
  token that can only read." (CFG-09, CFG-24).
- **R13.** `POST /roles` creates the role of the name given, or replaces the rights and the password of the role
  that has this name. It needs a name and a password: without one of them it changes nothing and says "A role
  needs a name and a password." A preset chosen in the form gives its rights instead of the boxes ticked; no
  box and no preset give the rights of the reader. A change that would leave no enabled administrator where
  there was one is refused: "The last administrator must keep the right "Settings and roles": nothing was
  changed." The six presets are the reader (the four rights to read and
  "own settings"), the release notes writer, the links editor and the delivery editor (the reader plus the
  right to write of their name), the full editor (the reader plus the links, the work items and the management
  of the project) and the administrator (every right); none is a role until the form creates it (CFG-06,
  CFG-13).
- **R14.** `POST /roles/delete` deletes the role named when the confirmation box is ticked. It refuses to delete
  the last enabled role that has "settings and roles" ("The last administrator cannot be deleted."), and a name
  that is no role changes nothing (CFG-15).
- **R15.** `GET /roles/export.json` answers the roles as a file `roles.json`: for each name, its rights, its
  hash, its salt, its rounds and its state. No password is in it (CFG-11).

#### The roles file

- **R16.** At start, when no role exists and the data folder holds a file `roles.json` (or else the folder of
  the application image, `desktop.md` R7), HERMES takes its roles.
  The file is taken whole or not at all: it must be an object that is not empty; each name not blank; each role
  with a list of rights that is not empty and names only known rights, a hash and a salt in hexadecimal that are
  not empty, rounds of 1 or more when given, and a state that is true or false, enabled when absent; and at
  least one enabled role with "settings and roles". A file that is not taken is said on the error output, with
  its path, and the application starts open. The file is never deleted (CFG-21, CFG-22).
- **R17.** When roles were taken from a file, the roles page says from which file and when (CFG-23).

### Business rules and data

- **The rights** and their keys, as the roles file writes them: `links.read`, `delivery.read`,
  `releaseNotes.read`, `history.read`, `links.write`, `workItems.write`, `project.manage`, `releaseNotes.write`,
  `load.read`, `settings.own`, `settings.admin`.
- **The right of an address** (R10), the first line that matches:

  | Address | Reading (`GET`) | Writing (`POST`) |
  |---|---|---|
  | `/`, `/features` (`feature-guide.md` R1) | none | |
  | `/insights` (`insights.md` R14), and `/insights/answer`, which is only written to | none | `workItems.write` |
  | `/features/tour` (`feature-guide.md` R12) | | none |
  | `/features/tips` (`feature-guide.md` R17) | | none |
  | `/login`, `/login/setup`, `/logout` | none | none |
  | `/unlock` (`encryption.md` R3) | none | none |
  | `/roles` and under | `settings.admin` | `settings.admin` |
  | `/shared/<token>` | none | |
  | `/history` | `history.read` | |
  | `/load` (`machine-learning.md` R33) | `load.read` | |
  | `/learning`, `/learning/training` (`machine-learning.md` R35, R61) | `delivery.read` | |
  | `/settings` | `settings.own` | |
  | `/settings/labels` (`label-words.md` R1) | `settings.admin` | `settings.admin` |
  | `/settings/secrets`, `/settings/menu-entry` (`desktop.md` R5) | | `settings.own` |
  | `/restart`, and `/quit` and `/demo`, which are only written to (`desktop.md` R4, R13, R18) | `settings.own` | `settings.own` |
  | `/links/sync`, `/links/<request>/sync` | | `project.manage` |
  | `/links` and under | `links.read` | `links.write` |
  | `/release-notes` and under | `releaseNotes.read` | `releaseNotes.write` |
  | `/refresh`, `/refresh/history` | | `delivery.read` |
  | `/milestones`, `/themes` and under, `/sync` and under | `delivery.read` | `project.manage` |
  | `/product/people` (`product.md` R74) | | `settings.admin` |
  | `/product/releases/<id>/dates` (`product.md` R68) | | `project.manage` |
  | `/work-items` and under, `/work-items.csv`, `/categorisation` and under, `/to-do` and under, `/report`, `/product` and under | `delivery.read` | `workItems.write` |
  | anything else, as `/protect` and `/settings/passphrase` (`encryption.md` R9, R11), and what changes the learning base: `/learning/forget`, `/learning/save`, `/learning/restore` and under, and what it teaches: `/learning/switch`, `/learning/training/selection`, `/learning/training/contributions` (`machine-learning.md` R1, R8, R44, R67, R68) | `settings.admin` | `settings.admin` |

- **The delivery pages** are those that read the cache of the delivery tracker: the work items, "To do", the
  categorisation, the milestones, the themes, the report and the sync page. Refreshing the cache changes
  nothing in the tracker: it asks for the right to read. "What HERMES sees" reads the cache too, and opens for every
  role: one without that right reads how many insights there are, and none of them (`insights.md` R14).
- **The management of the project** is what changes many work items or the project itself: the milestones, the
  themes, the sync with its dependency run, and the switch of the dry run (`dry-run.md` R4).
- **Closing a work item** is a change of that item, sent by its form: it asks for the work items (`backlog.md` R22).
  Closing a milestone, which counts for the whole project, asks for the management of the project.
- **The roles, the secret of the cookies and the trace of an import** are kept in the local database, as
  settings of the application (`storage.md` R17).

### Errors and edge cases

- **A cookie that was changed**, or signed with another secret: not accepted; the request is one without cookie.
- **A role created without "settings and roles" while the application is open**: it stays open (R4).
- **The administrator's password forgotten**: delete the roles from the local database, or the database; the
  application starts open again. Nothing else resets a password.
- **A form sent from another site** is refused as every form is (`work-queues.md` R34), the sign-in forms
  included.

### Non-functional requirements

- **Security.** A password is compared through its hash in constant time. The answer to a wrong sign-in does not
  say whether the role exists. The cookie is `HttpOnly` and `SameSite=Strict`. Nothing prints a password, a
  hash or the secret.
- **The roles protect the interface only**: a person who holds the token of a tracker does not need HERMES to
  write to it.
- The gate adds no call to a tracker and reads the roles from the local database.

### Success criteria

- R1, R2: the rights each right gives, an unknown key, a role that is not enabled or does not exist
  (`RolesTest.kt::givesTheRightsOfARole`); the fixtures `settings/capabilityMigration.json` and
  `settings/roleCapabilities.json`, replayed but for the cases that name the reference's older rights.
- R1: "load by person" given by no other right (`RolesTest.kt::givesTheRightsOfARole`); an administrator stored before it,
  refused on the page with its entry greyed: `machine-learning.md` § Success criteria, R34.
- R13: "load by person" in no preset but the administrator's (`RolesPagesTest.kt::managesTheRoles`).
- R3: a password checked against its hash, a wrong one, and two hashes of one password that differ
  (`RolesPagesTest.kt::hashesAPassword`).
- R4: the fixture `settings/adminConfigured.json`, replayed (`RolesTest.kt::givesTheRightsOfARole` for the same
  rule); the chip of the open mode on a page, its sentence and its link, and none once an administrator exists
  (`RolesPagesTest.kt::createsTheFirstAdministrator`).
- R5: the link back to HERMES, the two refusals, the role created, the session, and the form gone afterwards
  (`RolesPagesTest.kt::createsTheFirstAdministrator`); the answers to the tour that the first administrator takes over,
  by the test of `feature-guide.md` R21.
- R6, R7, R8: the roles offered, the three wrong sign-ins, the cookie and its flags, a cookie changed, a
  password changed, the line of the role and the sign-out (`RolesPagesTest.kt::signsInAndOut`).
- R9, R10, R11: the pages closed without cookie, a reader refused a form and a page with the sentence of the
  refusal, the greyed entries (`RolesPagesTest.kt::refusesWhatARoleMayNotDo`).
- R10: the right of every address the application serves (`LaunchTest.kt::everyAddressAsksForARight`); the write lock of the
  two trackers, for a role that only writes the links, the administrator and an application without role
  (`RolesPagesTest.kt::givesTheRightsToTheWriteLock`).
- R12 to R15: the page, the rights and the state of a role in chips, one that is not enabled outlined, the file of
  the roles as a neutral button, a role created from a preset, from boxes and from nothing, the two refusals, a role
  replaced, the deletions and the file (`RolesPagesTest.kt::managesTheRoles`).
- R13: the rights of the six presets (`RolesTest.kt::givesTheRightsOfARole`).
- R16: the files refused and the file taken (`RolesTest.kt::readsARolesFile`); the fixture
  `settings/rolesFileValidation.json`, replayed but for the cases that name older rights; the file taken at
  start, an invalid one said, and none taken when a role exists (`RolesPagesTest.kt::takesTheRolesFile`).
- R17: the line of the import (`RolesPagesTest.kt::takesTheRolesFile`).

### Out of scope

- **"My connections"**, where a role enters its tokens (CFG-10): `settings.md` R5. The secrets are those of the
  installation, not of the role: whoever has "own settings" replaces them for everybody.
- **Listening beyond the local machine** is `exports-and-sharing.md` R13, **the share link** its R10 to R12.
- **The older names of the rights**, which the reference still reads (CFG-11, CFG-14): see the decisions.
- **A roles file next to the program** (CFG-21) is `desktop.md` R7; none is built into the program.
- **Enabling and disabling a role from the page**: the reference has no such button either; the state comes
  from a roles file.

## 2. Technical solution

### Design

- `core`, package `roles`, `Roles.kt`: `Permission`, the eleven rights with their keys and what each gives;
  `Role`, as it is kept; `granted`, the rights of a role, and `permissionsOf`, those of a name among the roles
  (R1, R2); `adminConfigured` (R4); `PRESETS` and `READER` (R13); `rolesOfFile`, the roles of a file or `null`
  (R16). All pure.
- `app`, `RoleGate.kt`: `RoleStore`, the roles, the secret and the trace of the import in the local database;
  `hashed` and `RoleStore.verified`, the passwords (R3); the cookie (R7); `permissionFor`, the table of R10;
  `RoleGate`, the Ktor plugin that every call passes (R4, R9, R10), that runs the pages with the `CurrentRole` of the
  write lock and that gives the call its `Viewer`, which
  `pagesNav` reads for the navigation and its line (R4, R8, R11).
- `app`, `RolesPages.kt`: the sign-in pages (R5, R6, R8), the roles page and its forms (R12 to R15, R17), and
  `importRolesFile`, called at launch (R16).

### Data model and migrations

No migration: three settings of the application, under an empty tracker and an empty project, `roles` (the
roles as JSON, by name), `sessionSecret` (32 random bytes in hexadecimal) and `rolesImported` (the path and the
time).

### Interfaces

| Interface | Detail |
|---|---|
| `GET /login`, `POST /login`, `POST /login/setup`, `POST /logout` | Signing in and out (R5, R6, R8). |
| `GET /roles`, `POST /roles`, `POST /roles/delete`, `GET /roles/export.json` | The roles page (R12 to R15). |
| `<data folder>/roles.json` | The roles file read at the first start (R16). |
| Cookie `hermes_session` | `<role>.<signature>`, the role percent-encoded (R7). |

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1, R2 | `Roles.kt` | `RolesTest.kt`, `ConformanceReplayTest.kt` |
| R3 | `RoleGate.kt` | `RolesPagesTest.kt` |
| R4 | `Roles.kt`, `RoleGate.kt` | `RolesTest.kt`, `RolesPagesTest.kt`, `ConformanceReplayTest.kt` |
| R5, R6, R8 | `RolesPages.kt` | `RolesPagesTest.kt` |
| R7, R9, R10, R11 | `RoleGate.kt` | `RolesPagesTest.kt`, `LaunchTest.kt` |
| R12 to R15, R17 | `RolesPages.kt` | `RolesPagesTest.kt` |
| R13 | `Roles.kt` | `RolesTest.kt` |
| R16 | `Roles.kt`, `RolesPages.kt` | `RolesTest.kt`, `RolesPagesTest.kt`, `ConformanceReplayTest.kt` |

### Decisions and pitfalls

- **The open application is a chip of the header** (owner, 2026-12-25, #242, #245): reopens the sentence that R4
  put under the navigation of every page, for the reason and with the alternative of `dry-run.md` (§ Decisions).
  An outline, not amber: an installation on one's own machine is open on purpose, and nothing is to do.
- **PBKDF2, not scrypt.** The reference hashes with scrypt, which the Java platform does not have; PBKDF2 with
  HMAC-SHA-256 is in it, and 600,000 rounds is the count OWASP gives for it. The price: a roles file exported by
  the reference is not read, and each password is typed again at the cutover. Nobody but the owner has a role
  there. The rounds are kept with each role so that the count can rise without breaking a password.
- **The rewrite's own keys for the rights**, in English, and no older name: the reference's older names came
  from its earlier versions, which the rewrite never had. The cases of the fixtures that use them are not
  replayed.
- **An address the table does not name asks for the strongest right**, so that a page added without a line is
  closed, not open; `LaunchTest.kt::everyAddressAsksForARight` lists the right of every address and fails when
  one is added without it.
- **The cookie is signed over the role and its hash**: a new password ends the sessions of the role, with no
  list of sessions to keep.
- **No "Secure" flag on the cookie**: the application speaks HTTP on the local machine. To revisit with the
  sharing.
- **Every sync asks for the management of the project**, the sync of the links included (2026-12-26, #309): it writes on
  both trackers. This reopens the first choice, which left the sync of the links to the right to write the links: with
  the write lock closed (R10), such a role would read the requests and see each of its writes refused.
- **The rights go to the lock in the coroutine context** (2026-12-26, #309): the lock was there from the start, but no
  page said whose request it was, so it let every write pass. The gate is the one place that knows, and a page added
  later has nothing to do.
- **The sign-in page is not served to the gate's own redirection loop**: its three addresses and the sign-out
  ask for no right, signed in or not.
- **A refusal names one right**, the one the address asks for: no address asks for one right among several.
- **"Load by person" is a right that no other gives** (2026-12-30, #223): decision
  [0012](../decisions/0012-machine-learning-across-steering.md) puts what measures people behind a right of its own. A role keeps the
  list of its rights, so an upgrade gives it to nobody, the administrators included: they tick it for themselves, which is an act. The
  administrator created from now on has every right, this one too, as the preset says; the page stays off until the profile turns it on.
  Set aside: to give it with "settings and roles", which would open the page to every administrator without anybody choosing it; and to
  leave it out of the preset, as "every right" would then be wrong.
- **Greyed, never hidden** (owner's decision on CFG-08, `docs/inventory/settings.md`).

### Open questions

None.
