# Architecture

Two apps that each work alone, and a small server that keeps them in step. Records,
limits and rules are in [contract/README.md](contract/README.md). This page is about
how the programs are built.

## One set of rules, three implementations

There is no shared code between Kotlin, JavaScript and Go. What is shared is data:

- `shared/` has the exercises, the example routines, the name and the version. The web
  build and the APK take these files as they are. The server reads the exercises.
- `contract/cases.json` has inputs with their expected results: number parsing,
  volume, plates, records, merging, wording. The tests of all three programs run it.
- `contract/design.json` and `icons.json` have colours, plate sizes and icons. Each
  app has its own copy in code, and a test that compares the two.

To change a rule, change the case first. The programs that have not followed yet then
fail their tests.

## Inside an app

Both apps have the same four layers, with the same names where the language allows:

| Layer | Web, `web/src/` | Android, `app/onepunch/` | Job |
| --- | --- | --- | --- |
| Rules | `domain/` | `domain/` | Pure functions. No storage, clock or screen |
| Data | `data/` | `data/` | One store, its files, sync |
| Parts | `ui/` | `ui/` | Barbell, stepper, sheets, fields |
| Screens | `screens/` | `ui/screens/` | One file per place in the app |

The store is the only thing that changes data. It has two ways to do it:

- **keep** is for typing. The screen shows the new value at once and a failed write
  shows a warning that stays until writing works again.
- **commit** is for results, such as saving a workout. The screen changes only after
  the data was stored. If it was not, everything stays as it was and the user is told.

Finishing a workout writes history first and clears the session second. An app that
is closed in between finds the workout in history on the next start and drops the
session, so nothing is lost or saved twice.

### Where data lives

Each part has its own record, so typing a number does not rewrite every past workout.

| Part | Web, `localStorage` | Android, private files |
| --- | --- | --- |
| Routines, history, own exercises | `onepunch.workspace.v2` | `workspace.json` |
| Workout in progress | `onepunch.session.v2` | `session.json` |
| Routine draft | `onepunch.draft.v2` | `draft.json` |
| Settings | `onepunch.settings.v2` | `settings.json` |
| Copy from before the last restore | `onepunch.safety.v2` | `safety.json` |

Version 1 used `onepunch.workspace.v1` in the browser and the `onepunch` preferences
on Android. Both are read once and never changed or deleted.

A part that cannot be read stops the app at a recovery screen. The user can save the
original text and then start without that part. The app keeps an exact copy apart before
an empty part takes its place. Until then nothing is written. Settings are the
exception: they fall back to defaults.

### The rest timer

The workout stores the moment the rest ends, not a running count. A reload, a locked
phone or a restart changes nothing.

On Android a system alarm is set for that moment. In the app it plays the sound.
Outside, a countdown sits in the notification shade and a notification rings at the
end. Alarms do not survive a phone restart, but the clock on screen does.

Exact alarms use `USE_EXACT_ALARM`. Google Play allows that permission only for alarm,
timer and calendar apps. Publishing there would need a justification, or
`SCHEDULE_EXACT_ALARM` and a question to the user.

In a browser the sound works only while the tab is open.

### Double taps

The big button in a workout changes in place: “Concluir série 1” becomes “Concluir
série 2”. An accidental double tap would log a set nobody did. So both apps ignore a
second tap in the same place within 300 ms if something else is there by then. Two quick
taps on a button that stays the same, such as plus, both count. The code is in
`ui/taps.mjs` and `ui/Taps.kt`.

## Web

React without a router or state library. `router.mjs` keeps the place in the address
after `#`, which works offline and behind any server. `data/store.mjs` is read through
`useSyncExternalStore`. Several open tabs follow each other through storage events.

The build writes a service worker that keeps page, script, style, font and icon. It
ignores everything under `/api/`, so personal data never enters that cache. It is
active only in the built app, not under `npm run dev`.

## Android

One activity, Compose, no navigation or injection library. `OnepunchApp` opens the
store and owns it, so the alarm receiver works without a screen. `ui/Navigator.kt`
is a list of places with Hoje at the bottom: Back returns there first and never
leaves the app in the middle of a workout.

State changes on the main thread and is written in the background, one write at a
time. Each file is completed under another name and then renamed, so it is either the
old one or the new one.

The barbell, the chart and the icons are drawn in Compose from the shared numbers.
Backups go through the system's file picker, so the app needs no storage permission.

## Server

One Go program without dependencies. It holds one person's records in memory and in
one JSON file, which is replaced as a whole. A lock file stops a second server on the
same data on Linux and macOS. On Windows there is no such lock.

It has no accounts. By default it listens only on the same computer. It answers
requests for IP addresses, local names and names given with `-host`; any other name
gets a 403, so a website cannot point its own domain at it and read the data.

A version 1 data file is copied to `state.json.v1` before the first change. A file the
server cannot read stops it from starting and is left alone.

## How it looks

Dark, with chalk-white text. Colour belongs to plates and always means kilograms: 25
red, 20 blue, 15 yellow, 10 green. Buttons, warnings and charts use white, grey, words
and icons. Text is never below 14 px on the web or 14 sp on Android.

The font is Archivo, narrow for numbers and headings. Its licence and those of the
libraries are in `shared/licenses.txt`, which both apps show under Ajustes.

The web app's PNG icons are drawn from `web/public/icon.svg`. Run
`scripts/render-icons.mjs` after changing it.

## What the tests cover

| Suite | Covers |
| --- | --- |
| `scripts/check-light.mjs` | Shared data, web rules and web storage, in Node |
| `web`: `scripts/check_web.mjs` | The built app in Chromium: whole workouts, reloads, offline, sync with the real server, five widths |
| `server`: `go test -race` | Rules, file handling, HTTP answers, parallel syncs |
| `android`: JVM tests | Rules, storage, sync, alerts, and whole workouts through the real screens |

The Android screen tests run on the computer with Robolectric. They also draw every
screen on a small phone, a common one, a tablet and with text at double size, and
fail on cut text, words broken in the middle and buttons that are too small.

That is not a phone. Sound, vibration, alarms while the phone sleeps, TalkBack and the
file picker need the [device checklist](docs/DEVICE_QA.md). The web app was checked in
Chromium only, not in Safari or Firefox.
