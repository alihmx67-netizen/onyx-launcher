# Curated mod catalog

ONYX shows mods from an **owner-curated static catalog** on the Mod Catalog
page (`#/catalog`). The launcher never invents entries: if no catalog URL is
configured, the page says so and lists nothing.

The catalog is a plain JSON file plus the jar files it references. It is not a
store, has no payments, and exposes no user or account data.

## Where the launcher reads the catalog

Priority order:

1. `ONYX_MODS_CATALOG_URL` environment variable
2. `mods_catalog_url` in the launcher settings (`settings_set`)
3. `ONYX_MODS_CATALOG_URL` compiled into the binary

The URL must be **HTTPS**. Plain HTTP is accepted only for
`localhost`/`127.0.0.1` during development. If the value is empty the Mod
Catalog page reports that this build has no catalog; nothing is downloaded.

For production, bake the public URL in at build time:

```powershell
$env:ONYX_MODS_CATALOG_URL = "https://cdn.example.com/mods/catalog.json"
npm run tauri build
```

## File format (version 1)

`catalog.json` is UTF-8 JSON:

```json
{
  "version": 1,
  "mods": [
    {
      "id": "onyx_first_mod",
      "name": "ONYX First Mod",
      "version": "1.0.0",
      "summary": "One-line description shown in the list.",
      "description": "Longer text shown under Details.",
      "authors": ["ONYX Team"],
      "categories": ["Utility"],
      "loaders": ["onyx"],
      "game_versions": ["*"],
      "icon_url": null,
      "homepage": null,
      "file_name": "onyx-first-mod-1.0.0.jar",
      "download_url": "https://cdn.example.com/mods/onyx-first-mod-1.0.0.jar",
      "sha256": "29b684efb14df60919f7468917226d909e8dc46520f145c76556e999281fe55b",
      "size": 3501
    }
  ]
}
```

### Required fields

| Field | Rule |
| --- | --- |
| `id` | Lowercase `[a-z][a-z0-9_-]*`, max 64 chars, unique |
| `name` | Non-empty display name |
| `version` | Non-empty version string |
| `file_name` | Ends in `.jar`, no `/`, `\` or `..`, max 160 chars, unique |
| `download_url` | HTTPS (loopback HTTP allowed for tests) |
| `sha256` | Exactly 64 hex characters |
| `size` | Optional; bytes, max 256 MB. When present it is enforced |

Optional fields: `summary`, `description`, `authors`, `categories`, `loaders`,
`game_versions`, `icon_url`, `homepage`.

`version` must be `0`, `1` or omitted. Unknown versions are rejected rather than
guessed. A catalog may contain at most 500 mods.

### Compatibility

- `loaders`: `["*"]` or a list such as `["onyx"]`, `["fabric"]`, `["quilt"]`.
  Empty means "any loader".
- `game_versions`: `["*"]` or exact Minecraft versions such as `["1.21.4",
  "26.2"]`. Empty means "any version".
- Vanilla instances cannot load mods. ONYX Native is the default; Fabric is
  optional and uses loader `fabric`.
- A mod must also pass the jar checks below before it is placed on disk.

## Install safety

On **Install** the backend:

1. Re-fetches the catalog and confirms the mod id.
2. Checks the instance loader and Minecraft version.
3. Downloads to a staging file next to the final jar using the shared download
   engine (`.part` resume, atomic rename).
4. Verifies `sha256` and, when supplied, `size`.
5. Opens the jar and validates `onyx.mod.json` / `fabric.mod.json`, the declared
   mod id, and the loader.
6. Only after all checks pass does it move the previous version to
   `mods/.onyx-trash` and put the new jar in place. This also applies when the
   catalog republishes the same `file_name`: the old bytes go to trash, never
   deleted.

A failed download or invalid jar leaves the previously installed version
untouched. Catalog downloads never execute code; the game loads the jar on the
next launch like any other mod.

The hash protects the bytes between the manifest and the launcher. It is not a
signature: the catalog host and the owner's account are part of the trust
boundary. Keep the R2/Pages account secured, serve over HTTPS, and review every
jar before publishing it.

## Hosting on Cloudflare R2

Suggested bucket layout:

```text
onyx-mods/
  catalog.json
  jars/onyx-first-mod-1.0.0.jar
```

Upload with Wrangler, then point a custom domain (or the `r2.dev` development
URL) at the bucket:

```powershell
npx wrangler r2 object put "onyx-mods/catalog.json" `
  --file .\catalog-out\catalog.json `
  --content-type application/json `
  --cache-control "public, max-age=60"

npx wrangler r2 object put "onyx-mods/jars/onyx-first-mod-1.0.0.jar" `
  --file .\catalog-out\onyx-first-mod-1.0.0.jar `
  --content-type application/java-archive `
  --cache-control "public, max-age=31536000, immutable"
```

Publish jars first and `catalog.json` last so clients never see a manifest
before its files exist. Keep the catalog cache short (it changes when a mod is
updated) and jar caches long (file names are versioned).

Then build the launcher with:

```powershell
$env:ONYX_MODS_CATALOG_URL = "https://cdn.example.com/catalog.json"
npm run tauri build
```

R2's public URL must allow `GET`. Native launcher downloads do not need CORS,
but enabling `GET` from your site is harmless if a web preview is added later.

## Building a catalog from jar files

`admin/catalog.mjs` hashes real jars and writes a catalog, so hashes cannot be
hand-typed wrong:

```powershell
node admin/catalog.mjs `
  --source .\catalog-source.json `
  --jars .\jars `
  --out .\catalog-out `
  --base-url "https://cdn.example.com/jars"
```

`catalog-source.json` is an array (or `{ "mods": [...] }`) of entries with a
local `file` plus the display fields from the schema. The script copies each jar
into `--out`, fills `file_name`, `sha256` and `size`, rejects duplicate ids/files
and unsafe names, and writes `catalog.json` without a BOM. See
[`admin/catalog.example.json`](../admin/catalog.example.json).

## Local test

```powershell
node admin/catalog.mjs --source .\admin\catalog.example.json `
  --jars .\sample-mods\onyx-first-mod\build\libs `
  --out "$env:TEMP\onyx-mod-catalog" `
  --base-url "http://127.0.0.1:8788"

python -m http.server 8788 --bind 127.0.0.1 `
  --directory "$env:TEMP\onyx-mod-catalog"

$env:ONYX_MODS_CATALOG_URL = "http://127.0.0.1:8788/catalog.json"
.\target\debug\onyx-tauri.exe
```

Open **Mod Catalog**, choose an ONYX instance, and install the sample. The jar
should appear in the instance's `mods` folder and on the Mods page.

## Troubleshooting

- **Catalog not configured** — no URL is compiled in, in the environment, or in
  settings. This is not an error.
- **“Unsupported mod catalog version”** — the file declares a newer schema.
- **“Requires loader / Requires Minecraft”** — the instance does not match the
  entry. Create a matching instance; the launcher does not fake compatibility.
- **Hash mismatch** — the jar on the CDN differs from the catalog. Re-upload the
  exact file and rebuild the manifest.
- **duplicate file name / id** — each jar and id may appear only once.
