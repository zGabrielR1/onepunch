# Onepunch, a provisional name

A gym planner and logger in Portuguese (Brazil), in kg: a native Kotlin and Jetpack
Compose Android app, a React web app and a Go sync server. Work stays in this project.
The owner intends to rename it; shared/brand.properties owns branding.

Read CURRENTTASK, PROGRESS.md and ARCHITECTURE.md before continuing, and
contract/README.md before touching a rule, a record or the sync.

## Product invariants

- Both clients must work locally without an API. Persist incomplete workout inputs,
  completed sets and rest-timer deadlines across restarts/reloads.
- Only valid, explicitly completed sets enter workout history and volume. Weight zero
  is valid; missing weight is not. Never seed fake workout history.
- Routine templates are editable examples, not personalized training advice.
- No predicted scores, progress or training outcomes are invented.
- Keep shared/catalog.json, shared/routines.json and the documented sync contract
  compatible with both clients. Never sync the in-progress local workout.
- Finished history is immutable on the API. Routine sync uses updatedAt; this is a
  personal single-user/single-process service, not public multi-tenant hosting.
- Never silently replace unreadable local data. Keep original data available. The
  version 1 records in the browser and on Android are read once and never changed.
- Service worker caches only the app shell, never personal API responses.
- Colour means kilograms: only plates are coloured. Everything else is chalk, grey,
  words and icons. No text below 14 px or sp.
- No publishing, device installation or code archives unless requested.

## Changing things

- A rule, limit or wording shared by the clients: change contract/cases.json first,
  then every program until its tests pass. Colours, plate sizes and icons: change
  contract/design.json or icons.json first; the tests compare each app with them.
- A feature for one client belongs in the other too, or ARCHITECTURE.md says why not.
- Domain code is pure. Only the store changes data: keep() for typing, commit() for
  results. See ARCHITECTURE.md.
- Never rename exercise IDs, storage names or the application ID.
- A new version: `python3 scripts/release_config.py set <version> <code>`. Never
  search and replace a version.

## Checks

- The owner authorized local compilation and testing on 2026-10-29, provided it has a
  maximum RAM limit: 3 GiB for the whole process tree, no swap, two CPU equivalents, 30
  minutes. `scripts/local-limited.sh` enforces it in WSL or Linux and
  `scripts/local-limited.ps1` on Windows. A Java heap limit alone is not a cap. Run
  heavy checks serially.
- Everything, already capped: `sudo bash scripts/check.sh`, or name the parts: `light`,
  `server`, `web`, `android`. Results go to build/checks/.
- While editing: `node --max-old-space-size=128 scripts/check-light.mjs`. It needs no
  packages and compiles nothing.
- After relevant changes run the parts they touch; contract/ and shared/ touch all.
- Do not run npm or Gradle in this folder when it is on the owner's D: drive. It is
  Btrfs seen from Windows, and npm's parallel writes left duplicate folders there.
  check.sh works on a copy in /var/tmp/onepunch-check.
- Look at the pictures too, in build/checks/<time>/web-screens and android-screens.
- `scripts/check_android_ui.py` drives only emulator-5580 with the AVD onepunch-qa.
  Never point it at a phone. The owner's test phone is chosen by explicit ADB serial.
- Report JVM/build verification separately from real Android device UI testing.
- Never run checks against personal data. Never clear or uninstall an app that holds it.

Update CURRENTTASK and PROGRESS.md with evidence. Preserve existing user data.

## Releases

docs/RELEASE_OPERATIONS.md. The owner authorized GitHub prereleases on 2026-10-27;
publish only current checked assets, and only when requested. Never put signing
secrets in source, shell history, release files or chat.
