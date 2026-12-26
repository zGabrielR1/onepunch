# Onepunch server and web app

For Linux on amd64. Check the download first, in the folder with all files of the
release:

```sh
sha256sum -c SHA256SUMS.txt
```

Start it from the extracted `onepunch-linux-amd64` folder:

```sh
cd server
./onepunch-api -data ~/onepunch/state.json
```

Open <http://127.0.0.1:8097>. Without `-data`, records go to `server/data/state.json`,
which you would lose when you replace this folder.

| Option | Meaning |
| --- | --- |
| `-data` | The data file |
| `-addr` | Where to listen. `0.0.0.0:8097` lets your phone reach it |
| `-host` | A public host name to answer to. Can be repeated |

**There are no accounts.** Whoever reaches the server can read and add workouts. Keep it
on a network you trust.

## Updating

1. Stop the server.
2. Copy your data file somewhere safe.
3. Replace this folder and start the new version with the same `-data`.

Update the server before the apps. The first time version 2 changes a version 1 file, it
keeps the original next to it as `state.json.v1`.

## What it stores

Routines, your own exercises and finished workouts. The workout in progress and routine
drafts stay on the device where they are, so a copy of this file does not replace a
backup made in the app.
