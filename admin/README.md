# ONYX Publisher (owner-only)

Local control panel for publishing signed launcher updates. It is completely
separate from the launcher and **cannot read accounts, sessions, or any player
data**.

## What it does

1. Takes a built NSIS installer (`target/release/bundle/nsis/*-setup.exe`).
2. Confirms the installer's embedded version matches the release version.
3. Signs the installer with the Tauri updater private key.
4. Writes a Tauri v2 `latest.json` manifest, the `.sig` file, and `SHA256SUMS.txt`
   into the output folder.
5. Optionally verifies that a public feed URL serves the generated manifest.

The owner password is used only for signing. It is passed to the Tauri CLI via
an environment variable and is never written to disk or logged.

## Run

Double-click `admin/start.cmd`, or:

```powershell
node admin/server.mjs
```

Open the tokenized URL printed in the terminal. The token protects the local API
from other processes/browser tabs. The server binds to `127.0.0.1` only.

Requirements:

- Node.js 20+
- The Tauri CLI available once via `npx @tauri-apps/cli@2 --version`
- The updater key pair under `keys/` (gitignored)

## Publish checklist

1. Bump the version in `app/src-tauri/tauri.conf.json` and `Cargo.toml`.
2. Build: `npm run tauri build` (or the CI release workflow).
3. Open the panel, choose the new installer, version, notes, and HTTPS feed URL.
4. Upload the installer, `.sig`, and `latest.json` from the output folder to the
   feed URL. Keep `latest.json` last so clients never see a manifest before its
   artifact is available.
5. Use **Verify the public feed** in the panel.

## Curated mod catalog

The panel does not manage the mod catalog. Use the separate builder so hashes
always come from the real jar bytes:

```powershell
node admin/catalog.mjs `
  --source .\admin\catalog.example.json `
  --jars .\sample-mods\onyx-first-mod\build\libs `
  --out .\catalog-out `
  --base-url "https://cdn.example.com/jars"
```

See [`docs/MOD_CATALOG.md`](../docs/MOD_CATALOG.md) for the schema, safety checks,
Cloudflare R2 layout, and local testing.

## Uploading to Cloudflare R2

`admin/publish-r2.ps1` uploads a catalog and/or update feed with Wrangler. It
puts jars/installers first and `catalog.json`/`latest.json` last, with short
cache lifetimes for manifests and immutable caching for versioned files:

```powershell
npx --yes wrangler@latest login

.\admin\publish-r2.ps1 -Bucket onyx `
  -UpdateDir "$env:TEMP\onyx-update-feed" `
  -CatalogDir ".\catalog-out" `
  -Prefix "public" `
  -DryRun   # remove after checking the planned keys
```

Set `ONYX_UPDATE_URL` and `ONYX_MODS_CATALOG_URL` to the matching public HTTPS
URLs and rebuild the launcher. Never publish manifests before their files.

`--base-url` when building the catalog must equal the public URL of the bucket
plus `-Prefix` (for example `-Prefix public` with a public base of
`https://cdn.example.com/public` means
`--base-url "https://cdn.example.com/public"`), otherwise `download_url`
points at the wrong path and installs fail with HTTP 404.

## Security notes

- `keys/onyx-updater.key` and `keys/updater-password.txt` are gitignored. Back
  them up offline: losing either permanently blocks future auto-updates.
- The public key in `app/src-tauri/tauri.conf.json` must match the private key.
- The panel never touches `%APPDATA%\onyx` or the launcher's account store.
- HTTPS is required for real feeds; only loopback HTTP is accepted for tests.
