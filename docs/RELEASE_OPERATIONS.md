# Building, signing and publishing

Nothing is published by itself. Every release starts with a person running a workflow
on GitHub or the shipping script.

| Workflow | What it does |
| --- | --- |
| **Signed release candidate**, `candidate.yml` | All checks, an APK signed with the owner's key, and the server bundle. Publishes a prerelease only if you tick `publish_prerelease` |
| **Promote checked stable release**, `promote.yml` | Publishes the files of a candidate as stable, without building again |
| **Hosted prerelease**, `release.yml` | The same checks with a debug-signed APK. **It publishes unless you untick `publish`.** Refuses stable versions |

## 1. Choose a version

```sh
python3 scripts/release_config.py set 2.0.0-beta.2 9
```

The last number is Android's version code. It must grow with every build that reaches a
phone. The command changes `shared/release.properties` and both web package files, and
only this project's entries in them. Do not search and replace a version: that once
changed a dependency in the lockfile and broke installs.

Then write `docs/releases/v<version>.md` and run `sudo bash scripts/check.sh`. A version
with a dash is a prerelease.

## 2. Build a candidate

Commit, push, and run **Signed release candidate** on that branch. When it is green,
download two artifacts, which GitHub keeps for 90 days:

- `onepunch-signed-candidate-<run>`: the APK, the server bundle, `SHA256SUMS.txt` and
  `verification.json`, which ties the files to the commit and the results.
- `onepunch-signed-verification-<run>`: test reports and pictures of the screens.

Check the files with `sha256sum -c SHA256SUMS.txt`.

## 3. Publish a prerelease

From a clean, committed branch with the GitHub CLI signed in:

```sh
bash scripts/ship-prerelease.sh
```

It pushes the branch, runs the candidate workflow with publishing on, waits, downloads
the release and checks it. It never replaces an existing tag and refuses stable
versions.

## 4. Publish a stable version

1. Build a candidate of the **final** version. A beta cannot be promoted.
2. Go through [DEVICE_QA.md](DEVICE_QA.md) with exactly that APK. Fill in a copy of
   [qa/device-report.template.json](qa/device-report.template.json) and commit it.
3. Run **Promote checked stable release** with the run number, the report and
   `publish` off. It compares every hash, the certificate and the report.
4. Run it again with `publish` on.

The promotion refuses a report with pending checks, missing phones or open blockers.

If a published version damages data, say so in its notes and publish a new version.
Never swap files under an existing tag.

## The signing key

Android installs an update only if it has the same signature. Lose the key, and nobody
can update the app they have.

- Certificate SHA-256:
  `37FAE99F455F4022DA3391D1C51F6D6BA72A224E8D25697624FAEA2023A38489`.
- The key, its passwords and the certificate were saved in `build/signing-recovery/` of
  the checkout where the key was made. Git ignores that folder, so **a fresh clone does
  not have it**.
- Keep a second copy away from that computer. GitHub's secrets cannot be downloaded
  again, so they are not a backup.
- Never attach that folder to an issue, a release or a QA report.

The workflow needs these repository secrets. Never put their values in source files,
shell history, release files or a chat.

| Secret | Value |
| --- | --- |
| `ONEPUNCH_KEYSTORE_BASE64` | The keystore, as Base64 |
| `ONEPUNCH_KEYSTORE_PASSWORD` | Its password |
| `ONEPUNCH_KEY_ALIAS` | The name of the key in it |
| `ONEPUNCH_KEY_PASSWORD` | The key's password |
| `ONEPUNCH_CERT_SHA256` | The certificate's SHA-256, with or without colons |

The workflow stops if one is missing, if the certificate is another one or a debug one,
or if the APK is debuggable.

## From a debug APK to a signed one

Android refuses to update an app that was signed with another key.

1. In the old app, export a backup and copy the file off the phone.
2. Restore it into the signed app on another phone, and check it.
3. Only then remove the old app, install the signed one and restore.

Never delete the only copy of someone's records to get past a signature error. Syncing
is not enough: the workout in progress and routine drafts are not synced.

The application ID `app.onepunch` and the names of the storage files must never change.
