# Onepunch

A gym planner and logger in Brazilian Portuguese, in kilograms. The name is
provisional. It has three parts, and the first two work without the third:

- **Android app**: Kotlin and Jetpack Compose, Android 8 or newer.
- **Web app**: React, works offline once it has been opened.
- **Sync server**: Go, optional, for one person on a private network.

The current version is 2.0.0-beta.1, a complete rework. It is
[published as a prerelease](https://github.com/zGabrielR1/onepunch/releases/tag/v2.0.0-beta.1)
and has not been used on a real phone yet. The [release notes](docs/releases/v2.0.0-beta.1.md) say
what changed, in Portuguese.

## What it does

- Shows one set at a time, with the barbell drawn as the plates you load.
- Fills each set from your last finished workout. Only sets you complete count.
- Keeps the workout, typed numbers and rest timer through restarts and reloads.
- Rings when the rest ends. On Android also when the phone is locked.
- 100 built-in exercises, 17 example routines, and your own of both.
- History with search and calendar, best sets, and a chart per exercise.
- Backup files that both apps can read.

The web app rings only while its tab is open; browsers offer nothing better without
a push service. Nothing is predicted or scored, and a new install has no fake data.

## Run it

You need Go 1.26 and Node 22.

```sh
npm ci --prefix web
npm run build --prefix web
cd server && go run .
```

Open <http://127.0.0.1:8097>. Synced data goes to `server/data/state.json`.

To change the web app with live reload, keep the server running and start
`npm run dev --prefix web`. That one is at <http://127.0.0.1:8788>.

For the Android app you need JDK 17 and Android SDK 36:

```sh
cd android && ./gradlew :app:assembleDebug
```

The APK lands in `android/app/build/outputs/apk/debug/`.

## Connect the phone

Enter the server's address under Ajustes, Sincronização:

| Where the app runs | Address |
| --- | --- |
| Phone on USB, after `adb reverse tcp:8097 tcp:8097` | `http://127.0.0.1:8097` |
| Android emulator | `http://10.0.2.2:8097` |
| Phone on your network | the computer's IP, with the server started as `go run . -addr 0.0.0.0:8097` |

There are no accounts: whoever reaches the server can read and add workouts. Keep it
on a network you trust. A public host name is refused unless you start the server
with `-host that.name`. The workout in progress never leaves its device.

## Check it

```sh
sudo bash scripts/check.sh
```

This runs every check inside a 3 GB memory limit, on Linux or in WSL. From Windows,
start it in this folder with `wsl -u root -- bash scripts/check.sh`. Name parts to run
fewer: `light`, `server`, `web`, `android`. Results go to `build/checks/`, with pictures
of the screens and the debug APK that was tested.
`scripts/setup-wsl-tools.sh` installs the tools on Debian, Ubuntu or Kali.

While editing, `node scripts/check-light.mjs` takes two seconds and needs only Node.

On Windows, do not run `npm` on a Btrfs drive: its parallel writes left duplicate
folders on this one. `check.sh` avoids that by working on a copy inside Linux.

## Rename it

Edit [shared/brand.properties](shared/brand.properties) and rebuild. Leave the
application ID and storage keys alone, or installed apps lose sight of their data.

## Find your way

| Path | What it is |
| --- | --- |
| [contract/](contract/README.md) | What the three programs agree on: records, rules, shared test cases, colours, icons |
| `shared/` | Exercises, example routines, name and version |
| `web/`, `android/`, `server/` | The programs |
| [ARCHITECTURE.md](ARCHITECTURE.md) | How each one is built, and why |
| [docs/RELEASE_OPERATIONS.md](docs/RELEASE_OPERATIONS.md) | Building, signing and publishing |
| [docs/DEVICE_QA.md](docs/DEVICE_QA.md) | What to try on a real phone |
| [PROGRESS.md](PROGRESS.md) | What was verified, and when |
