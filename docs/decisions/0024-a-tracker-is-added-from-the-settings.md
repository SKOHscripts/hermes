# A tracker is added from the settings, and can be followed with its whole history

Status: accepted on 2026-12-30. Issue: #461.

Completes [0019](0019-one-product-several-trackers.md) and [0022](0022-each-tracker-chooses-its-parts.md). Specs:
[`settings.md`](../spec/settings.md), [`product.md`](../spec/product.md), [`providers.md`](../spec/providers.md),
[`work-queues.md`](../spec/work-queues.md), [`machine-learning.md`](../spec/machine-learning.md).

## Context

HERMES steers up to 20 trackers since decision 0019, and each chooses its parts since decision 0022. On 2026-12-30 the owner wanted to add
one and could not: the page "Settings" has no way to do it, and the only one is to rewrite the profile file by hand. They asked for "a clear
way to add a tracker", where "everything can be chosen individually", with a free hand on the design, and gave their use as an example: a
main tracker, for the work, the priorities and the releases; and the tracker of another team, followed for its links, whose work items stay
out of "To do" but for one that the team takes from time to time, and whose long history should tell when a work item ends and
which ones are close to it.

Four things stand in the way:

- the form of the settings disappears for a profile that lists its trackers (`settings.md` R2): adding one by hand takes away the others;
- a Redmine tracker is read one request at a time: its history serves nothing, and every part but the links is refused (`product.md` R48);
- "To do" takes all the work items of a tracker, or none;
- no figure says when a work item of a followed tracker ends: the one measured on public projects did not hold (`machine-learning.md` R71).

## Decision

1. **"Settings" lists the trackers, and adds, tests, changes and takes out one.** A person gives the web address of the project, as the
   browser shows it, and a token. HERMES finds the provider, the address of its API and the project, reads the tracker once, and says what
   it found before anything is saved.
2. **Two starting points, then each use on its own.** "We work in it" ticks everything; "We follow it" ticks the links, the
   history and the dates of the work items. Each box can then be changed, for each tracker, at any time:

   | Use | Key of the tracker |
   |---|---|
   | Work items | part `backlog` |
   | "To do" | part `queues` |
   | Releases, their pace and their dates | part `releases` |
   | Weekly report | part `report` |
   | Load by person | part `load` |
   | Links with the other trackers | part `links` |
   | Whole history: closest work items, same work, learning | `history` |
   | When its work items will probably end | `dates` |

3. **`history` and `dates` are keys of a tracker, not parts.** A list of `parts` written before them would otherwise leave them out in silence.
   `history` is for a tracker of the role "requests": `false` without the key, which is what HERMES does today, one request read at a time. A
   tracker of the role "delivery" is always read whole. A part other than `links` needs it. `dates` is `true` without the key, for every tracker read whole.
4. **A followed tracker is read like any other.** Once its connector lists its work items, a tracker of the role "requests" goes through the same
   cache, the same pages, the same learning and the same limits as a delivery tracker, under the name `<tracker>#<number>`. The role
   keeps one meaning: its work items are the requests that the page "Links" rates. Nothing is written for one provider alone.
5. **Nothing is lost when a second tracker arrives.** The file is converted from `deliveryTracker` and `requestTracker` to `product`, with the
   access that HERMES has today, the keys that belong to one tracker in its `context`, and the tokens carried to their new names in the
   keyring. What HERMES cannot carry, a token given by a variable, is said before the save. The file before is kept.
6. **Every setting stays on the page, with one tracker or with several.** What the trackers share is in the form as before; what one of them
   does in its own way is on its page, where a blank field means "as the product".
7. **One work item can be taken in "To do"** from a tracker that is not in it. HERMES keeps this choice: it changes nothing in the tracker, and ends when
   the work item is closed or given back.
8. **Learned figures keep their rule.** The day when a followed work item ends is measured again, on long histories and project by
   project. It is shown where it held on the past of that tracker, and nowhere else (decision [0008](0008-ml-forecasting.md)).
   Measured on 2026-12-30: no day holds, and a word does, "probably not before six months" or "three months" (`machine-learning.md` R71).

## Rejected

- **A form that writes the file of today, with one tracker more**: it would leave the loss of the settings and the reading of Redmine as they are, and
  the example of the owner would get nothing from it.
- **A new role "followed"**: 0022 set it aside. What a tracker is followed for differs from one team to the next.
- **`history` on by default for a request tracker**: the first start after an upgrade would read tens of thousands of requests that nobody
  asked for.
- **A label or a field in the tracker for a work item that is taken**: the tracker is another team's.
- **Writing the status, the assignee or the dates of a Redmine issue**: nobody asked for it. HERMES writes its links and its section there, when the access is "write".

## Consequences

- The Redmine half of #260 is done here. Jira stays there.
- An older WALL-E refuses a profile with `history` or `dates`: update it first.
- With several delivery trackers, each token given by a variable has a name of its own (`product.md` R6).
- A connector says whether it lists its work items: a part, `history` or `dates` that it cannot feed stays greyed, with the reason.
