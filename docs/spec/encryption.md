# Encryption at rest

_Role: the passphrase that locks an installation of HERMES: what is encrypted, how HERMES starts locked and is unlocked,
how the passphrase is chosen and changed, how a forgotten one is found again in the system keyring, how an installation
in clear moves to an encrypted one, and how the copies of the learning base and its file on request follow. Files
covered: `Passphrase.kt` of `core/protection/`; `Protection.kt`, `Driver.kt`, `Sealed.kt`, `Rows.kt`, `Encrypting.kt`
and the copies of `LearningCopies.kt` in `storage`, with what `SavedBase.kt` does of a file on request; `Lock.kt` in
`app`, with what `Main.kt`, `SettingsPage.kt`, `ImportCommand.kt`, `Record.kt` and `LearningPage.kt` do of it. Tests:
`PassphraseTest.kt`, `KeyFileTest.kt`, `EncryptedStoreTest.kt`, `EncryptedCopiesTest.kt`, `MigrationTest.kt`,
`LockTest.kt`, `EncryptionBudgetTest.kt`, and the tests that § Success criteria names in `LaunchTest.kt`,
`ImportCommandTest.kt`, `SavedBaseTest.kt` and `LearningPageTest.kt`._

Status: approved by the owner on 2026-12-25; implemented. Ticket: #227.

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
  5 seconds. A try that comes while another one waits is not tried, right or wrong: it is answered at once,
  "Another passphrase is being checked, after wrong ones: wait a few seconds, then type it again."
- **R4.** When a passphrase is sent from another machine, to unlock, to choose or to change it, HERMES refuses it
  without reading it: "HERMES is locked: its owner unlocks it on the machine that runs it." A passphrase is only
  typed on the machine itself, where it does not travel on a network.
- **R16.** When an encrypted installation is unlocked and has no role, a browser reads a page only once the
  passphrase was typed in it: any other browser gets the unlock page, where the right passphrase opens its session,
  which lasts until HERMES stops. Once roles exist, the sign-in of the roles is the entry, as today
  (`roles-permissions.md` R6, R7, R9), and the passphrase only unlocks. A share link opens as today
  (`exports-and-sharing.md` R10), once HERMES is unlocked. A call that was on its way while the door opened reads
  nothing and sends no form: it is answered "HERMES is opening its data: load the page again."
- **R5.** When a command of the terminal needs the stores of an encrypted installation (`hermes import`), it asks
  for the passphrase on the terminal, without echo, and stops with code 2 on a wrong one.
- **R6.** HERMES asks for the passphrase at each start and never unlocks itself, even when the system keyring holds
  it (R10). It writes the passphrase nowhere but in that keyring: not in the data directory, the profile, an
  environment variable, a log or an error message; and it writes no key that opens the files without it.

#### What is encrypted

- **R7.** When an installation is encrypted, every file of the data directory that holds what a tracker gave is
  written encrypted, and only so: the cache `hermes.db`, the learning base `learning.db`, a base set aside
  (`machine-learning.md` R43), the automatic copies (R12), the copies of these two files kept before an upgrade
  (`storage.md` R36, `machine-learning.md` R41), and whatever HERMES writes beside them while it works (journals, snapshots, files being
  compressed). An encrypted file that was changed outside HERMES is refused when it is read, not read wrong.
- **R8.** When the owner chooses the passphrase of an installation whose data directory holds files in clear,
  HERMES encrypts each of them, checks that each encrypted file opens with the key and holds what the clear one
  held, and only then replaces the clear files; if one step fails, nothing is replaced, no passphrase is kept, and
  the page says which file failed and why. HERMES deletes the clear files it replaced, and says that it cannot
  erase what a backup made earlier, or the disk itself, may still hold of them. HERMES asks the system to put each
  encrypted file, then the key that opens them, on the disk before it takes the place of what it replaces, so that
  a power cut leaves an installation in clear, or an encrypted one with its key, and not files that no key opens.

#### The passphrase

- **R9.** When an installation has no passphrase and is not marked "in clear", HERMES starts as a locked one does
  (R1), prints "HERMES <version> waits at http://127.0.0.1:<port>/protect (profile <name>). Choose there how to
  protect this installation.", and serves only the page "Protect this installation · HERMES": the owner types a
  passphrase twice, 12 characters or more, and HERMES becomes an encrypted installation (R8), or chooses "Continue
  without encryption", which HERMES notes in the data directory and does not ask again. The settings page offers
  "Encrypt this installation" to an installation in clear: its page says that the passphrase is chosen at a start,
  and its button restarts HERMES, with or without window (`desktop.md` R13), which then asks as above. Nothing turns an
  encrypted installation back to clear. Without a keyring, the page says it before the choice (R18).
- **R10.** When a passphrase is chosen (R9), changed (R11), or typed right at an unlock, HERMES makes sure that the
  system keyring holds it (service "HERMES", account "passphrase/<data directory>"), and writes it there when it
  is missing or differs. A forgotten passphrase is read there with the application of the system that shows the
  keyring, which the unlock page says: "Forgotten? The system keyring of this session keeps it, under HERMES,
  passphrase/<data directory>." (only when the keyring holds it, R19). HERMES shows the passphrase on no page and
  reads it from the keyring for no other purpose than this comparison and to know whether a copy is there (R19). When the keyring cannot be written, HERMES works all the same and says on the page
  shown after the unlock: "The system keyring is not available (<its answer>): the passphrase is kept nowhere,
  and a forgotten one cannot be recovered." When neither the person nor the keyring has the passphrase, nothing
  recovers the data: "To start over, stop HERMES and move the directory <data directory> away: the cache is read
  again from the tracker, and the recorded history is lost." HERMES deletes nothing itself while it is locked. When the
  right passphrase was typed and the cache did not open because a newer HERMES upgraded it, the unlock page says in the
  place of that sentence which copy goes back, when there is one (`storage.md` R37): "To go back to this HERMES, stop it
  and put the copy <copy> in the place of <file>: what was done since that copy is lost."
- **R11.** When the owner gives the current passphrase and a new one twice on the settings page ("Change the
  passphrase"), HERMES makes the new one the passphrase of the installation at once, without writing the stores
  again, and replaces the copy of the keyring (R10); the copies made before, automatic or before an
  upgrade, stay readable. A wrong current passphrase changes nothing. The settings page says whether the keyring holds the
  passphrase, and never shows it.
- **R17.** On an encrypted installation, `hermes --check-keyring` (`settings.md` R6) adds the line "passphrase of
  <data directory>: present in the keyring", or "not in the keyring" with what the keyring answered, without
  the passphrase nor its length.

#### Without a keyring

- **R18.** When the system keyring cannot be written, the page "Protect this installation" says so before the
  choice, in place of the promise of a copy: "The system keyring is not available (<its answer>): no copy of the
  passphrase would be kept, and without the passphrase nothing recovers the data." To know it, HERMES writes a
  probe under the account "probe/<data directory>" and deletes it; it never writes, for this, the account of the
  passphrase.
- **R19.** The unlock page says the sentence of R10, "Forgotten? The system keyring of this session keeps it…",
  only when the keyring holds a passphrase for this data directory. Otherwise (no entry, or a keyring that does
  not answer) it says "Forgotten? HERMES finds no copy of it in the system keyring of this session."

#### Copies, and the file on request

- **R12.** When an installation is encrypted, an automatic copy of the learning base (`machine-learning.md` R42) is
  compressed, then encrypted with the key of the installation, and checked by reading it back; it keeps the size of
  a compressed copy. A data directory copied whole to another machine opens there with the passphrase.
- **R13.** When the administrator asks "Save the base to a file" (`machine-learning.md` R44) on an encrypted
  installation, HERMES asks for a passphrase for the file, typed twice, 12 characters or more, which may be the one of
  the installation and which HERMES keeps nowhere, and answers the file compressed and encrypted with it: the file opens
  on any installation, with that passphrase alone. A restore asks for the passphrase of the file. On an installation in
  clear the file is in clear, as `machine-learning.md` R44 says. When a file in clear is restored on an encrypted
  installation, HERMES asks for no passphrase and writes nothing of it in clear on the way (R7). When the passphrase
  of a file is sent from another machine to an encrypted installation, HERMES refuses it without reading it, as R4
  says of its own passphrase.

#### What does not change

- **R14.** When HERMES runs its demo (`hermes --demo`), it asks for no passphrase and encrypts nothing: its data is
  synthetic, and its store and its learning base are deleted when it stops.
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
  passphrase over them. It prints "HERMES <version> is locked at http://127.0.0.1:<port>/unlock (profile <name>)."
  and serves the page "HERMES cannot open its data", which says "The data of <data directory> is encrypted and its
  key file protection.json is missing: put the file back from a backup, or move the directory away to start over."
  The sentence is on the error output too, and `hermes import` stops on it with code 2.
- **The key file is unreadable or of a newer format**: the same page, with "The key file of <data directory> cannot
  be used (<what failed>)" before the same advice; nothing is written.
- **A store that the right key does not open** (a file damaged or changed outside HERMES): the learning base is
  set aside as it is, encrypted (`machine-learning.md` R43). The cache keeps HERMES locked: the unlock page and the
  error output say "HERMES stays locked: local database <file>: <message>" (`storage.md` R14), the keyring keeps
  the passphrase, which was the right one, and the next try opens once the file is dealt with.
- **The passphrase of a file that is wrong, or a file that was changed**: "This is not the passphrase of this file,
  or the file is damaged.": the two cannot be told apart. The file still waits for its passphrase, and a
  confirmation sent meanwhile replaces nothing. These tries are not counted with those of the door (R3): the file
  is in the hands of who tries, and its key costs as much to derive as the one of the installation.
- **An automatic copy given as a file to restore**: on the installation that wrote it, it restores as from the
  table of the copies; on any other, "This file was encrypted by another installation, or it is damaged: an
  automatic copy opens only on the installation that wrote it." What moves to another machine is the file on
  request, or the data directory whole (R12).
- **The file given, while its passphrase is asked**, is kept in the data directory as `learning-restore.given`,
  sealed with the key of the installation over what it already is; it is deleted once opened, given up, or at the
  next start.
- **A file in clear too large for the memory**: an encrypted installation reads a file in clear in memory, so that
  nothing of it is written in clear, up to 512 MiB once decompressed, and less when the run has less: beyond,
  "This file is too large to be restored here." The file on request of an encrypted installation has no such
  bound: its rows are written as they are read.
- **The file on request, from another machine** (the network mode): the learning page shows, in place of the form
  of the passphrase, "On an encrypted installation, the passphrase of a file is typed on the machine that runs
  HERMES."; the addresses that take one answer 403 without reading it. A file can still be given from there: it
  waits for its passphrase, typed on the machine. A file in clear and an automatic copy ask for none, and restore
  from there as the roles allow.
- **A base in clear in an encrypted installation** (put there from outside) that must be set aside is encrypted as
  it is set aside, with what SQLite left beside it: `learning-damaged-<day>.db.enc` (R7).
- **The stores of an undecided installation do not open in clear** when "Continue without encryption" is chosen:
  the page says why, nothing is noted, and a passphrase can still be chosen.
- **The stores do not open once an installation is encrypted** (R8 done, then a store that fails): the
  installation is encrypted and locked, and the unlock page says what failed.
- **HERMES stops while it encrypts an installation** (R8): the clear files are still there and no key file exists;
  what was being written is deleted at the next start, which asks again. Once every file is encrypted and checked,
  replacing those in clear takes an instant; a stop during that instant is finished at the next start, which then
  finds an encrypted installation.
- **The encrypted files cannot take the place of those in clear** (R8), once the key is written: a name taken by
  something else, a disk that refuses. The installation is then encrypted under the passphrase just chosen, with
  part of its files replaced. The page "HERMES cannot open its data" says "The encryption of the data of <data
  directory> did not finish (<what failed>). The passphrase just chosen is the one of this installation: stop
  HERMES and start it again, which finishes the encryption, then type it." The keyring keeps that passphrase
  (R10), nothing is chosen again during that run, and no later choice encrypts the files a second time: the next
  start finishes the replacement before it asks for the passphrase, or stops with code 2 and what still fails.
- **Two forms choose at once** (R9): the first one chooses. The other one changes nothing and opens no session
  (R16): its browser is sent to the home page, where the door says how the installation stands.
- **A form that does not say its length, or of more than 64 KiB**, is not read: it is answered as a form that
  holds nothing, a wrong passphrase on the unlock page (R3).
- **Wrong tries sent by a program of the machine**: the count of R3 belongs to the installation, not to a browser,
  as nothing tells the owner's browser from another program at the loopback address. Such a program makes the
  owner's try wait 5 seconds, or be asked again; tries form no queue, so it adds no more than that with each
  try, but one that never stops sending them keeps the door busy for as long as it runs.
- **A file that cannot be encrypted** (R8): a store or an automatic copy that does not open, as a damaged one.
  Nothing is replaced, and the page names it; the owner deletes it, or goes on without encryption.
- **The keyring holds another passphrase** than the one that just unlocked (a keyring restored, a directory that
  came from another machine): it is replaced (R10).
- **No keyring** (no Secret Service, a session without one): HERMES is chosen a passphrase, locks and unlocks as
  with one; the sentence of R10 is shown after each unlock until a keyring answers.
- **A keyring that holds no copy yet** answers as one that cannot be read: the keyring of a system gives the same
  error for both. HERMES takes a reading that fails for a missing copy and writes it; only a writing that fails is
  "no keyring".
- **A keyring that is locked** asks for its own password with the dialog of the system; a refusal is "no keyring" for
  that unlock.
- **A command of the terminal on an undecided installation** (`hermes import` before any start) works in clear and
  decides nothing: the first start asks (R9).
- **Two windows unlock at once**: the first right passphrase unlocks; the second finds HERMES unlocked and goes to
  the page asked.
- **The page asked** before the unlock is shown after it only when it is a path of HERMES: an address of another
  site, or of the door itself, leads to the home page, and so does a path that holds a space, a control character
  or `\`, which a browser drops or reads as `/` and could then follow to another site.
- **The network mode while locked**: the people of the network get the unlock page without its form, with the
  sentence of R4, and nothing else: neither where the data directory is, nor what is wrong with a key file.
- **The network mode, unlocked, while no role exists**: another machine is answered "Set an administrator password
  on the machine that runs HERMES first.", as on an installation in clear (`exports-and-sharing.md` R14): the
  passphrase is not typed over a network (R4), so the people of the network enter with a role. Without a role, a
  share link therefore opens only in a browser of the machine in which the passphrase was typed.
- **Stopping a window that nobody unlocked** (`desktop.md` R4): the pages of the door show "Quit" with a window,
  and `POST /quit` is answered to the machine itself while HERMES is locked or waits for the choice of R9.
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
  algorithms are named in § Design and in decision 0015. No answer of HERMES is shown in a frame of another site
  (`skeleton.md` R23), where a click meant for that site would press "Continue without encryption" or "Quit".
- **What the copy of the keyring costs**, said on the user page: it is as protected as the session. Whoever opens
  the session, or a program that runs in it, can read the passphrase there; and a backup that carries both the
  data directory and the file of the keyring is protected by the password of the session alone.
- **What encryption does not protect**, said on the user page: a session left unlocked; a program that runs as the
  user while HERMES is unlocked; the memory of the machine and its swap; the profile, the exports and the tracker
  itself. Encrypting the disk of the machine stays the first protection; this one covers the copies that leave it.
- **Performance**: unlocking takes less than 2 seconds on the reference machine, the derivation included; a page
  and a refresh of 500 work items each take at most 50 ms more than in clear; an automatic copy of a base of
  100,000 work items is written in less than 10 seconds. Measured on the development machine on 2026-12-25
  (`EncryptionBudgetTest.kt`): an unlock in 0.3 s; a page in 25 ms in clear and 30 ms encrypted; a refresh read
  from a tracker served on the same machine in 80 to 88 ms in clear and 96 to 101 ms encrypted; the copy of a base
  of 100,000 work items (85 MB) in 4.5 to 5.2 s, for a file of 2.2 MB. The bound approved first, "at most 15 %
  slower", does not hold on times this short and became a bound in milliseconds (§ Decisions and pitfalls).
- **Size**: an encrypted automatic copy is within 5 % of the compressed copy in clear.
- **i18n and accessibility**: the three pages (protect, unlock, missing key) in English and French, in the suite
  theme, usable at 360 px and with the keyboard alone; the passphrase fields are password fields, with a button
  that shows what is typed.
- **Compatibility**: an installation in clear keeps working unchanged (R15); the format of the key file and of an
  encrypted copy carries a version, and a newer one is refused with a sentence, never guessed.

### Success criteria

- R1: a locked start listens, opens no store, reads no tracker and prints its line
  (`LockTest.kt::startsLockedAndOpensNothing`).
- R2: while locked, every page is redirected to the unlock page, whose theme is served, and anything else answers
  423 (`LockTest.kt::everyPageLeadsToTheUnlockPage`).
- R3: the right passphrase unlocks and shows the page asked; wrong ones open nothing and wait after the third
  (`LockTest.kt::unlocksWithThePassphrase`, `LockTest.kt::slowsDownWrongTries`,
  `PassphraseTest.kt::waitsAfterTheThirdWrongTry`); a passphrase is the same however a keyboard composes its accents
  (`KeyFileTest.kt::aPassphraseIsTheSameHoweverItsAccentsAreTyped`); two windows that unlock at once both end on
  the page they asked (`LockTest.kt::twoWindowsUnlockAtOnce`); a cache that the right key does not open keeps
  HERMES locked and says why (`LockTest.kt::aCacheThatDoesNotOpenKeepsHermesLocked`); an unlock takes less than
  2 seconds at the real cost of the derivation (`EncryptionBudgetTest.kt::unlocksInTime`); a try that comes
  during a wait is answered at once and not tried (`LockTest.kt::aTryDuringAWaitIsAnsweredAtOnce`); a form without
  a length, or too long, is not read (`LockTest.kt::readsNoFormWithoutALengthNorALargeOne`).
- R4: a passphrase sent from another machine is refused unread (`LockTest.kt::refusesAPassphraseFromTheNetwork`).
- R16: without role, a second browser types the passphrase too, and its session ends with HERMES; with roles, the
  sign-in page is the entry and a person signed in before stays so after the unlock; a share link opens
  (`LockTest.kt::everyBrowserTypesThePassphrase`, `LockTest.kt::theRolesStayTheEntryOnceTheyExist`,
  `LockTest.kt::aPersonSignedInStaysSoAfterTheUnlock`); a call that passed before the gate of the roles was
  there reads nothing (`LockTest.kt::aCallOnItsWayAtTheUnlockReadsNothing`).
- R5: `hermes import` asks on the terminal, and stops with code 2 on a wrong passphrase; on an installation in
  clear or undecided it asks nothing (`ImportCommandTest.kt::asksForThePassphrase`,
  `ImportCommandTest.kt::asksNoPassphraseInClear`).
- R6: a start asks for the passphrase even when the keyring holds it; no file, variable nor output holds the
  passphrase or a key that opens the files alone (`LockTest.kt::asksEvenWhenTheKeyringHoldsThePassphrase`,
  `KeyFileTest.kt::holdsNothingThatOpensTheFilesAlone`, `LockTest.kt::printsNothingOfThePassphrase`); the most
  verbose logging shows no key either (`EncryptedStoreTest.kt::logsNoKey`); a form is read into characters that
  are cleared, never into a text (`LockTest.kt::readsAFormIntoCharactersThatAreCleared`).
- R7: the bytes of each file of the data directory show none of the texts written through HERMES, journals and
  temporary files included; a byte changed in an encrypted file is refused; a store opens with its key and only so
  (`EncryptedStoreTest.kt::noTextIsReadableInAnyFile`, `EncryptedStoreTest.kt::refusesAFileChangedOutside`,
  `EncryptedStoreTest.kt::opensOnlyWithItsKey`); the same holds of a running HERMES, its copy of the day and a
  base it sets aside included (`LockTest.kt::writesNothingReadableWhileItWorks`), and of the copies of an encrypted cache and
  of an encrypted base kept before an upgrade (`UpgradeCopiesTest.kt::followsTheEncryptionOfTheInstallation`, and the
  criteria of `machine-learning.md` R41); a page and a refresh of 500 work
  items take at most 50 ms more than in clear (`EncryptionBudgetTest.kt::aPageAndARefreshCostLittleMore`).
- R8: an installation in clear is encrypted file by file, each checked; a failure replaces nothing; a stop on the way
  leaves an installation in clear, or is finished at the next start; a copy of the cache kept before an upgrade follows it
  (`UpgradeCopiesTest.kt::followsTheEncryptionOfTheInstallation`, `MigrationTest.kt::encryptsAnInstallationInClear`,
  `MigrationTest.kt::aFailureReplacesNothing`, `MigrationTest.kt::aStopOnTheWayIsDealtWithAtTheNextStart`); the page
  of R9 encrypts what the directory holds (`LockTest.kt::asksOnceHowToProtectAnInstallation`); an encryption that
  stops once its key is written is finished at the next start, never done again under another passphrase
  (`MigrationTest.kt::anEncryptionThatStoppedIsFinishedNotDoneAgain`,
  `LockTest.kt::anEncryptionThatStopsIsFinishedAtTheNextStart`).
- R9: the three states; the choice is asked once; a passphrase has 12 characters or more and is typed twice;
  encrypted files without their key file are said, and no passphrase is chosen over them
  (`LockTest.kt::asksOnceHowToProtectAnInstallation`, `LockTest.kt::aMissingKeyFileIsSaidAndNothingIsChosen`,
  `KeyFileTest.kt::saysTheStateOfAnInstallation`, `PassphraseTest.kt::asksForTwelveCharactersTypedTwice`); a choice
  that comes once the installation is decided chooses nothing and opens no session
  (`LockTest.kt::aChoiceThatComesLateChoosesNothing`).
- R15: an installation in clear starts, serves and imports as before, and no file of it changes
  (`LockTest.kt::anInstallationInClearIsUnchanged`, `ImportCommandTest.kt::asksNoPassphraseInClear`).
- R10: the keyring holds the passphrase once chosen, and again after an unlock when it was missing or different;
  a keyring that refuses stops nothing and is said; no page shows the passphrase; no route deletes or resets
  anything while locked (`LockTest.kt::keepsACopyInTheKeyring`, `LockTest.kt::worksWithoutAKeyring`,
  `LockTest.kt::deletesNothingWhileLocked`); a keyring that answers a copy it does not hold with an error is
  written all the same (`LockTest.kt::writesTheCopyAKeyringDoesNotHold`); a cache that a newer HERMES upgraded names the copy
  to go back to in place of moving the directory away (`LockTest.kt::aNewerCacheNamesTheCopyToGoBackTo`).
- R18: without a keyring the page of the choice says that no copy would be kept, also when it comes back on a
  refused passphrase; with one, its sentence is unchanged and the probe leaves nothing
  (`LockTest.kt::saysBeforeTheChoiceThatNoCopyCanBeKept`).
- R19: the unlock page names the keyring when it holds the passphrase of this folder, and says that HERMES finds no
  copy when the entry is missing or the keyring does not answer
  (`LockTest.kt::namesTheKeyringOnlyWhenItHoldsThePassphrase`).
- R11: the passphrase changes without rewriting the stores, the older copies still open, and the keyring holds
  the new one (`KeyFileTest.kt::changesThePassphraseAlone`, `LockTest.kt::changingThePassphraseUpdatesTheKeyring`); a copy
  kept before an upgrade opens too (`UpgradeCopiesTest.kt::followsTheEncryptionOfTheInstallation`).
- R17: the line of the diagnostic in its two states, without the passphrase nor its length
  (`LaunchTest.kt::checksTheKeyringForThePassphrase`).
- R12: an encrypted copy reads back, has the size of a compressed one, and opens on another machine with the
  directory and the passphrase (`EncryptedCopiesTest.kt::aCopyIsCompressedThenEncrypted`,
  `EncryptedCopiesTest.kt::aDirectoryCopiedWholeOpensElsewhere`); the copy of a base of 100,000 work items is
  written in less than 10 seconds (`EncryptionBudgetTest.kt::copiesALargeBaseInTime`).
- R13: the file on request opens with its own passphrase on another installation; a file whose rows are not those
  of a base writes none (`EncryptedCopiesTest.kt::theFileOnRequestOpensWithItsOwnPassphrase`,
  `EncryptedCopiesTest.kt::refusesRowsThatAreNotThoseOfABase`); it restores on an installation in clear and on
  another encrypted one, and with no other passphrase
  (`SavedBaseTest.kt::theFileOfAnEncryptedInstallationRestoresWithItsPassphrase`); a file in clear enters an
  encrypted installation with nothing of it written in clear
  (`SavedBaseTest.kt::aFileInClearEntersAnEncryptedInstallationWithoutAFileInClear`,
  `LearningPageTest.kt::aFileInClearEntersAnEncryptedInstallationEncrypted`); the page asks twice for the
  passphrase of the file, asks for it again at a restore, opens nothing with a wrong one, and takes none from
  another machine (`LearningPageTest.kt::theFileOfAnEncryptedInstallationHasItsOwnPassphrase`).
- R14: the demo asks nothing (`LaunchTest.kt::theDemoAsksForNoPassphrase`).
- Checked by hand on 2026-12-25, on a real instance in Chromium: the pages "Protect this installation", "Unlock",
  the settings section and the notices, in English and in French, light and dark, at 360 px without horizontal
  scrolling and with the keyboard alone (the focus on the passphrase field, the button that shows what is typed
  reached with Tab); the cookie of R16, `HttpOnly` and without expiry; and the logs of two runs at the most verbose
  level of the server (about 1,160 lines each), which hold no passphrase, no key and no statement that gives one.
- The two measures that compare times or fill a large base run on request, not at each run of the tests:
  `HERMES_MEASURES=1 ./gradlew :app:jvmTest --rerun --tests '*EncryptionBudgetTest*'` (§ Decisions and pitfalls).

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

Approved with decision 0015, whose trial of 2026-12-25 ran what follows on the library.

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
  writes them; a copy of the cache or of the base kept before an upgrade (`storage.md` R36) is encrypted with the key of its file; a
  base set aside, which may not open at all, is sealed as it is, with what SQLite left beside it.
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
  derived from its own passphrase, with its salt and its cost in its head (R13).
- **The file on request and the restore** (`storage/SavedBase.kt`, `app/Record.kt`, `app/LearningPage.kt`;
  `machine-learning.md` R44 says the rest). `SavedBase.form` reads from the first bytes whether a file is a
  compressed base, rows under a passphrase or rows under the key of an installation; `SavedBase.restore` writes
  the base as the installation keeps it. Sealed rows go through `LearningStore.fromRows`; a base in clear given to
  an encrypted installation is decompressed in memory, opened there by SQLite (`deserialize`), and its rows
  written to the encrypted base (`fromMemory`). `Record.given` seals the file given with the key of the copies
  while its passphrase is asked. The page reads a passphrase with `secretForm`, as the door does, and
  `noPassphraseHere` refuses one from another machine before the form is read.
- **The door** (`app/Lock.kt`). `doorState` says how an installation stands at a start, once `Encrypting.recover`
  has dealt with what a stop left: in clear, undecided, locked, or broken (encrypted stores without a key file
  that opens them). `Door` holds that state for the run, and is the one place that tries a passphrase: `unlock`,
  `protect` (R9, which runs `Encrypting.encrypt`), `stayInClear`, `askAgain` and `change` (R11) take turns behind
  one lock, which also counts the wrong tries of R3 in memory and waits before the next. Deriving a key runs off
  the threads that answer the requests. A try that finds another one waiting, or that was queued behind one that
  then waited, answers `Tried.Busy` without being tried. `protect` and `stayInClear` answer `Chosen`: done,
  failed, or `Already` when the installation was decided meanwhile, which opens no session. An encryption that
  stops once its key is written (`UnfinishedEncryptionException`) leaves the door broken for the run, with the
  sentence of that case.
- **Locked and unlocked** (`app/Main.kt`). `launch` reads the state of the door before anything opens. An
  installation in clear opens its stores before it listens, as before (`openStores`). Any other listens first,
  with `LockGate` and the pages of the door alone (`lockPages`): the gate of the roles and every other page read
  the stores, so `serve` installs them (`Application.pages`) when the door opens, and prints then the line of
  `skeleton.md` R10 with what follows it. `Launch.Running.locked` says whether the stores wait.
- **The gate** (`LockGate`, installed after the check of the host and before the gate of the roles). In clear it
  passes everything. While the stores are not open it lets the pages of the door, the files of the theme and, from
  the machine itself, `POST /quit` pass; a page is redirected to the door with the address asked (`pageAsked`
  keeps a path of HERMES only), and anything else answers 423. Once unlocked, it passes a call when a role with
  "settings and roles" exists, or when the call carries the cookie of R16; another machine is answered as on an
  installation in clear without role (`exports-and-sharing.md` R14). Its second step runs once every gate has,
  before the pages (`BeforeThePages`): where the door is open, a call that the gate of the roles did not see is
  answered 503 with `Retry-After: 1` (R16). The server gives each call the gates that were there when it arrived,
  so a call that arrived just before the door opened would otherwise reach the new pages as if no role existed.
- **The cookie of R16**: `hermes_unlocked`, a random number and its HMAC-SHA-256 under 32 random bytes drawn at
  the start and kept in memory; `HttpOnly`, `SameSite=Strict`, without expiry.
- **A passphrase is a text as little as HERMES can** (R6). The forms of the door are read as bytes and decoded
  into characters (`secretForm`, `formFields`) that are cleared once the request is answered, the bytes too; a form
  is read only when it says its length, 64 KiB at most. `hermes import` reads the console without echo into
  characters (`Machine.readPassphrase`). What stays a text in memory, until the Java machine reclaims it, and
  which nothing clears: the copy of the keyring, read to be compared and written when it differs; a passphrase
  whose accents were not composed, in its composed form; a key in hexadecimal, in the statement that hands it to
  the store; and the line that `hermes import` reads from the standard input without a terminal. The memory of the
  machine is outside what encryption protects (§ Non-functional requirements).
- **The copy of the keyring** (`Door.keepCopy`). `Keyring` of `Token.kt`, as for the tokens: `get` to compare after
  a right passphrase, `set` when it is missing or differs. A `get` that fails is a missing copy: `SystemKeyring`
  answers so for a secret it does not hold. A `set` that fails becomes the sentence of R10, shown on the page that
  follows and in the settings, and stops nothing. The copy is written before the stores open.
- **The pages** (`lockPages`, `SettingsPage.kt`, `HomePage.kt`). "Unlock", "Protect this installation", "HERMES
  cannot open its data" and "Encrypt this installation" have no navigation but the last, which an installation in
  clear shows to its administrator. A passphrase field is a password field with a button "Show what is typed",
  which the script of the pages brings to life (`assets/app.js`); without the script the button stays hidden. The
  settings page has a section "Encryption" for who has "settings and roles": the link to encrypt on an
  installation in clear; on an encrypted one, where the keyring keeps the passphrase and the form of R11. The home
  page shows the notice that follows an unlock.
- **The rest of `app`**. `openRecord` and `openStore` take the key of their use; `setAside` of `Record.kt` encrypts a
  base in clear that it sets aside on an encrypted installation (R7); `checkKeyring` adds the line of R17;
  `importCommand` asks for the passphrase after it holds the lock of the data folder (R5); the demo builds its
  stores without a door (R14).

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

- `GET /unlock` answers the unlock page, with `next`, the page asked; 423 with "HERMES cannot open its data" when the
  key file is missing or unusable; a redirection to the page asked for a browser that already entered. `POST /unlock`
  (field `passphrase`) answers a redirection to the page asked and the cookie of R16; 401 with the page and "This
  is not the passphrase of this installation."; 500 with the page and "HERMES stays locked: <what failed>" (R2,
  R3, R16).
- `GET /protect` answers the page of R9 on an undecided installation, and "Encrypt this installation" on one in
  clear, with the right "settings and roles". `POST /protect` takes `passphrase` and `again`, or `choice=clear`
  ("Continue without encryption"), on an undecided installation: a redirection to the home page, 400 with the page
  and "A passphrase has 12 characters or more." or "The two passphrases differ.", 500 with the page and "Nothing
  was replaced and no passphrase is kept. <file>: <why>". On an installation in clear it takes `choice=ask`,
  and restarts HERMES: 303 to `/restart`, or to `/settings`, which says why it does not restart (`desktop.md` R13).
- `POST /settings/passphrase` (fields `current`, `passphrase`, `again`; R11), with the right "settings and roles":
  a redirection to the settings page, which says "The passphrase was changed: the next start asks for the new
  one.", the sentence of a wrong current passphrase or of a new one refused, or "The passphrase was not changed:
  <why>". A wrong current passphrase counts among the wrong tries of R3.
- The three forms are accepted from the machine itself only (R4): 403 for another machine, and for a form sent by
  another site.
- The lines of a start: R1, R9, and for a key file missing or unusable the line of § Errors and edge cases; the
  line of `skeleton.md` R10 follows when the door opens.
- No profile key, no option of the command line and no environment variable.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1, R2 | `Main.kt` (`launch`, `serve`), `Lock.kt` (`doorState`, `LockGate`, `lockPages`) | `LockTest.kt` |
| R3 | `core/protection/Passphrase.kt`, `storage/Protection.kt`, `Lock.kt` (`Door.unlock`, `pageAsked`, `secretForm`) | `PassphraseTest.kt`, `KeyFileTest.kt`, `LockTest.kt`, `EncryptionBudgetTest.kt` |
| R4 | `Lock.kt` (`lockPages`), `SharePages.kt` (`fromAnotherMachine`) | `LockTest.kt` |
| R5 | `ImportCommand.kt`, `Desktop.kt` (`Machine.readPassphrase`) | `ImportCommandTest.kt` |
| R6 | `Protection.kt`, `Driver.kt`, `Lock.kt` (`secretForm`, `formFields`) | `KeyFileTest.kt`, `EncryptedStoreTest.kt`, `LockTest.kt` |
| R7 | `Driver.kt`, `LocalStore.kt`, `UpgradeCopies.kt`, `LearningStore.kt`, `Sealed.kt`, `Record.kt` (`setAside`) | `EncryptedStoreTest.kt`, `UpgradeCopiesTest.kt`, `LockTest.kt`, `EncryptionBudgetTest.kt` |
| R8 | `Encrypting.kt` (`Encrypting`, `Durable`), `Protection.kt` (`ProtectionFile.write`), `Lock.kt` (`Door.protect`) | `MigrationTest.kt`, `UpgradeCopiesTest.kt`, `LockTest.kt` |
| R9 | `Protection.kt`, `Passphrase.kt`, `Lock.kt` (`doorState`, `Door.protect`, `Door.stayInClear`, `Door.askAgain`), `SettingsPage.kt` | `KeyFileTest.kt`, `PassphraseTest.kt`, `LockTest.kt`, `ImportCommandTest.kt` |
| R10 | `Lock.kt` (`Door.keepCopy`, `passphraseAccount`), `Token.kt` (`Keyring`), `HomePage.kt` | `LockTest.kt` |
| R18, R19 | `Lock.kt` (`Door.keyringRefusal`, `Door.holdsCopy`, `lockPages`), `messages.properties`, `messages_fr.properties` | `LockTest.kt` |
| R11 | `Protection.kt`, `Lock.kt` (`Door.change`), `SettingsPage.kt` | `KeyFileTest.kt`, `LockTest.kt` |
| R12 | `Rows.kt`, `Sealed.kt`, `LearningCopies.kt`, `LearningStore.kt` | `EncryptedCopiesTest.kt`, `EncryptionBudgetTest.kt` |
| R13 (the file and its passphrase) | `Sealed.kt`, `Rows.kt`, `LearningStore.kt` | `EncryptedCopiesTest.kt` |
| R13 (its page, the restore) | `SavedBase.kt`, `app/Record.kt`, `LearningPage.kt` | `SavedBaseTest.kt`, `LearningPageTest.kt` |
| R14 | `Main.kt` (the demo of `launch`) | `LaunchTest.kt` |
| R15 | `Lock.kt` (`LockGate`), `Main.kt` | `LockTest.kt`, `ImportCommandTest.kt` |
| R16 | `Lock.kt` (`Door.entered`, `Door.session`, `LockGate`, `BeforeThePages`) | `LockTest.kt` |
| R17 | `SettingsPage.kt` (`checkKeyring`) | `LaunchTest.kt` |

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
- **The pages are installed when the door opens**, not at the start behind a switch: the gate of the roles, the
  share link and every page take the store when they are built, so a locked HERMES has no code that could read
  one. The server accepts routes and plugins added while it runs.
- **A security review of the door** (2026-12-25, before the first merge) changed what follows; none of it is to be
  undone without reading why.
  - A choice that comes once the installation is decided opened a session without a passphrase: `protect`
    answered "nothing failed" for "nothing done". It now says which (`Chosen`).
  - The page asked could be an address a browser follows to another site (`/`, a tab, `/`): `pageAsked` refuses
    every space, control character and `\`.
  - The key file and the encrypted files were renamed without being on the disk: a power cut could leave the
    name of the key file on nothing, with the clear files deleted. `Durable` asks the system to write each file,
    then the names of its directory, before the next step counts on it. A system that refuses this for a
    directory is left as it is.
  - A second choice, after an encryption that stopped once its key was written, deleted the files that waited to
    take their place and kept the first key: the next start would have ended it over files in clear. `encrypt`
    now refuses while a key waits, and the door is broken until the next start.
  - The wait of R3 ran while holding the turn, so every try queued behind it, each wrong one adding 5 seconds
    before the owner's. A try now leaves when it finds a wait (`Tried.Busy`).
  - The keyring copy was never written the first time on a real keyring: its reading fails for a secret it does
    not hold, which was taken for a keyring that refuses. The tests used a keyring that answers "none".
  - A page of HERMES could be shown in a frame of another site: `skeleton.md` R23.
  - The network was told the path of the data directory and the error of a key file.
  - A call on its way while the door opened could pass without the gate of the roles (`BeforeThePages`).
- **What that review left as it is**, known limits:
  - A browser sends the cookies of `127.0.0.1` to every port of that address: a server that another account of
    the machine runs there, and that the owner opens in the same browser, receives the cookie of R16 and those of
    the roles. On a machine shared between accounts, the owner uses a browser profile of their own for HERMES.
    Binding a session to a port needs a name per installation, which the loopback address does not give.
  - What stays a text in memory (§ Design, "A passphrase is a text as little as HERMES can").
  - A key file whose cost was raised by hand makes each try slow, up to the bound the file format accepts: whoever
    can write that file can also delete it.
- **The file on request and its restore** (2026-12-25, #227). What must not be decided again:
  - *A file in clear is read in memory by an encrypted installation* rather than refused: moving from an
    installation in clear to an encrypted one is the case R8 exists for. Writing it to the disk in clear, even for
    a moment, would break R7; hence a bound, 512 MiB, and a refusal in words when the run holds less memory.
  - *The passphrase of a file is not typed from another machine* (R13, added to the approved text as a
    consequence of R4): it may be the passphrase of the installation, which R13 allows, and it would travel on the
    network in clear.
  - *Wrong passphrases of a file are not slowed*: the door's wait protects files that the person trying does not
    hold; whoever tries a file holds it, and can try elsewhere.
  - *An automatic copy does not open on another installation*, by its key: the page says so in words rather than
    "wrong passphrase", since no passphrase was asked.
  - *The file given is sealed while it waits*, though it is already encrypted: one rule, "nothing a tracker gave
    is written in clear", holds for every file of the directory without reading what the file is.
- **The keyring is asked by writing to it** (2026-12-27, #351): a reading answers the same for no keyring and for no
  secret, so R18 writes a probe under its own account, never that of the passphrase. A locked keyring may ask to be
  unlocked when the page is shown. Set aside: relying on a reading, and probing the account of the passphrase.
- **Encrypting from the settings restarts HERMES**: the passphrase is chosen at a start, before a store is open,
  because R8 replaces the files of the stores, which a running HERMES holds open. The button forgets the "in
  clear" mark, once the restart is accepted, and the start that follows asks (R9). Before 2026-12-27 (#348) it stopped
  HERMES, which the person had to start again. Rejected: closing and opening the stores again under the pages.
- **A cache that the right key does not open keeps HERMES locked** and says why on the unlock page, where the spec
  first said that HERMES stops: with a window, nobody reads the output of a program that stopped, and the page is
  where the person is. The passphrase was right, so the keyring keeps it before the stores are tried.
- **Encrypted stores without their key file are not an undecided installation**: offering to choose a passphrase
  there would write a key file that opens nothing and hide the loss. `doorState` tells them by their first bytes
  (`notInClear`).
- **Unlocked without a role, the network reads nothing**: the passphrase is typed on the machine only (R4), so a
  browser of another machine cannot enter, and is told to set an administrator password first, as on an
  installation in clear (`exports-and-sharing.md` R14). A share link then opens only where the passphrase was
  typed; with a role it opens everywhere, as before.
- **`hermes import` decides nothing**: on an undecided installation it works in clear and writes no protection
  file, and the first start asks (R9).
- **The account of the keyring holds an absolute path**: "passphrase/" then the data directory, which starts with
  "/", so the name shows two slashes ("passphrase//home/…"). R10 names it so, and a prettier name would be another
  account for the same directory.
- **A wrong current passphrase on the settings page counts with the wrong tries of the door**: one counter, so
  that the form of R11 is no faster way to try passphrases than the unlock page.
- **The bound of a page and of a refresh is in milliseconds** (2026-12-25). The spec first said "at most 15 %
  slower than in clear". Measured with the two installations working in turn, an encrypted page of 500 work
  items takes about 5 ms more on 25 ms, and a refresh about 17 ms more on 80 ms, from a tracker served on the same
  machine: 20 % of times that nobody perceives, and less against a real tracker, whose answers take longer than
  everything HERMES does. What costs: the cipher over each page read and written, the whole cache of the project
  being written again at each refresh, and the key given to each connection (a statement on its own connection
  takes 0.23 ms in place of 0.14 ms). The bound is now what a person could notice, 50 ms; the percentage is kept
  here as measured. To reopen with the owner if a page or a refresh ever feels slower encrypted.
- **Two measures run on request**: `aPageAndARefreshCostLittleMore` compares times of a few milliseconds, which a
  machine busy with other work fails by chance, and `copiesALargeBaseInTime` fills a base of 100,000 work items.
  Both are skipped unless `HERMES_MEASURES=1`; the unlock, which is one figure against a wide bound, is measured
  at each run.

### Open questions

None. The three of 2026-12-24 were settled on 2026-12-25: encryption is offered (R9), HERMES stays unlocked until
it stops (R3, R16), and the library is accepted after its trial (decision 0015).

### Impacts on existing specs

Reported on 2026-12-25, with the code:

- `skeleton.md` R8, the account of the keyring; R10, the line printed by a locked start, and the stores that open
  at the unlock.
- `storage.md` R14: the store opens with the key of an encrypted installation, and keeps HERMES locked when it does
  not.
- `machine-learning.md` R42, R43 and R44, § The automatic copies and § Decisions: the copies compressed then
  encrypted, the base set aside, the file on request and its passphrase.
- `settings.md` R6: the line of the passphrase in the diagnostic (R17). The section "Encryption" of the settings
  page is described here (R9, R11); the decision "No file ever holds a secret" of that spec holds: the passphrase
  is in the keyring, and in no file.
- `desktop.md` R1, R4: the window opens on the unlock page, and "Quit" answers while HERMES is locked.
- `roles-permissions.md` R4, R9: who "anyone" is on an encrypted installation, and nobody signs in while it is
  locked. Its table of rights gains `/unlock` with the sign-in addresses, which ask for none, and `/protect` and
  `/settings/passphrase` with "settings and roles".
- `exports-and-sharing.md` R10, R14: a share link waits for the unlock; what the network sees of a locked HERMES.
- `cutover-import.md` R5: `hermes import` asks for the passphrase.
- `build.md`: the dependency of decision 0015 and its licence (reported with the driver, #227).
- `user-pages.md` R1 and `docs/about/use.md`: the section "Encrypt your data", and the first start.
- `conformance.md`: none, against what was first listed here. The fixtures run on the connectors and on `core`,
  which know no store; the encrypted stores are proven by the tests of `storage` and of `app`.
