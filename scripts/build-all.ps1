# ONYX full build orchestrator
# Usage: powershell -ExecutionPolicy Bypass -File scripts\build-all.ps1 [-Release]
param(
    [switch]$Release
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

Write-Host "== [1/4] Rust core tests ==" -ForegroundColor Cyan
cargo test
if ($LASTEXITCODE -ne 0) { throw "core tests failed" }

Write-Host "== [2/4] ONYX Native Loader ==" -ForegroundColor Cyan
powershell -ExecutionPolicy Bypass -File scripts\verify-loader.ps1
if ($LASTEXITCODE -ne 0) { throw "loader build failed" }

Write-Host "== [3/4] UI ==" -ForegroundColor Cyan
Push-Location ui
npm ci
npm run build
Pop-Location
if ($LASTEXITCODE -ne 0) { throw "ui build failed" }

Write-Host "== [4/4] Desktop app ==" -ForegroundColor Cyan
if ($Release) {
    npx --yes @tauri-apps/cli@^2 build --bundles nsis
} else {
    cargo build -p onyx-tauri
}
if ($LASTEXITCODE -ne 0) { throw "app build failed" }

Write-Host ""
Write-Host "ONYX build complete." -ForegroundColor Green
if ($Release) {
    Write-Host "Binary: target\release\onyx-tauri.exe"
    Write-Host "Installer: target\release\bundle\nsis\"
}
