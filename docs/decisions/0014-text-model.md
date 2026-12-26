# The text model: a static multilingual model, shipped with its source record

Status: superseded by 0017 on 2026-12-26. Issue: #222.

## Context

Decision [0012](0012-machine-learning-across-steering.md), point 3, lets HERMES ship a small pre-trained text model,
offline, to compare the texts of work items, and left the model to choose. The specification
[`machine-learning.md`](../spec/machine-learning.md) kept it as its one open question, with three candidates looked
at on 2026-12-24, each under a licence the AGPL accepts and with French and English among its languages:

- a **static model**, `sentence-transformers/static-similarity-mrl-multilingual-v1` (Apache License 2.0, 50
  languages): a table of 105,879 word pieces by 1,024 dimensions, trained so that its first 512 or 256 dimensions
  stay usable (0.15 % and 0.56 % lost, on its card). A text is the mean of the vectors of its word pieces. Its card
  gives 92 % of the similarity score of `multilingual-e5-small` and says it is made for similarity and
  classification, not for search;
- a **small transformer**, `intfloat/multilingual-e5-small` (MIT) or
  `ibm-granite/granite-embedding-97m-multilingual-r2` (Apache License 2.0), 384 dimensions each: a better score,
  for about 110 MB once quantised, a native runtime to ship, and vectors whose last bits may change from one
  processor to another;
- another static model, `minishlab/potion-multilingual-128M` (MIT): larger, for a lower similarity score.

The owner chose on 2026-12-24 and added two points. The information of the model's page must come with HERMES and
be shown as the source of what is used, so that it stays readable when the page changes or disappears. And the data
that HERMES reads must not leave the machine.

## Decision

1. **The text model is `sentence-transformers/static-similarity-mrl-multilingual-v1`**, cut to its first 256
   dimensions, in half precision: about 54 MB. It runs in common Kotlin without a native runtime, gives the same
   vector to the bit on every machine, and reads a text about a hundred times faster than a transformer.
2. **A transformer is measured only if the static model fails**: when it does not beat the resemblance by words on
   the replay (`machine-learning.md` R32), one of the two transformers is measured the same way, and shipped only
   by a new decision.
3. **The model ships with its source record** (`machine-learning.md` R58): its name and its publisher, the address
   it was fetched from, the exact revision, the day it was fetched, its licence with the licence text, its card as
   published on that day, the dimensions kept and the SHA-256 of the file shipped. HERMES shows the record on the
   learning page from the package alone, and loads no file that does not match it.
4. **Nothing leaves the machine** (`machine-learning.md` R3, confirmed): a running HERMES contacts neither the
   publisher of the model nor any other service. Its only requests are the readings of its connectors; the model,
   its record, the learning base and its copies are local files. The publisher's address is read once, when HERMES
   is packaged, at a pinned revision, and nothing of an installation goes there.

## Changes to earlier decisions

- 0012, point 3, said that a small pre-trained text model "may be shipped": it is now named. Its consequence "the
  installer grows by the size of the text model; the spec bounds it" stands, and the bound goes from 150 MB to
  60 MB.

## Consequences

- The package gains a work under the Apache License 2.0 beside code under the AGPL: the licence text and the
  attribution ship with it, in the source record.
- The resemblance by words stays, as the fallback and as the method the model must beat.
- The texts obey the reproducibility of every learned figure (`machine-learning.md` R16) without a clause of their
  own: no runtime, no processor-dependent arithmetic.
- A new model, or a new revision of this one, is a change of the package and of its record together, never a
  download by an installation.

## Deferred

- Where the file lives between the publisher and the package (an asset of the repository's releases, or the
  publisher's address at the pinned revision), and the build without it: with the specification of the fourth wave
  (#222) and `build.md`.
- The measure of a transformer: only on the failure of point 2.
