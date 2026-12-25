# Encryption at rest: a passphrase, and SQLite files encrypted page by page

Status: accepted on 2026-12-25. Issue: #227.

## Context

HERMES keeps what it reads from the trackers in files of its data directory, in clear: the cache `hermes.db`, the
learning base `learning.db` and its automatic copies. A running HERMES sends nothing out of the machine, but a copy
of the directory, a backup of the home directory for one, carries the texts with it.

The owner asked on 2026-12-24 that the local bases be encrypted, and answered two questions the same day:

- the cache is encrypted too, with the learning base and its copies;
- the key comes from a passphrase typed at start, so that HERMES never depends on the system keyring for its data.

The specification is [`encryption.md`](../spec/encryption.md). This decision records these answers and the three that
followed the same day (points 3 to 5), and what the specification needs beneath them. The facts on the libraries
were read on 2026-12-24 from the projects' own pages, and the library of point 8 was run on 2026-12-25, before the
decision was accepted: § The trial says what was seen.

## Decision

Points 1 to 5 are the owner's, of 2026-12-24. The owner approved the specification on 2026-12-25, with point 6,
with the reading of point 3 (each browser types the passphrase while no role exists), and with HERMES staying
unlocked until it stops; points 7 and 8 were proposed with it, and point 8 was accepted after its trial.

1. **What is encrypted**: every file of the data directory that holds what a tracker gave: the cache, the learning
   base, a base set aside, the automatic copies, and what is written beside them while HERMES works.
2. **The key comes from a passphrase**, typed at each start: a password to enter HERMES. HERMES never unlocks
   itself, and never needs the system keyring to work.
3. **HERMES starts locked and serves only an unlock page**, on the machine itself only, and the passphrase is the
   password of entry: while the installation has no role, each browser types it once per start; once roles exist,
   their sign-in is the entry. Rejected: a prompt on the terminal alone, which the desktop launcher and a start
   with the session cannot answer; unlocking the program for every browser of the machine, which lets another
   account of the machine in.
4. **A forgotten passphrase is found in the system keyring**, where HERMES keeps a copy, checked at each unlock and
   replaced when the passphrase changes in the settings. Without a keyring HERMES works the same, and says that
   nothing then recovers the passphrase. Rejected: no recovery at all, the owner's first answer of the day,
   withdrawn; a recovery key to print, a second secret to keep; showing the passphrase in HERMES, an entry
   without password.
5. **The tokens stay in the system keyring or the environment.** Rejected: moving them under the passphrase.
6. **Encryption is offered to each installation, not imposed.** Rejected: imposing it, which makes a first try
   and every start pay for a need that not every installation has.
7. **The keys.** The passphrase gives a key by PBKDF2 with HMAC-SHA-256, of the JDK, at 1,000,000 iterations (0.4 s
   on the development machine), with a random salt of 16 bytes; that key encrypts, with AES-256-GCM, a random key
   of 256 bits, the key of the installation, kept so in the key file; the key of the installation gives one key
   for each use by HMAC-SHA-256 and a label. The algorithm and its cost are named in the key file, so that they can
   be raised. Rejected for now: Argon2id, which resists dedicated hardware better and is not in the JDK; it would
   add a dependency, and can replace PBKDF2 later without touching the stores.
8. **The stores are SQLite files encrypted page by page by SQLite3 Multiple Ciphers** (MIT), through the JDBC
   driver `io.github.willena:sqlite-jdbc` (Apache License 2.0 and BSD 2-Clause), which takes the place of
   `org.xerial:sqlite-jdbc` under SQLDelight: the same Java package and the same JDBC address. Its default cipher,
   ChaCha20-Poly1305, authenticates each page. HERMES gives it the raw key of point 7, never the passphrase:
   SQLDelight opens a connection for each statement outside a transaction, and a passphrase would be derived again
   each time. The copies and the file on request are not SQLite files: the content of the base as a stream,
   compressed, then encrypted in authenticated blocks with AES-256-GCM of the JDK, since encrypted pages do not
   compress.

## What point 8 costs

- **One maintainer, behind its upstream.** The driver's last release is 3.53.4.0, of 2026-07-26; it embeds
  SQLite3 Multiple Ciphers 2.4.0 while that library is at 2.8.0, and its page says "maintained, but not actively
  developed". What makes this bearable: the file format is that of SQLite3 Multiple Ciphers, documented and read
  by any build of it; and a base can always be written back in clear with its key. Fallbacks, in order: another
  driver over the same library, or building the library into the upstream driver ourselves.
- **It is not the same SQLite build**: foreign keys are on by default, text in double quotes is no longer read as
  a string, LIKE no longer matches a BLOB, and what is deleted is overwritten with zeros. The schemas of HERMES
  declare no foreign key and quote no string so.
- **The driver logs the key at the TRACE level** (its issue 184, fixed upstream, not in the fork): HERMES holds
  the driver's loggers at warnings, and a test reads what the most verbose level prints.
- **Rejected**: encrypting the columns that hold texts, with the JDK alone, which leaves the structure, the
  dates, the numbers and the labels readable and breaks the searches; a base kept in memory and written encrypted
  as a whole after each change, which loses what a crash interrupts and does not fit a large learning base; a
  commercial SQLCipher driver, which is not free software.

## The trial

Run on 2026-12-25 on the development machine (Linux x86_64, JDK 21), with `io.github.willena:sqlite-jdbc` 3.53.4.0
(SQLite 3.53.4, SQLite3 Multiple Ciphers 2.4.0), whose jar matched the checksum its repository publishes.

- **A raw key of 32 bytes** opens a new base encrypted with ChaCha20-Poly1305: the file shows neither the header of
  SQLite nor a title written into it; `user_version` and `quick_check` answer as in clear.
- **A wrong key, or no key**, gives the error of a file that is no base ("file is not a database", SQLite code 26):
  nothing tells the two apart at that level, so the key file is what recognises a wrong passphrase.
- **A snapshot** (`VACUUM INTO`) of an encrypted base is encrypted with the same key.
- **A base in clear** opens without key, as with the current driver, and is refused with one. `PRAGMA rekey` with
  the raw key encrypts it in place, and it then opens with that key and no longer without.
- **The journal** of an open transaction shows no title; **one bit changed** in a page is refused ("database disk
  image is malformed", code 11).
- **Time**, 100,000 rows of the size of a work item (19 MB), clear then encrypted, two runs: written in 156 and
  171 ms against 185 and 209 ms; read whole in 17 and 24 ms against 72 and 108 ms; a snapshot in 42 and 48 ms
  against 163 and 151 ms; 200 connections with one read each in 58 and 47 ms against 74 and 49 ms. The file is
  0.4 % larger.
- **The whole test suite of HERMES** ran with the driver in place of the current one: every test passed but one of
  the learning record, which showed the one difference of behaviour found, and the one that fails on the
  development machine for another reason. The driver reads the file when a connection opens, where the current one
  waits for the first statement that needs it: a refresh whose record fails said so twice, once more for the
  forecasts. The change that brings the driver makes such a refresh record no forecast either.
- **The key in a log**: nothing at the default level; at TRACE the driver writes `pragma key` with the key.
- **Not tried here**: macOS and Windows, whose native libraries are in the jar; the continuous integration builds
  the image and runs the tests on Linux only.

## Changes to earlier decisions

- 0012 and 0013 said that the learning base and its copies stay in the data directory, readable by the user
  alone. They still do; on an encrypted installation they are also unreadable without the passphrase, and the
  copies change format (compressed, then encrypted).

## Consequences

- A dependency changes for every installation, encrypted or not: the notices of the package name it and its
  licences. In clear too, what is deleted from a store is now overwritten in its file.
- An encrypted installation needs a person at each start.
- The copy of the keyring is as protected as the session: a program that runs in it can read the passphrase, and
  a backup that carries both the data directory and the file of the keyring is protected by the password of the
  session alone. The user page says so.
- A passphrase that neither its owner nor the keyring has loses the recorded history; the cache is read again.
- The system keyring keeps what reaches the trackers, the tokens; the passphrase keeps what was read from them.

## Deferred

- Argon2id (point 7); locking again without stopping; a start without a person.
