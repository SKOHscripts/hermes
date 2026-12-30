# The resemblance of texts: by words first, a small model adjusted on the installation, other models on request

Status: accepted on 2026-12-26. Issue: #222.

It replaces decision [0014](0014-text-model.md), whose points 1 and 2 did not hold when they were measured. Its
points 3 and 4 are kept, one part of the fourth reopened (§ Changes to earlier decisions).

**Amended on 2026-12-30** (#222; the figures are in [`machine-learning.md`](../spec/machine-learning.md), § Decisions and pitfalls):

- **The training starts without a pack** (points 2 and 3, and "Set aside"). Measured for the values suggested on a work item, and no longer for the links alone, vectors trained from nothing on the project give 27.4
  good themes for 100 work items, against 19.4 by the words: +42 % [15; 103], right 85 % of the time, on 19 public projects. This start was tried after the projects of the measure had been opened; its own rule was written before its
  figures were read. It serves the suggested values, never the search. The pack "Adjusted on your history", a second start of the same training, is withdrawn: see below.
- **The two transformers are withdrawn, with the native runtime** (points 3 and 6). In English, one of them passes the letter of point 6 for the type: 59.8 good suggestions of 100 against 55.4, +8 % [2; 20]. It costs a native runtime
  for each system, 0.7 GB of memory and bits that may change with the processor.
- **The pack "Adjusted on your history" is withdrawn** (owner, 2026-12-30: its gain is too small; points 2 to 5, and "The release workflow publishes the packs" of § Consequences). HERMES offers nothing to download.
  - *What a person would see*: for 100 new work items, 0.3 more known duplicate and 0.9 more known link in the five lines of the search. The search across two trackers, the use that would need it most, was never measured.
  - *What it would cost*, in Kotlin, on one thread, for 2,293, 10,178 and 50,000 work items of public projects: 8 to 18 s for one adjusting on the 5,000 latest, up to 5 times more with a gate as in point 5, and 3.7 to 6.6 MB in the
    base; about 4 ms more for a search that takes 16 to 48 ms; 0.3 s and 7 MB of memory to open the file. A gate for the search is not designed.
  - *The licences*, read on 2026-12-30: the [card of the model](https://huggingface.co/minishlab/blink-multilingual-64M) says MIT for the vectors and the tokenizer, without a licence file nor a copyright line. The same card names mMARCO
    among its training pairs, a translation of MS MARCO, whose [terms](https://microsoft.github.io/msmarco/) say "non-commercial research purposes only". Whether HERMES may publish these vectors was not settled, as the pack is refused for its gain.
  - *How it would have been published*: by hand, once, in a release of its own, tag `pack-history-1`, marked as a pre-release and never as the latest, since the installation lines of the user guide read `releases/latest/download`;
    `release.yml` would not change. One file of 66 MB (47 MB with gzip), made by a script from the pinned revision, with the licence at its head; its address, its size and its SHA-256 in the package. The download needs two hosts,
    `github.com` and `release-assets.githubusercontent.com`; without them, the page gives the address and the SHA-256, and takes the file.
  - *What would reopen it*, and the best design known: § The packs of [`machine-learning.md`](../spec/machine-learning.md).

## Context

HERMES compares the texts of work items to propose similar items, links and probable duplicates (R30 to R32 of
[`machine-learning.md`](../spec/machine-learning.md)). Decision 0014 chose the text model on 2026-12-24 from the
publishers' own figures, `static-similarity-mrl-multilingual-v1`, to be measured against the resemblance by words
when the fourth wave starts.

On 2026-12-26 the owner asked three things: the most effective method when every work item is in one language, French
or English; several models to download according to the need; and a model that trains inside the application as the
history grows. Thirteen models and the methods without a model were measured the same day.

### What was measured

Seven public trackers of free software, four in French and three in English, 12,200 issues. A **replay**, as R11
asks: the issues in the order of their creation, each one looking for the issues linked to it among the earlier ones
only, what is learned coming from the links already known. The first 30 % of the linked issues are used to learn and
the other 899 are scored, in four steps. The score is the share of these issues with a linked issue among the first 3
proposed, averaged over the trackers. The gap is given with its 95 % interval, against the words and characters.

| Method | French | English | All | Gap |
|---|---|---|---|---|
| **Words and character sequences, no model** | 51.6 | 42.2 | **47.6** | |
| The model of decision 0014, alone | 41.4 | 27.8 | 35.6 | -12.0 [-15.2; -8.9] |
| The same, added to the words and characters | 52.2 | 42.2 | 47.9 | +0.4 [-0.7; +1.5] |
| `blink-multilingual-64M`, a static model, alone | 46.2 | 34.7 | 41.3 | -6.3 [-9.4; -3.5] |
| The same, adjusted on the history, alone | 52.3 | 45.9 | 49.5 | +2.0 [-1.3; +5.2] |
| The same as published, added to the words and characters | 53.3 | 43.8 | 49.2 | +1.7 [+0.4; +3.1] |
| **The same, adjusted, added to the words and characters** | 53.3 | 46.2 | **50.2** | +2.7 [+1.4; +4.0] |
| A transformer, added to the words and characters | 53.0 | 47.6 | 50.7 | +3.2 [+1.6; +4.7] |

The transformer is the best one found for each language: `bekko-embedding-v1-a8m` in French, `all-MiniLM-L6-v2` in
English.

### What it says

- **No model is needed for most of the result.** As published and alone, no model beats the words and characters by a
  gap the replay can tell from chance, but for the transformer in English (+4.2 [+0.1; +8.3]).
- **Adjusting is what makes a static model good alone**: +8.3 [+5.8; +10.8] on the history of the tracker. Beside the
  words and characters it adds less, +1.0 [-0.2; +2.2], and nothing in French. It takes both the linked pairs and the
  pairs of a title and its own description: either kind alone gives about 3 of the 8 points.
- **An adjusted static model and a transformer cannot be told apart** beside the words and characters:
  -0.5 [-2.1; +1.3]. In French, the gain of the transformer is itself not established: +1.5 [-0.9; +3.6].
- **Models made for French bring nothing measurable**: `french-me5-small` and `sentence-camembert-base` stay within
  the noise of the words and characters.
- **The words need neither their stem nor their pairs** once the character sequences are there: +0.2 [-1.4; +1.8]
  for single words as written. The method then depends on no language.

### What the subject labels and the comments add

On 2026-12-26, when the owner approved this decision, they asked that the training read four things: titles,
descriptions, comments and labels, above all the labels that say a **subject**, since they point at the part of the
code that is touched. The same replay was run with them. A comment counts from the day it was written; the labels are
those of the day of the measure. Five of the seven trackers name
parts of the software in their labels; those labels were picked by hand from their names.

| Method | French | English | All | Gap |
|---|---|---|---|---|
| Words and characters, titles and descriptions (as above) | 51.6 | 42.2 | 47.6 | |
| Words and characters, comments and subject labels too, no model | 55.5 | 46.2 | 51.5 | +4.0 [+1.9; +6.1] |
| **The same, with the model trained on the four things** | 57.2 | 49.3 | **53.8** | +6.2 [+4.0; +8.3] |

| Subject found without reading it, five trackers, 1,265 issues | Right |
|---|---|
| The most frequent subject | 22.3 |
| Words and characters | 63.8 |
| With the model trained on titles, descriptions, comments and links | 67.6 |
| **With the model trained on the subject labels too** | **69.4** |

- **The subject labels are the best addition measured**: +3.0 [+1.4; +4.7] on the links without any model.
- **All labels together do worse than the subjects alone**, -1.2 [-2.2; -0.3]: a type or a state says nothing of what
  an issue is about.
- **The training on the subjects teaches the subjects**: 69.4 against 67.6, +1.8 [+0.4; +3.3]. It does not by itself
  find more links.
- **The comments bring little**: +0.7 [-0.7; +2.2], within the noise.
- **The model adds +2.2 [+1.0; +3.5] on the links** once the subjects are read. It passes the margin of 5 % on three
  trackers out of seven for the links, and on the five that have subjects for finding the subject.

### Why the models are weak

As far as the trackers tell, on all their linked issues: a static model averages every
word of a text, and loses to the words on the longer half of the texts (34.8 against 40.7) while it equals them on the
shorter half (36.6 against 37.0). In one tracker every issue speaks of the same product, so that two issues drawn at
random already look alike to some models. And a recorded link often says "same work", not "same meaning": between 2 %
and 33 % of the linked issues, by tracker, have no linked issue among the first 50 of any method. Rare words, first
suspected, are not the reason: without them, the words and the static model lose as much.

## Decision

1. **The resemblance by words is the method of HERMES, and needs no download.** It compares the single words, without
   accents, and the sequences of 3 to 5 characters inside the words, each weighed by its rarity in the project, the
   two scores counting the same. The subject labels add a third score, counting as much. It works from the first
   refresh, in any language written with spaces.
2. **A small static model is adjusted on the history of the installation.** The model is
   `minishlab/blink-multilingual-64M` (MIT), 256 dimensions, one byte each: 64 MB. At each training HERMES starts
   again from the vectors as published, and learns from the titles, the descriptions, the comments and the subject
   labels: linked work items come closer, a title and its own description too, and work items of one subject too. It
   is to be written in common Kotlin, without a native runtime, and must give the same vectors to the bit for the
   same base and the same seed (R16). The adjusted vectors are added to the words and characters, never used alone.
3. **Models are packs, downloaded on request.** The package holds none. A pack is offered with its use, its size, its
   licence and its source record:

   | Pack | Model | Licence | Size | For |
   |---|---|---|---|---|
   | Adjusted on your history | `minishlab/blink-multilingual-64M` | MIT | 76 MB | any language |
   | English | `sentence-transformers/all-MiniLM-L6-v2` | Apache 2.0 | 24 MB | English only |
   | French or mixed | `hotchpotch/bekko-embedding-v1-a8m` | MIT | 165 MB | French, or several languages |

4. **A pack is fetched by a person's click, or given as a file.** The administrator asks for it on the learning page;
   HERMES then makes one request to the release files of HERMES, at the address and with the SHA-256 written in the
   package. The request names the pack and carries nothing of the installation. On a machine without that access, the
   administrator gives the file. HERMES never fetches a pack by itself.
5. **A pack serves only where it wins.** Each pack in place passes the gate of R11 on the installation's own history,
   use by use, against the words, the characters and the subject labels; the best one is used, one at a time, and the
   learning page gives the scores.
6. **The two transformers come after the adjusted model, and only if they are worth their runtime.** They need a
   native runtime (ONNX Runtime), whose size was not measured, and their last bits may change from one processor to
   another, against R16. They are built only if, on the reference base, one of them beats point 2 by the margin of R11,
   5 %. On the trackers measured none does: 53.0 against 53.3 in French, 47.6 against 46.2 in English.
7. **A threshold belongs to a method.** The fixed 0.6 and 0.9 of R30 and R31 do not survive a change of method: almost
   no linked pair reaches 0.6 by words, while every pair drawn at random passes it with `multilingual-e5-small`. The
   thresholds are set for each method, from what the replay shows.
8. **The labels that say a subject are named, not guessed.** They are the themes of the profile, with their
   sub-themes, and the labels that a new key of the profile names. The labels of workflow, priority and type are left
   out.
9. **The training is in view.** A page "Training" says at any time where the model is, what it learned from, its
   scores with and without it, how they move from one training to the next, and what it finds and misses. A training
   leaves a record, without any text, that the page reads.

## Set aside

- **Weights learned for the mix** of the scores, with the age of an item, its number of links and its linked
  neighbours: better on five trackers, but on one it falls from 36 to 19. Weights learned on the other trackers do
  worse on average than equal ones. Equal weights stay.
- **A model trained on the machine from nothing** (reopened on 2026-12-30 for the suggested values, see the note at the top): +0.7 [-0.6; +2.0] beside the words and characters, on the links. The published
  vectors are needed as the start, which agrees with point 3 of decision
  [0012](0012-machine-learning-across-steering.md).
- **Vectors computed from the texts of the tracker alone** (latent semantic analysis): +0.8 [-0.9; +2.3].
- **Going on from the last adjusted vectors** instead of starting again: the same score, -0.2 [-0.7; +0.4], but a
  result that depends on every training before it, which R16 forbids.
- **Adjusting the model of decision 0014** instead of `blink-multilingual-64M`: lower by 0.9 [0.1; 1.8] in the mix.
- **Reading every label**: worse than the subjects alone (§ What the subject labels and the comments add).
- **`blink-8M`**, English only, 8 MB: as good as the multilingual one in English (46.1 against 46.2). One static
  model for every language is simpler; it stays a candidate if the size matters.

## Changes to earlier decisions

- [0014](0014-text-model.md) is superseded by this one. Its point 3, the source record,
  is kept for each pack: the record ships with HERMES, so that it is read before the download. Its point 4 is reopened
  on one part, "never a download by an installation": a person may now ask for one. The rest of it stands, and no
  text, count or name of the installation leaves the machine.
- [0012](0012-machine-learning-across-steering.md), point 3, said that a model "may be shipped with HERMES, offline".
  The package now ships none; the pack is offline once in place.

## Consequences

- The installer does not grow, and the bound of 60 MB of the specification leaves with it.
- The fourth wave can start with point 1, which asks for no model, no runtime and no download.
- The adjusted vectors hold traces of the texts they learned from. They stay with the learning base: encrypted when
  the installation is, never in a copy, an export or a pack, and deleted by "Forget what was learned".
- An adjustment took 0.3 to 8.2 s for 170 to 2,200 issues, on one core, in Python. The 60 s of the specification for
  100,000 work items need a bound on the pairs learned at each training.
- The release workflow publishes the packs with their records; a new model or revision is a change of the package.

## Limits of the measure

- Public trackers of free software, not the reference base. The scripts of the measure are not in this repository.
  Mentions between issues count as links beside the recorded ones. The gate of R11 on each installation decides, not
  this table.
- A link counts as known from the creation of the later of its two issues, since the day it was recorded was not read.
  In use, some links come later, so the adjusted model learns a little less early than here.
- The labels were read as they are today: some were added after the link. Two trackers have no or few subject labels,
  and stand in the averages all the same.
- People often find a related issue with a search by words, which favours the words in the recorded links.
- The rarity of the words was computed on each whole tracker, for every method alike.
- The mixes of the table were measured with stemmed words and pairs of words, which score as the single words of
  point 1.
- `bekko-embedding-v1-a8m` was not measured on a tracker that mixes French and English.

## Deferred

- The rule that sets the thresholds of point 7, and the bound on the pairs of a training: to measure on the reference
  base before the code (`machine-learning.md`, § Open questions).
- Learning from the links of the other projects of the installation (R10), and from the refused proposals (R47): not
  measured, so not used to adjust the model until they are.
