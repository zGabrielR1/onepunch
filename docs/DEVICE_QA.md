# Trying a build on a real phone

The automated checks cover rules, storage and layout on the computer. This list is for
what only a phone can show. A stable release needs all of it, see
[RELEASE_OPERATIONS.md](RELEASE_OPERATIONS.md).

## Before you start

- Use the exact APK of the candidate run. Compare its SHA-256 with `SHA256SUMS.txt`.
- Use invented training data. Never run this over your real history.
- Never clear data or uninstall to get past a signature error. If Android refuses the
  APK, stop and write that down.
- Pick the phone by its serial: `adb devices`, then `adb -s <serial> install -r <apk>`.
- `scripts/check_android_ui.py` is for one emulator only. Do not point it at a phone.
- Copy [qa/device-report.template.json](qa/device-report.template.json) to a new file
  in `docs/qa/` and fill it in as you go. What you did not try stays `pending`.
- Keep screenshots in `build/`, which Git ignores. Never commit a real backup file.

## The checks

The names are the ones in the report.

**`clean_install`** Install on a phone without the app. Hoje offers a routine split and
shows no workouts. Exercícios lists 100 exercises.

**`signed_update`** Install the last signed 1.0 candidate. Create a routine, finish a
workout, start another, type half a number, start a rest and leave a routine draft
open. Export a backup. Update to the new APK. Everything is still there, including the
half-typed number, and Ajustes still knows the server address.

**`debug_backup_transition`** Do the same from a debug APK: export a backup, move to the
signed APK on a phone without the app, restore. Nothing is missing.

**`offline_workout`** Turn on airplane mode and do a whole workout from a routine.

- Load 0 and a decimal such as 22,5. The barbell shows the right plates.
- Complete a warm-up. It starts no rest and is not in the volume.
- Tap “Concluir série 1” twice, quickly. Only that set is completed.
- Change, add and remove a set. Swap an exercise. Move to another one.
- Finish. The review lists exactly the completed sets. Save, then find the workout
  under Histórico and in the exercise's chart.

**`interruption_recovery`** During a rest:

- Lock the phone. It rings at the right second, with sound and vibration.
- Switch to another app. The countdown is in the shade, and +15 s and Pular work.
- Force-stop the app and open it again. Numbers, completed sets and the clock are right.
- Take a call, turn the screen, split the screen.
- Turn off notifications for the app and repeat: the clock is still right in the app.
- Set the phone to silent and to do not disturb. The app respects both.

**`backup_restore`** Export, cancel the picker once, export again. Restore on another
phone and in the web app. Restoring twice changes nothing. Try a text file and a cut-off
backup: both are refused with a reason and nothing changes.

**`sync_companion`** Sync with a server that has a new data file. A routine edited in the
browser arrives on the phone and the other way round. Stop the server and sync again:
there is a message and the app keeps working.

**`storage_failures`** Fill the phone's storage and type in a workout. A warning
appears and goes away once there is space. Damage a file in a debug build's private
folder: the recovery screen offers the original.

**`accessibility`** Do a whole workout with TalkBack. Every button has a name, the order
makes sense, and a completed set and the end of a rest are announced. Repeat with the
largest text and display size.

**`multi_day_sessions`** Train with it on three different days. The next routine, the
week on Hoje and the filled-in loads are right each time.

**`larger_history`** Restore a backup with about 300 workouts. Typing, scrolling and
opening Histórico stay smooth.

## Phones

The report also wants to know that these were covered: one phone with Android 8, one
with a current Android, one narrow screen and one with large fonts.
