# Encryption at rest

_Role: the passphrase that locks an installation of HERMES: what is encrypted, how HERMES starts locked and is unlocked,
how the passphrase is chosen and changed, how a forgotten one is found again in the system keyring, how an installation
in clear moves to an encrypted one, and how the copies of the learning base and its file on request follow. Files
covered: `Passphrase.kt` of `core/protection/`; `Protection.kt`, `Driver.kt`, `Sealed.kt`, `Rows.kt`, `Encrypting.kt`
and the copies of `LearningCopies.kt` in `storage`; § Design names those of `app`, which are planned. Tests:
`PassphraseTest.kt`, `KeyFileTest.kt`, `EncryptedStoreTest.kt`, `EncryptedCopiesTest.kt`, `MigrationTest.kt`._

Status: approved by the owner on 2026-12-25, not implemented: the keys, the encrypted stores, the copies and the move
of an installation in clear are written and tested in `storage`, and no page uses them yet. Ticket: #227.

Decision: [0015](../decisions/0015-encryption-at-rest.md), accepted.

## 1. Business need

### Problem and goal

HERMES keeps on the machine what it reads from the trackers: the titles and the descriptions of the work items,
their people, their history, and soon their comments. They sit in the files of the data directory: the cache
`hermes.db` (`storage.md` R14), the learning base `learning.db` and its automatic copies (`machine-learning.md`
R41, R42). The directory is readable by its user only, and a running HERMES sends nothing out of the machine
(`machine-learning.md` R3); but the files are in clear. Whoever gets a copy of the directory reads them: a backup
of the home directory sent to a server, a disk taken out of the machine, a session left open on another account
with more rights.

The owner works on data that must not leave the machine in a readable form, and asked on 2026-12-24 that the local
bases be encrypted, the cache included, with a passphrase typed at each start, so that HERMES never depends on the
system keyring to open its data: in the owner's words, a password to enter HERMES. The keyring keeps a copy of
the passphrase, to find it again when it is forgotten.

The goal: a copy of the data directory, taken without the passphrase, gives nothing readable of what the trackers
gave; HERMES asks for the passphrase at each start and never opens by itself; nobody reads a page of an encrypted
installation without having typed a password; and a forgotten passphrase is found again in the system keyring,
which HERMES never needs to work.

### Users and roles

- **The owner of the installation**: chooses the passphrase, types it at each start, changes it, and decides
  whether an installation is encrypted at all. On a shared installation this is the person who starts HERMES on
  the machine; the right "settings and roles" (`roles-permissions.md`) alone does not unlock it.
- **A person who reaches HERMES over the network** (`exports-and-sharing.md` R13): sees that HERMES is locked, and
  cannot unlock it.
- **WALL-E** keeps no data on a machine and is not concerned.

### Requirements

#### Locked and unlocked

- **R1.** When an installation is encrypted and HERMES starts to serve, it starts **locked**: it listens, opens
  none of its stores, reads no tracker, and prints "HERMES <version> is locked at http://127.0.0.1:<port>/unlock
  (profile <name>). Type the passphrase there to unlock it." in place of the line of `skeleton.md` R10.
- **R2.** While HERMES is locked, every page answers the page "Unlock · HERMES" (a redirection to `/unlock`), which
  asks for the passphrase and says where a forgotten one is found (R10); every other request answers 423 and does
  nothing. The style sheet, the script and the fonts of the page are served.
- **R3.** When the passphrase typed on the unlock page is the one of the installation, HERMES opens its stores as a
  start does (`storage.md` R14, `machine-learning.md` R38, R43), is unlocked until it stops, opens the session of
  that browser (R16), and shows the page that was asked. When it is not, HERMES answers "This is not the
  passphrase of this installation.", opens nothing, and makes each try after the third wrong one in a row wait
  5 seconds.
- **R4.** When a passphrase is sent from another machine, to unlock, to choose or to change it, HERMES refuses it
  without reading it: "HERMES is locked: its owner unlocks it on the machine that runs it." A passphrase is only
  typed on the machine itself, where it does not travel on a network.
- **R16.** When an encrypted installation is unlocked and has no role, a browser reads a page only once the
  passphrase was typed in it: any other browser gets the unlock page, where the right passphrase opens its session,
  which lasts until HERMES stops. Once roles exist, the sign-in of the roles is the entry, as today
  (`roles-permissions.md` R6, R7, R9), and the passphrase only unlocks. A share link opens as today
  (`exports-and-sharing.md` R10), once HERMES is unlocked.
- **R5.** When a command of the terminal needs the stores of an encrypted installation (`hermes import`), it asks
  for the passphrase on the terminal, without echo, and stops with code 2 on a wrong one.
- **R6.** HERMES asks for the passphrase at each start and never unlocks itself, even when the system keyring holds
  it (R10). It writes the passphrase nowhere but in that keyring: not in the data directory, the profile, an
  environment variable, a log or an error message; and it writes no key that opens the files without it.

#### What is encrypted

- **R7.** When an installation is encrypted, every file of the data directory that holds what a tracker gave is
  written encrypted, and only so: the cache `hermes.db`, the learning base `learning.db`, a base set aside
  (`machine-learning.md` R43), the automatic copies (R12), and whatever HERMES writes beside them while it works
  (journals, snapshots, files being compressed). An encrypted file that was changed outside HERMES is refused when
  it is read, not read wrong.
- **R8.** When the owner chooses the passphrase of an installation whose data directory holds files in clear,
  HERMES encrypts each of them, checks that each encrypted file opens with the key and holds what the clear one
  held, and only then replaces the clear files; if one step fails, nothing is replaced, no passphrase is kept, and
  the page says which file failed and why. HERMES deletes the clear files it replaced, and says that it cannot
  erase what a backup made earlier, or the disk itself, may still hold of them.

#### The passphrase

- **R9.** When an installation has no passphrase and is not marked "in clear", HERMES serves only the page
  "Protect this installation · HERMES": the owner types a passphrase twice, 12 characters or more, and HERMES
  becomes an encrypted installation (R8), or chooses "Continue without encryption", which HERMES notes in the data
  directory and does not ask again. The settings page offers "Encrypt this installation" to an installation in
  clear, and nothing turns an encrypted installation back to clear.
- **R10.** When a passphrase is chosen (R9), changed (R11), or typed right at an unlock, HERMES makes sure that the
  system keyring holds it (service "HERMES", account "passphrase/<data directory>"), and writes it there when it
  is missing or differs. A forgotten passphrase is read there with the application of the system that shows the
  keyring, which the unlock page says: "Forgotten? The system keyring of this session keeps it, under HERMES,
  passphrase/<data directory>." HERMES shows the passphrase on no page and reads it from the keyring for no other
  purpose than this comparison. When the keyring cannot be written, HERMES works all the same and says on the page
  shown after the unlock: "The system keyring is not available (<its answer>): the passphrase is kept nowhere,
  and a forgotten one cannot be recovered." When neither the person nor the keyring has the passphrase, nothing
  recovers the data: "To start over, stop HERMES and move the directory <data directory> away: the cache is read
  again from the tracker, and the recorded history is lost." HERMES deletes nothing itself while it is locked.
- **R11.** When the owner gives the current passphrase and a new one twice on the settings page ("Change the
  passphrase"), HERMES makes the new one the passphrase of the installation at once, without writing the stores
  again, and replaces the copy of the keyring (R10); the automatic copies made before stay readable. A wrong
  current passphrase changes nothing. The settings page says whether the keyring holds the passphrase, and never
  shows it.
- **R17.** On an encrypted installation, `hermes --check-keyring` (`settings.md` R6) adds the line "passphrase of
  <data directory>: present in the keyring", or "not in the keyring" with what the keyring answered, without
  the passphrase nor its length.

#### Copies, and the file on request

- **R12.** When an installation is encrypted, an automatic copy of the learning base (`machine-learning.md` R42) is
  compressed, then encrypted with the key of the installation, and checked by reading it back; it keeps the size of
  a compressed copy. A data directory copied whole to another machine opens there with the passphrase.
- **R13.** When the administrator asks "Save the base to a file" (`machine-learning.md` R44) on an encrypted
  installation, HERMES asks for a passphrase for the file, typed twice, 12 characters or more, which may be the one of
  the installation and which HERMES keeps nowhere, and answers the file compressed and encrypted with it: the file opens
  on any installation, with that passphrase alone. A restore asks for the passphrase of the file. On an installation in
  clear the file is in clear, as `machine-learning.md` R44 says.

#### What does not change

- **R14.** When HERMES runs its demo (`hermes --demo`), it asks for no passphrase and encrypts nothing: its data is
  synthetic and its store is deleted when it stops.
- **R15.** When an installation is in clear, every behaviour is the one of today: no page of this spec is shown
  but "Encrypt this installation" in the settings, and no file changes.

### Business rules and data

- **An installation** is a data directory. Its protection file `protection.json` says which of three states it is in:
  *undecided* when the file is missing (a new directory, or one that an earlier HERMES filled), *in clear* (the owner
  said so), *encrypted*.
- **The key file** is the protection file of an encrypted installation. It holds what turns the passphrase into the
  key: a random salt, the cost of the derivation, and the key of the installation, itself encrypted by the passphrase.
  It holds nothing that opens the files without the passphrase, and it is needed with it: an encrypted directory whose
  key file is missing cannot be opened by anyone, the keyring's copy of the passphrase included.
- **The key of the installation** is random, made once, and never changes: changing the passphrase encrypts that
  key again and nothing else (R11), which is why the copies made before stay readable.
- **The copy of the keyring** is one entry for each data directory, beside the tokens (`skeleton.md` R8). It is
  there to be read by a person who forgot the passphrase; HERMES compares it at each unlock and never unlocks
  from it, so an installation works the same with no keyring at all, without recovery. HERMES never deletes it.
- **The passphrase** has 12 characters or more, of any kind; HERMES asks nothing else of it and shows no strength
  meter. The page says that length matters more than symbols.
- **The password of entry.** On an encrypted installation nobody reads a page without a password: the passphrase
  while no role exists (R16), the password of a role afterwards. On an installation in clear, the rule of
  `roles-permissions.md` R4 stays: without role, everybody can do everything on the machine itself.
- **The session of a browser** that typed the passphrase is a cookie signed with a secret drawn at each start and
  kept in memory: it ends when HERMES stops, and nothing of it is written.
- **The roles, their passwords and the secret of their cookies** are in the cache (`roles-permissions.md`), so
  encrypted with it: nobody signs in before the unlock, and a person signed in before a restart is still signed in
  after the unlock.
- **Wrong tries**: the first three are answered at once; each next one waits 5 seconds, until a right one or a
  restart. Deriving a key from a passphrase takes about half a second by itself (§ Non-functional requirements).
- **What stays in clear**, on purpose: the profile, which holds settings, names of projects, of labels and of people,
  and no text of a work item; a roles file put in the data directory to be read at the first start
  (`roles-permissions.md` R16); the protection file; the lock file of the running instance (`desktop.md` R3); and what
  a person exports themselves, a PDF, a spreadsheet, a shared page (`exports-and-sharing.md`): an export is made to
  leave.
- **The tokens** stay where they are, in the system keyring or the environment (`skeleton.md` R8; owner,
  2026-12-24): the keyring keeps what reaches the trackers, the passphrase what was read from them.

### Errors and edge cases

- **The key file is missing and the directory holds encrypted files**: HERMES does not offer to choose a
  passphrase over them. It serves a page that says "The data of <data directory> is encrypted and its key file
  protection.json is missing: put the file back from a backup, or move the directory away to start over."
- **The key file is unreadable or of a newer format**: the same page, with what failed; nothing is written.
- **A store that the right key does not open** (a file damaged or changed outside HERMES): the learning base is
  set aside as it is, encrypted (`machine-learning.md` R43); the cache makes HERMES stop with the error of
  `storage.md` R14.
- **HERMES stops while it encrypts an installation** (R8): the clear files are still there and no key file exists;
  what was being written is deleted at the next start, which asks again. Once every file is encrypted and checked,
  replacing those in clear takes an instant; a stop during that instant is finished at the next start, which then
  finds an encrypted installation.
- **A file that cannot be encrypted** (R8): a store or an automatic copy that does not open, as a damaged one.
  Nothing is replaced, and the page names it; the owner deletes it, or goes on without encryption.
- **The keyring holds another passphrase** than the one that just unlocked (a keyring restored, a directory that
  came from another machine): it is replaced (R10).
- **No keyring** (no Secret Service, a session without one): HERMES is chosen a passphrase, locks and unlocks as
  with one; the sentence of R10 is shown after each unlock until a keyring answers.
- **A keyring that is locked** asks for its own password with the dialog of the system; a refusal is "no keyring" for
  that unlock.
- **A command of the terminal on an undecided installation** (`hermes import` before any start) works in clear and
  decides nothing: the first start asks (R9).
- **Two windows unlock at once**: the first right passphrase unlocks; the second finds HERMES unlocked and goes to
  the page asked.
- **The network mode while locked**: the people of the network get the unlock page without its form, with the
  sentence of R4.
- **A scheduled start with the session** (the service of the desktop integration): HERMES starts locked and waits;
  nothing is refreshed until the owner unlocks it.
- **A copy written by an encrypted installation and restored on one in clear**, or the reverse: a restore reads
  what the file is, asks for what opens it, and writes the base as the installation is.

### Non-functional requirements

- **Security**: the files are encrypted with an authenticated cipher and a key of 256 bits; the key is derived
  from the passphrase by a function made slow on purpose, whose cost is kept in the key file so that it can be
  raised later; a passphrase is compared and a key unwrapped without telling a wrong passphrase from a damaged key
  file. Nothing of a passphrase or of a key is logged, whatever level of logging is asked: the driver of the stores
  writes the key it is given at its most verbose level, so HERMES holds that driver's loggers at warnings. The
  algorithms are named in § Design and in decision 0015.
- **What the copy of the keyring costs**, said on the user page: it is as protected as the session. Whoever opens
  the session, or a program that runs in it, can read the passphrase there; and a backup that carries both the
  data directory and the file of the keyring is protected by the password of the session alone.
- **What encryption does not protect**, said on the user page: a session left unlocked; a program that runs as the
  user while HERMES is unlocked; the memory of the machine and its swap; the profile, the exports and the tracker
  itself. Encrypting the disk of the machine stays the first protection; this one covers the copies that leave it.
- **Performance**: unlocking takes less than 2 seconds on the reference machine, the derivation (about 0.4 s)
  included; a page and a refresh of 500 work items are at most 15 % slower than in clear; an automatic copy of a base
  of 100,000 work items is written in less than 10 seconds. Each is measured before the spec says implemented.
- **Size**: an encrypted automatic copy is within 5 % of the compressed copy in clear.
- **i18n and accessibility**: the three pages (protect, unlock, missing key) in English and French, in the suite
  theme, usable at 360 px and with the keyboard alone; the passphrase fields are password fields, with a button
  that shows what is typed.
- **Compatibility**: an installation in clear keeps working unchanged (R15); the format of the key file and of an
  encrypted copy carries a version, and a newer one is refused with a sentence, never guessed.

### Success criteria

- R1, R2: a locked start opens no store, redirects every page and answers 423 to the rest
  (`LockTest.kt::startsLockedAndOpensNothing`, `LockTest.kt::everyPageLeadsToTheUnlockPage`).
- R3: the right passphrase unlocks and shows the page asked; wrong ones open nothing and wait after the third
  (`LockTest.kt::unlocksWithThePassphrase`, `LockTest.kt::slowsDownWrongTries`,
  `PassphraseTest.kt::waitsAfterTheThirdWrongTry`); a passphrase is the same however a keyboard composes its accents
  (`KeyFileTest.kt::aPassphraseIsTheSameHoweverItsAccentsAreTyped`).
- R4: a passphrase sent from another machine is refused unread (`LockTest.kt::refusesAPassphraseFromTheNetwork`).
- R16: without role, a second browser types the passphrase too, and its session ends with HERMES; with roles, the
  sign-in page is the entry and a person signed in before stays so after the unlock; a share link opens
  (`LockTest.kt::everyBrowserTypesThePassphrase`, `LockTest.kt::theRolesStayTheEntryOnceTheyExist`).
- R5: `hermes import` asks on the terminal (`ImportCommandTest.kt::asksForThePassphrase`).
- R6: a start asks for the passphrase even when the keyring holds it; no file, variable nor output holds the
  passphrase or a key that opens the files alone (`LockTest.kt::asksEvenWhenTheKeyringHoldsThePassphrase`,
  `KeyFileTest.kt::holdsNothingThatOpensTheFilesAlone`, `LockTest.kt::printsNothingOfThePassphrase`); the most
  verbose logging shows no key either (`EncryptedStoreTest.kt::logsNoKey`).
- R7: the bytes of each file of the data directory show none of the texts written through HERMES, journals and
  temporary files included; a byte changed in an encrypted file is refused; a store opens with its key and only so
  (`EncryptedStoreTest.kt::noTextIsReadableInAnyFile`, `EncryptedStoreTest.kt::refusesAFileChangedOutside`,
  `EncryptedStoreTest.kt::opensOnlyWithItsKey`).
- R8: an installation in clear is encrypted file by file, each checked; a failure replaces nothing; a stop on the way
  leaves an installation in clear, or is finished at the next start (`MigrationTest.kt::encryptsAnInstallationInClear`,
  `MigrationTest.kt::aFailureReplacesNothing`, `MigrationTest.kt::aStopOnTheWayIsDealtWithAtTheNextStart`).
- R9, R15: the three states; "Continue without encryption" is asked once and changes nothing; a passphrase has 12
  characters or more and is typed twice (`LockTest.kt::asksOnceHowToProtectAnInstallation`,
  `LockTest.kt::anInstallationInClearIsUnchanged`, `KeyFileTest.kt::saysTheStateOfAnInstallation`,
  `PassphraseTest.kt::asksForTwelveCharactersTypedTwice`).
- R10: the keyring holds the passphrase once chosen, and again after an unlock when it was missing or different;
  a keyring that refuses stops nothing and is said; no page shows the passphrase; no route deletes or resets
  anything while locked (`LockTest.kt::keepsACopyInTheKeyring`, `LockTest.kt::worksWithoutAKeyring`,
  `LockTest.kt::deletesNothingWhileLocked`).
- R11: the passphrase changes without rewriting the stores, the older copies still open, and the keyring holds
  the new one (`KeyFileTest.kt::changesThePassphraseAlone`, `LockTest.kt::changingThePassphraseUpdatesTheKeyring`).
- R17: the line of the diagnostic in its two states, without the passphrase nor its length
  (`LaunchTest.kt::checksTheKeyringForThePassphrase`).
- R12: an encrypted copy reads back, has the size of a compressed one, and opens on another machine with the
  directory and the passphrase (`EncryptedCopiesTest.kt::aCopyIsCompressedThenEncrypted`,
  `EncryptedCopiesTest.kt::aDirectoryCopiedWholeOpensElsewhere`).
- R13: the file on request opens with its own passphrase on another installation; a file whose rows are not those
  of a base writes none (`EncryptedCopiesTest.kt::theFileOnRequestOpensWithItsOwnPassphrase`,
  `EncryptedCopiesTest.kt::refusesRowsThatAreNotThoseOfABase`).
- R14: the demo asks nothing (`LaunchTest.kt::theDemoAsksForNoPassphrase`).

### Out of scope / deferred

- **Unlocking from the system keyring, a hardware key, or the session's password**: the owner chose a passphrase
  typed at each start (2026-12-24); the keyring keeps a copy to find it again, and HERMES never opens from it.
- **Showing the passphrase in HERMES**: a page that shows it is an entry without password. The keyring's own
  application shows it, behind the session.
- **A passphrase given by an environment variable or a file**, for a start without a person: it would sit beside
  the data it protects, in the same backups. To reopen if an installation without a person is ever needed.
- **Locking again without stopping, and locking after a time without use**: stopping HERMES locks it (owner,
  2026-12-25).
- **The tokens under the passphrase**: they stay in the system keyring (owner, 2026-12-24).
- **Encrypting the profile and the exports** (§ Business rules and data).
- **Erasing the clear files for good** after R8: no program can promise it on a modern disk or in an older backup.
- **WALL-E**, which keeps nothing.

## 2. Technical solution

### Design

Approved with decision 0015, whose trial of 2026-12-25 ran what follows on the library; the files are named when
they are written.

- **The rules of a passphrase** (`core/protection/Passphrase.kt`, pure): `passphraseProblem`, 12 characters or more,
  counted as a person counts them, and the same twice; `same`, which compares to the end whatever the texts hold;
  `waitBeforeTry`, the wait of R3.
- **Keys** (`storage/Protection.kt`). The passphrase, put in the composed form of Unicode (NFC) so that a keyboard
  that composes its accents otherwise gives the same key, and the salt of the key file give a key by PBKDF2 with
  HMAC-SHA-256, at 1,000,000 iterations (0.4 s on the development machine): `passphraseKey`. That key decrypts, with
  AES-256-GCM, the key of the installation, 256 random bits kept encrypted in the key file; the key of the
  installation gives one key for each use (`InstallationKey.of`: the cache, the learning base, the copies) by
  HMAC-SHA-256 and a label. A wrong passphrase and a damaged key file fail the same authentication
  (`ProtectionFile.unlock` answers no key). Changing the passphrase rewrites the key file alone
  (`ProtectionFile.change`, R11). `ProtectionFile.read` gives the state of an installation, `Protection`: undecided,
  in clear, or encrypted. Everything here is in the JDK.
- **The stores** (`storage/Driver.kt`). SQLite files encrypted page by page by SQLite3 Multiple Ciphers, through the
  JDBC driver `io.github.willena:sqlite-jdbc`, in place of the current one under SQLDelight; cipher
  ChaCha20-Poly1305, which authenticates each page (R7). `LocalStore.open` and `LearningStore.open` receive the raw
  key of their use, never the passphrase: SQLDelight opens a connection for each statement outside a transaction,
  and `storeProperties` gives each one the key. The journals are encrypted by the library with the pages. A wrong
  key and a file that is no base give the same error ("file is not a database"): the key file tells a wrong
  passphrase, and a store that fails with the right key is a damaged one (`machine-learning.md` R43). The driver
  reads the file as soon as a connection opens, where the current one waits for the first statement that needs it.
  `DriverLogs.quiet` holds the driver's loggers at warnings before each connection (R6). `notInClear` tells a file
  that does not begin as a SQLite file in clear does.
- **Moving an installation in clear** (`storage/Encrypting.kt`, R8). `Encrypting.encrypt` writes each file encrypted
  beside the one in clear, under a temporary name, and checks it: a store is copied by SQLite (`VACUUM INTO`, which
  also leaves out the pages that hold what was deleted), the copy encrypted in place with the library's own re-keying
  (`PRAGMA rekey`, which takes the raw key), opened with the key and compared with the clear one by its schema
  version and the rows of each table; an automatic copy is read and written again as an encrypted installation
  writes them; a base set aside, which may not open at all, is sealed as it is, with what SQLite left beside it.
  Only then the key file is written, under a name of its own, the encrypted files take the names of those in
  clear, the files in clear that have no encrypted namesake are deleted, and the key file takes its name, last.
  `Encrypting.recover`, called at each start, deletes what a stop left before the key file was written, so that the
  installation is in clear as before, and finishes the renaming when the stop came after: it needs no key for that.
- **A sealed file** (`storage/Sealed.kt`). What is not a SQLite file is encrypted as a stream: a head (its format,
  and the salt and the cost of the derivation when a passphrase of its own seals it), then blocks of 64 KiB, each
  encrypted with AES-256-GCM under a key of the file alone (HMAC-SHA-256 of the key given and of a random number of
  the head), its rank, and whether it is the last, with the head as associated data. A block changed, moved or
  missing, a file cut at a block, and a wrong key are refused when the block is read (R7).
- **The copies and the file on request** (`storage/Rows.kt`, `LearningCopies.kt`). Encrypted pages do not compress:
  a copy is the content of the base written as a stream of rows (`LearningStore.writeRows`: the schema version,
  then each table with its columns and its rows), compressed with gzip, then sealed with the key of the copies,
  with no clear file on the way (R7, R12): `backups/learning-<day>.rows.gz.enc`. Its check reads the sealed file
  back and counts the rows of each table. `LearningStore.fromRows` writes a base again from such a stream, in clear
  or encrypted as the installation is, at the schema version the stream names; the names of tables and columns it
  reads enter a statement only when the schema has them. The file on request is the same stream sealed under a key
  derived from its own passphrase, with its salt and its cost in its head (R13); its page comes with the file on
  request of `machine-learning.md` R44.
- **The copy of the keyring** (`app`). `Keyring` of `Token.kt`, as for the tokens: `get` to compare after an unlock,
  `set` when it is missing or differs; a `KeyringException` becomes the sentence of R10 and stops nothing.
- **Locked and unlocked** (`app`). `launch` of `Main.kt` starts the server before the stores; a gate answers R2 until
  `POST /unlock` derives the key, opens the stores and installs the pages. The same gate, before the gate of the
  roles, asks the cookie of R16 while no role exists: `hermes_unlocked`, `HttpOnly` and `SameSite=Strict`, signed with
  32 random bytes drawn at the start. The passphrase is read from the form into a character array that is cleared
  after the derivation; the wait of R3 is kept in memory.

### Data model and migrations

The protection file `protection.json` of the data directory, readable by its user only: its format `version` (1),
the `mode` (`clear` or `encrypted`) and, when encrypted, the name of the `derivation` (`PBKDF2WithHmacSHA256`), its
`salt` (16 bytes) and its `cost`, the name of the `wrapping` (`AES-256-GCM`), and the `key` of the installation,
encrypted (a number used once, the key, the authentication tag: 60 bytes), the bytes in hexadecimal. While an
installation is being encrypted, the same file waits as `protection.pending.json`, and the encrypted files as
`<name>.encrypting`. The schemas of the stores do not change.

What an encrypted installation adds to the data directory: `backups/learning-<day>.rows.gz.enc` in place of
`backups/learning-<day>.db.gz`, and `learning-damaged-<day>.db.enc` for a base that was set aside in clear before
the installation was encrypted.

### Interfaces

- `GET /unlock`, `POST /unlock` (R2, R3, R16); `GET /protect`, `POST /protect` (R9), which the settings page of an
  installation in clear links to; `POST /settings/passphrase` (R11), with the right "settings and roles". The three
  forms are accepted from the machine itself only (R4).
- No profile key, no option of the command line and no environment variable.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R3 (the wait, one passphrase one key) | `core/protection/Passphrase.kt`, `storage/Protection.kt` | `PassphraseTest.kt`, `KeyFileTest.kt` |
| R6 (nothing opens without the passphrase, no key in a log) | `Protection.kt`, `Driver.kt` | `KeyFileTest.kt`, `EncryptedStoreTest.kt` |
| R7 | `Driver.kt`, `LocalStore.kt`, `LearningStore.kt`, `Sealed.kt` | `EncryptedStoreTest.kt` |
| R8 | `Encrypting.kt` | `MigrationTest.kt` |
| R9 (the states, the rules of a passphrase) | `Protection.kt`, `Passphrase.kt` | `KeyFileTest.kt`, `PassphraseTest.kt` |
| R11 (the key file alone) | `Protection.kt` | `KeyFileTest.kt` |
| R12 | `Rows.kt`, `Sealed.kt`, `LearningCopies.kt`, `LearningStore.kt` | `EncryptedCopiesTest.kt` |
| R13 (the file and its passphrase) | `Sealed.kt`, `Rows.kt`, `LearningStore.kt` | `EncryptedCopiesTest.kt` |
| R1, R2, R4, R5, R10, R14 to R17, and the pages of R3, R9, R11, R13 | planned | planned (§ Success criteria) |

### Decisions and pitfalls

- **The cache is encrypted with the learning base** (owner, 2026-12-24): it holds the same titles and
  descriptions. Rejected: the learning base alone.
- **A passphrase typed at each start, and nothing that opens without it** (owner, 2026-12-24). Rejected: a key
  generated and kept in the system keyring, which would let HERMES start alone but ties the data to the keyring.
- **HERMES starts locked and serves only an unlock page** (owner, 2026-12-24), which the desktop launcher and a
  start with the session can still show. Rejected: the terminal only.
- **The passphrase is the password of entry** (owner, 2026-12-24: "a password to enter HERMES"). Read as R16:
  unlocking the program is not enough, each browser types it, so that another account of the machine, which
  reaches the local port as well, reads nothing. Once roles exist, their sign-in already is that entry, and a
  second password at each visit was rejected. Confirmed by the owner on 2026-12-25, against two other readings: the
  passphrase at the start only, and the passphrase in every browser even with roles.
- **A forgotten passphrase is found in the system keyring** (owner, 2026-12-24, who first took "no recovery" the
  same day and came back on it): HERMES keeps a copy there, updated when the passphrase changes, and asks for the
  passphrase at each start all the same. It never unlocks from the keyring, so it never depends on it: without a
  keyring it works, without recovery. Rejected: no recovery at all; a recovery key to print, a second secret to
  keep. What the copy costs is in § Non-functional requirements.
- **The copy is checked at each unlock**, not only written when the passphrase is chosen: a keyring emptied, or a
  directory moved to another machine, would otherwise leave an installation without its recovery, unnoticed.
- **HERMES deletes nothing while it is locked**: starting over is moving the directory away, by hand.
- **The tokens stay in the system keyring** (owner, 2026-12-24). Rejected: moving them under the passphrase, which
  would have changed `skeleton.md` R8 and R9 and `settings.md` R5 and R6.
- **Encryption is offered, not imposed** (owner, 2026-12-25): HERMES is free software used by others, and a
  passphrase at each start is a cost that a first try should not pay. Rejected: every installation encrypted, the
  demo aside.
- **HERMES stays unlocked until it stops** (owner, 2026-12-25): stopping it locks it, and what runs in the
  background, the refreshes and the copies, goes on meanwhile. Rejected for now, and deferred: a "Lock" action;
  locking again after a time without use, which would stop the background work too.
- **The key never reaches a log**: the driver writes `pragma key` with the key at its TRACE level (seen in the
  trial of decision 0015). HERMES gives it a key of one use, never the passphrase nor the key of the installation,
  and holds its loggers at warnings before the first connection.

- **A copy is the rows of the base, not its file** (2026-12-25). An encrypted file of SQLite does not compress,
  and decrypting it to compress it would put a file in clear on the disk (R7). The rows are read through the key and
  written straight into the compressed, sealed stream; they also give a base back on an installation in clear or
  on an encrypted one alike, which a file of pages would not. Rejected: the image of the base that SQLite gives in
  memory, whole in memory for each copy, and which only a file in clear turns back into an encrypted base.
- **The copies in clear are written again when an installation is encrypted** (R8), as rows: a copy left in clear in
  `backups/` would hold everything the encrypted base holds.
- **A base set aside is sealed as it is**: it may not open, so it cannot be encrypted as a store; HERMES only keeps
  it for the owner, and reads nothing from it.
- **The key file waits under another name while the files change names**: written last, as the owner's rule of R8
  asks, a stop between the first renaming and the key file would have left encrypted files that no key opens. The
  waiting file is written once everything is encrypted and checked; from there the next start finishes, without
  key.
- **A file that cannot be encrypted stops the encryption** (R8): a damaged copy is not deleted by HERMES nor left
  in clear in an installation that says it is encrypted. The owner deletes it and asks again.
- **One key for each sealed file**, drawn from the key given and a random number of its head: the blocks are then
  numbered from zero in each file with no number used twice under one key.
- **The passphrase is put in the composed form of Unicode before the derivation**: the same passphrase typed on a
  keyboard that sends its accents apart would otherwise be another passphrase.
- **The test of the logs shows the leak before it shows its absence**: `EncryptedStoreTest.kt::logsNoKey` first lets
  the driver speak and finds the key in what it says. The day the driver stops writing it, the test fails with that
  sentence, and the hold can go.

### Open questions

None. The three of 2026-12-24 were settled on 2026-12-25: encryption is offered (R9), HERMES stays unlocked until
it stops (R3, R16), and the library is accepted after its trial (decision 0015).

### Impacts on existing specs

- `skeleton.md` R10: the line printed by a locked start; the stores open at the unlock, not before listening.
- `storage.md` R14: the store opens with the key of an encrypted installation; its error when the key does not open
  it.
- `machine-learning.md` R42 to R44: the copies compressed then encrypted, the file on request with its passphrase,
  the base set aside encrypted; § The automatic copies no longer says that they are not encrypted.
- `settings.md`: "Encrypt this installation" and "Change the passphrase" (R11); the line of the diagnostic of its R6
  (R17); its decision "No file ever holds a secret" holds: the passphrase is in the keyring, and in no file.
- `skeleton.md` R8: the keyring gains the account "passphrase/<data directory>".
- `desktop.md`: the window opens on the unlock page; the service starts locked.
- `roles-permissions.md` R4, R9: on an encrypted installation without role, the passphrase is asked of each browser
  (R16); the roles and the secret of their cookies are read at the unlock.
- `exports-and-sharing.md` R10, R13: a share link waits for the unlock; what the network sees of a locked HERMES.
- `cutover-import.md`: `hermes import` asks for the passphrase.
- `build.md`: the dependency of decision 0015, its licence in the notices.
- `conformance.md`: the fixtures run on an installation in clear, and once on an encrypted one.
- `docs/about/`: the user page on protecting an installation, finding a forgotten passphrase in the keyring, the
  limits, and moving an installation to another machine.
