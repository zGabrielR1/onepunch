# Progress

What was checked, on what, and what was not. Newest first.

## 2026-12-26: version 2.0.0-beta.1, everything redone

The owner asked for a complete rework and made two choices: the dark look in which only
plates have colour, and building the tools in WSL so that checks run on this computer.
The base was `07d51d7`. What changed for the user is in the
[release notes](docs/releases/v2.0.0-beta.1.md), in Portuguese.

### Published

The owner asked to commit and publish everything. "Signed release candidate"
[run 51980686385](https://github.com/zGabrielR1/onepunch/actions/runs/51980686385) passed
on its first try and published
[v2.0.0-beta.1](https://github.com/zGabrielR1/onepunch/releases/tag/v2.0.0-beta.1) from
`d507be4`: 128 Android tests, 22 Go race tests, 38 browser checks. The downloaded files
match `SHA256SUMS.txt`, and the APK carries the owner's release certificate, so it can
update a signed 1.0 candidate. APK SHA-256:
`813515b5a7fbe064d48bf063ba4392022fcd9cc898ccae0245d0732c0fadb35a`.

### Checked on this computer

`check.sh` with all four parts, each inside 3 GiB of memory and no swap:

Final run `build/checks/2026-12-26-140318`, all four parts passed:

| Part | Result | Memory peak |
| --- | --- | --- |
| light | 90 web rule and storage tests, 24 release tooling tests | 59 MB |
| server | gofmt, vet, `go test -race` (cached: unchanged since it last ran) | 22 MB |
| web | build, bundle smoke test, 38 of 38 browser checks | 350 MB |
| android | 128 tests, 0 failed, lint with no findings | 2.5 GB |

The tested debug APK is `onepunch-debug.apk` in that folder, SHA-256
`3ad745058e5c314169da6380ebe3b1474ae044650f11d408e65cae1c4c573ff1`.

The last work before this run was on accidental double taps, which could log a set
nobody did, in both apps. Each new test was seen to fail without its fix. The Android
screen tests also passed 18 of 18 with every disk write slowed by 0.3 s.

- The old code was tested first, with the same tools: 77 Android tests, 17 web tests
  and 4 server tests passed. So the starting point was sound.
- The pictures of every screen were looked at: web at 390 and 1440 px, Android on a small
  phone, a common one, a tablet and with text at double size.
- The release variant of the same code builds, passes the 128 tests and has no lint
  findings. It was not signed, because the key is not on this computer. That build
  reached the 3 GiB cap without swapping; it still finished.

### Not checked

- **A real phone.** Sound, vibration, alarms while the phone sleeps, TalkBack, the file
  picker and updating over an installed version 1. See
  [docs/DEVICE_QA.md](docs/DEVICE_QA.md).
- **The emulator.** `scripts/check_android_ui.py` was rewritten for the new screens and
  has not run against them.
- **GitHub.** The "Hosted prerelease" and "Promote checked stable release" workflows have
  not run since the rework.
- **Safari and Firefox.** Only Chromium was used.

### Found on the way

- `web/package-lock.json` could not be installed since `8b053bf`. Replacing the version
  everywhere had also changed a dependency, `@rolldown/pluginutils`, to a version that did
  not match its checksum. It is fixed, a clean `npm ci` works, and
  `release_config.py set` now changes only this project's entries.
- `npm` on the owner's Btrfs drive, opened from Windows, made duplicate folders.
  `check.sh` works on a copy inside Linux instead.
- `build/signing-recovery/`, the owner's copy of the signing key, is not in this checkout,
  which is a clone from 2026-12-07.
- Problems of version 1 that are gone: Back closed the Android app in the middle of a
  workout, every typed letter rewrote the whole history on the main thread, a rest that
  ended in the background was silent, warm-ups counted as volume, 21,25 kg was shown as
  21,3, text went down to 9 sp, and a new install started with 17 routines.

## Version 1, 2026-10-26 to 2026-11-08

| Version | Android code | Commit | Checked | Outcome |
| --- | --- | --- | --- | --- |
| First version | 1 | `5309d41` | 7 Android, 4 server, 4 web, 116 browser | Local build |
| 0.2.0-rc.1 | 2 | `a5f2e87` | 39 Android, 4 server, 116 browser | Prerelease, debug key |
| 0.3.0 | 3 | `738a12b` | 54 Android, 4 server, 116 browser | Prerelease, debug key |
| 1.0.0-rc.1 | 4 | `3a7c705` | 70 Android, 4 server, 116 browser | Signed, not published |
| 1.0.0-rc.2 | 5 | `2d6cc0c` | 77 Android, 4 server, 181 browser | Signed prerelease |
| 1.0.0-rc.3 | 6 | `2fc88ad` | 77 Android, 4 server, 226 browser | Signed prerelease |
| 1.0.0-rc.4 | 7 | `07d51d7` | Not built | Replaced by 2.0.0-beta.1 |

- On 2026-10-30 nine checks passed on an emulator with Android 15.
- On 2026-11-08 the signed 1.0.0-rc.3 was installed on the owner's test phone, a Samsung
  SM-A315G with Android 12. That showed white status bar icons on a light screen. No
  device report was filled in.

The complete log, with run numbers and file hashes, is in Git:

```sh
git show 07d51d7:PROGRESS.md
```
