# Upload ONYX update and mod-catalog files to Cloudflare R2.
#
# Prerequisites:
#   npx --yes wrangler@latest login
#   # or set CLOUDFLARE_API_TOKEN / CLOUDFLARE_ACCOUNT_ID
#
# Example:
#   .\admin\publish-r2.ps1 -Bucket onyx `
#     -UpdateDir "$env:TEMP\onyx-update-feed" `
#     -CatalogDir ".\catalog-out" `
#     -Prefix "public"
#
# Manifests are uploaded last so clients never see a feed before its files.
[CmdletBinding()]
param(
  [string]$Bucket,
  [string]$UpdateDir,
  [string]$CatalogDir,
  [string]$Prefix = "",
  [switch]$DryRun
)

$ErrorActionPreference = "Stop"

# Read the owner panel's saved R2 settings (admin/config.json). Explicit
# parameters still win, so this stays scriptable.
$configPath = Join-Path $PSScriptRoot "config.json"
if (Test-Path -LiteralPath $configPath) {
  try {
    $config = Get-Content -LiteralPath $configPath -Raw | ConvertFrom-Json
    $r2 = $config.r2
    if ($r2) {
      if (-not $Bucket) { $Bucket = $r2.bucket }
      if (-not $Prefix) { $Prefix = $r2.prefix }
      if ($r2.accountId) { $env:CLOUDFLARE_ACCOUNT_ID = $r2.accountId }
      if ($r2.apiToken) { $env:CLOUDFLARE_API_TOKEN = $r2.apiToken }
    }
  } catch {
    Write-Warning "Could not read admin/config.json: $($_.Exception.Message)"
  }
}

if (-not $Bucket) { throw "No R2 bucket configured. Save one in the owner panel or pass -Bucket." }
if (-not $UpdateDir -and -not $CatalogDir) {
  throw "Pass -UpdateDir and/or -CatalogDir."
}

function Get-ContentType([string]$name) {
  switch ([IO.Path]::GetExtension($name).ToLowerInvariant()) {
    ".json" { return "application/json" }
    ".exe" { return "application/vnd.microsoft.portable-executable" }
    ".jar" { return "application/java-archive" }
    ".sig" { return "text/plain; charset=utf-8" }
    ".txt" { return "text/plain; charset=utf-8" }
    default { return "application/octet-stream" }
  }
}

function Get-CacheControl([string]$name) {
  switch ([IO.Path]::GetExtension($name).ToLowerInvariant()) {
    ".json" { return "public, max-age=60" }
    ".txt" { return "public, max-age=60" }
    default { return "public, max-age=31536000, immutable" }
  }
}

function Get-ObjectKey([string]$name) {
  $parts = @($Prefix.Trim("/"), $name) | Where-Object { $_ }
  return ($parts -join "/")
}

function Send-One([string]$path) {
  $name = Split-Path $path -Leaf
  $key = Get-ObjectKey $name
  $target = "$Bucket/$key"
  Write-Host "  -> $target"
  if ($DryRun) { return }
  $wranglerArgs = @(
    "--yes", "wrangler", "r2", "object", "put", $target,
    "--file", $path,
    "--content-type", (Get-ContentType $name),
    "--cache-control", (Get-CacheControl $name)
  )
  & npx @wranglerArgs
  if ($LASTEXITCODE -ne 0) { throw "wrangler failed for $name (exit $LASTEXITCODE)" }
}

function Send-ImmutableThenManifest([string]$dir, [string]$manifest) {
  $files = Get-ChildItem -LiteralPath $dir -File | Sort-Object Name
  $manifestFile = $files | Where-Object { $_.Name -eq $manifest } | Select-Object -First 1
  if (-not $manifestFile) { throw "$manifest not found in $dir" }
  foreach ($file in ($files | Where-Object { $_.Name -ne $manifest })) {
    Send-One $file.FullName
  }
  Send-One $manifestFile.FullName
}

if ($CatalogDir) {
  Write-Host "Mod catalog:"
  Send-ImmutableThenManifest $CatalogDir "catalog.json"
}

if ($UpdateDir) {
  Write-Host "Launcher update:"
  Send-ImmutableThenManifest $UpdateDir "latest.json"
}

Write-Host "Done. Bucket: $Bucket; prefix: '$Prefix'."
