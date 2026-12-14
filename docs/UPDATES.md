# Launcher updates

ONYX uses the Tauri v2 updater plugin. Updates are announced by a static JSON
feed, downloaded by the launcher, verified against the ONYX minisign public key,
and then handed to the Windows installer. Unsigned or tampered packages are
never executed.

## How it works

1. The launcher reads `ONYX_UPDATE_URL` (compile time or environment) or the
   `update_feed_url` setting.
2. At startup it silently checks the feed and, if a newer version is announced,
   shows a center-screen prompt with the release notes.
3. **Update now** downloads the installer, verifies its signature and the
   version bound into that signature, launches the NSIS installer in passive
   mode, and exits so the installer can replace the executable.
4. NSIS relaunches the new build.

If no feed is configured the check is silent; the launcher never shows a fake
update prompt. Settings → **Launcher updates** can run a manual check.

## Feed format

`latest.json`:

```json
{
  "version": "2.0.1",
  "notes": "What changed…",
  "pub_date": "2026-12-12T10:00:00Z",
  "platforms": {
    "windows-x86_64": {
      "signature": "<base64 minisign signature>",
      "url": "https://updates.example.com/onyx/ONYX%20Launcher_2.0.1_x64-setup.exe"
    }
  }
}
```

The file must be UTF-8 **without a BOM**, and the artifact URL must be HTTPS in
production. The signature is produced from the exact installer bytes with the
app version embedded in the trusted comment (`--app-version`). The launcher is
configured with `requireSignedVersion: true`, so a manifest that announces a
different version than the one signed is rejected.

## Publishing with the owner panel

See [`admin/README.md`](../admin/README.md). The panel is standalone, local, and
has no access to launcher accounts. It signs the installer, writes `latest.json`
and `SHA256SUMS.txt`, and can verify a public feed URL after upload.

Manual alternative:

```powershell
npx @tauri-apps/cli@2 signer sign `
  -f keys/onyx-updater.key `
  --app-version 2.0.1 `
  "target/release/bundle/nsis/ONYX Launcher_2.0.1_x64-setup.exe"
```

Then put the single-line base64 string from the `.sig` file into
`platforms.windows-x86_64.signature`.

Cloudflare R2 publishing (updates and the mod catalog together):

```powershell
npx --yes wrangler@latest login
.\admin\publish-r2.ps1 -Bucket onyx `
  -UpdateDir "$env:TEMP\onyx-update-feed" `
  -CatalogDir ".\catalog-out" `
  -Prefix "public"
```

The helper uploads artifacts before manifests. See
[`admin/README.md`](../admin/README.md) and
[`docs/MOD_CATALOG.md`](MOD_CATALOG.md).

## Configuring the launcher feed

Production builds should bake the URL in at compile time:

```powershell
$env:ONYX_UPDATE_URL = "https://updates.example.com/onyx/latest.json"
npm run tauri build
```

For CI, set the repository variable `ONYX_UPDATE_URL`; the release workflow
passes it to the Rust build. Without it, builds have no feed and only manual
checks report “no feed configured”.

Local testing over HTTP is accepted only for `localhost`/`127.0.0.1`, or when
the plugin's dangerous insecure transport flag is explicitly enabled (do not
ship that).

## CI secrets

| Name | Value |
| --- | --- |
| `TAURI_SIGNING_PRIVATE_KEY` | Full contents of `keys/onyx-updater.key` |
| `TAURI_SIGNING_PRIVATE_KEY_PASSWORD` | Password from `keys/updater-password.txt` |
| `ONYX_UPDATE_URL` (variable) | Public `latest.json` URL baked into the build |

The Windows release job signs updater artifacts and verifies that a `.sig` file
exists before uploading. `latest.json` is published through `tauri-action` with
`updaterJsonPreferNsis`.

## Key safety

- The key pair lives in `keys/` and is gitignored. Back up both files offline.
- Losing the private key or its password means no future build can update
  installed copies.
- Rotating the key requires shipping one release that trusts the new public key
  (or a manual reinstall).

## Troubleshooting

- **“This build has no update feed configured yet.”** The build has no
  `ONYX_UPDATE_URL`; set it and rebuild.
- **Update check fails while the feed is reachable.** Check for a UTF-8 BOM or
  malformed `pub_date`/semver. The updater rejects malformed JSON silently to
  the user and logs the reason.
- **Download fails only over HTTP.** Production requires HTTPS; loopback is the
  only HTTP exception.
- **Installer runs but version does not change.** The artifact was built with a
  different version than the manifest; rebuild with the matching version.
