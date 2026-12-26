# Contract

The web client, the Android client and the server are three separate programs in
three languages. This folder is what they agree on.

- `cases.json`: inputs and expected results for the rules below, and for how the
  clients write them (`wording`: loads, plates, rests, error texts). All three
  test suites load it. Change a rule here first, then make the suites pass again.
- `design.json`: colours, plate sizes and default equipment for both clients.
- `icons.json`: the line icons of both clients, as SVG paths on a 24 × 24 grid.

## Records

All timestamps are epoch milliseconds, all loads are kilograms, all IDs are
strings of at most 100 characters.

```text
Exercise   id, name, muscle, equipment, description, updatedAt, archived
Routine    id, name, note, updatedAt, archived, exercises[Spec]
Spec       exerciseId, sets, reps, repsMax?, restSeconds, note?
Workout    id, routineId|null, title, startedAt, endedAt, updatedAt, note, sets[Set]
Set        id, exerciseId, weight (number), reps (integer), done: true, kind?: "warmup"
```

`Exercise` here is one the user created; its ID starts with `custom-`. The 100
built-in ones live in `shared/catalog.json` and are never synced.

A field marked `?` is left out when it has no value. `repsMax` is present only
when it is greater than `reps`.

| Limit | Value |
| --- | --- |
| Weight | 0 to 2000, zero is valid, empty is not |
| Reps | whole number, 1 to 1000 |
| Sets in a spec | 1 to 20 |
| Rest | 0 to 600 seconds, 0 means no timer |
| Names | 1 to 80 characters after trimming |
| Spec and routine notes | 200 characters |
| Workout note | 2000 characters |
| Exercises per routine | 50, each one at most once |
| Sets per workout | 1000 |
| Routines, custom exercises, workouts | 500, 500, 10000 |

## What a load means

`load` in the catalogue says what the number is, and therefore how it is drawn:

| `load` | The number is |
| --- | --- |
| `barbell`, `ez`, `smith` | the total, bar included, plates on both sides |
| `landmine` | the total, bar included, plates on one side |
| `dumbbells` | both dumbbells added together |
| `dumbbell` | the one dumbbell |
| `cable`, `machine` | what the machine shows |
| `bodyweight` | only what was added, 0 for none |
| `assisted` | help from the machine, not weight lifted |

`perSide` marks exercises whose reps are counted for one side. Custom exercises
get their `load` from their equipment.

Plates are chosen with the fewest pieces; between equal counts, the heaviest
first. If the total cannot be made exactly, clients draw the closest lower load
and say how much is missing.

## Rules

- Only sets the user completed, with a valid weight and reps, enter history.
- Editing a completed set makes it pending again.
- Volume is the sum of weight times reps, rounded to two decimals, half up.
  Warm-ups and assisted sets are left out. They are also left out of records.
- A set is a record when no earlier finished set of that exercise had at least
  that weight and at least those reps. The first session has no records.
- The top set of a session has the most weight, then the most reps. On an
  assisted exercise it has the least help.
- New sets are filled from the last finished session of that exercise and always
  start pending. Nothing is suggested without real history.
- The next routine is the one done longest ago among those in use. In use means
  not archived, and done or edited in the four weeks before the last workout. One
  never done comes first.
- Nothing is estimated: no predicted one-rep max, scores or calories.

## Local state, version 2

```text
workspace  { version: 2, routines, workouts, exercises, lastSyncedAt|null }
session    { version: 2, active|null }
active     id, routineId|null, title, startedAt, note, restUntil|null, restTotal?,
           focus?, exercises[Spec], sets[id, exerciseId, weight "text", reps "text",
           done, doneAt?, kind?]
```

The workout in progress is stored apart from history, so typing a number does not
rewrite every past workout. Its weights and reps stay as typed text, including
half-finished input such as `22,`.

Version 1 kept everything in one record, with `active` inside. Both clients read
it once, write version 2 beside it and leave the original where it was. The new
workspace is written last and marks the move as done. Until that works, nothing else
counts as stored. Data that cannot be read is never replaced: the client shows a
recovery screen and offers the original for export.

## Sync

One personal server, one user, no accounts. The workout in progress is never sent.

- `GET /api/health` returns `{ ok, service: "onepunch", version: 2 }`.
- `GET /api/exercises` returns the built-in catalogue.
- `POST /api/sync` takes `{ contract: 2, routines, workouts, exercises }` and
  returns the same collections merged, plus `revision`.

| Status | Meaning |
| --- | --- |
| 400 | not valid JSON, or a record that breaks a limit; nothing was saved |
| 403 | the request used a host name the server does not know |
| 409 | a finished workout already exists with different content; nothing was saved |
| 413 | larger than 8 MiB |
| 415 | not sent as JSON |

Routines and custom exercises: the higher `updatedAt` wins, a tie keeps what was
there. Finished workouts never change: the same ID with different content rejects
the whole sync, on the server and on the client, before anything is applied.

A client must check the version first and must not sync with a version 1 server,
which would reject the new fields. A version 1 client can still sync with this
server: without `contract: 2`, workouts are compared without `kind`, because that
client never saw it.

## Backup

`{ format: "onepunch.backup", version: 2, exportedAt, workspace, routineDraft|null }`
where `workspace` is the version 2 workspace plus `active`. Version 1 files, which
only Android wrote, are still accepted. Files are plain text in UTF-8 and limited to
8 MiB. One in another encoding is refused, because its accents would be lost.

A restore merges, it does not replace. It follows the sync rules, with three
additions: a routine with the same date but different content is kept as a copy, a
local workout in progress or draft stays, and the state from before is saved as a
safety copy first. The merge is worked out again when the user confirms, because
something may have changed since the preview.

`onepunch.recovery` files hold unreadable data exactly as it was stored. They are
for repair by hand and cannot be restored directly.
