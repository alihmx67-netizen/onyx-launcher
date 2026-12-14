# ONYX final release + desktop installation.
# 1) Package the ONYX native platform (Java 8 bytecode).
# 2) Rebuild the desktop app + NSIS installer with the final UI + runtime.
# 3) Silent-install ONYX on this machine and verify.
param()
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

Write-Host "== [1/4] packaging ONYX native platform ==" -ForegroundColor Cyan
powershell -ExecutionPolicy Bypass -File scripts\package-loader.ps1
if ($LASTEXITCODE -ne 0) { throw "package-loader failed" }

Write-Host "== [2/4] verifying native loader (selftest) ==" -ForegroundColor Cyan
powershell -ExecutionPolicy Bypass -File scripts\verify-loader.ps1
if ($LASTEXITCODE -ne 0) { throw "verify-loader failed" }

Write-Host "== [3/4] building desktop app + installer ==" -ForegroundColor Cyan
Push-Location ui
npm run build
if ($LASTEXITCODE -ne 0) { Pop-Location; throw "ui build failed" }
Pop-Location
npx --yes @tauri-apps/cli@^2 build --bundles nsis
if ($LASTEXITCODE -ne 0) { throw "tauri build failed" }

Write-Host "== [4/4] installing ONYX on this desktop ==" -ForegroundColor Cyan
$installer = Get-ChildItem "target\release\bundle\nsis" -Filter "*-setup.exe" | Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $installer) { throw "installer not found" }
Write-Host "running $($installer.FullName) /S ..."
$proc = Start-Process -FilePath $installer.FullName -ArgumentList "/S" -PassThru -Wait
if ($proc.ExitCode -ne 0) { throw "installer exit code $($proc.ExitCode)" }

# Locate the installed app and make sure a desktop shortcut exists.
$local = "$env:LOCALAPPDATA\Programs"
$installDir = $null
foreach ($root in @("$local\ONYX Launcher", "$env:LOCALAPPDATA\ONYX Launcher")) {
    if ((Test-Path (Join-Path $root "ONYX Launcher.exe")) -or (Test-Path (Join-Path $root "onyx-tauri.exe"))) {
        $installDir = $root
        break
    }
}
if (-not $installDir) {
    $hit = Get-ChildItem $local -Recurse -Depth 2 -Include "ONYX Launcher.exe", "onyx-tauri.exe" -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($hit) { $installDir = Split-Path $hit.FullName -Parent }
}
if (-not $installDir) { throw "installed ONYX launcher binary not found" }
Write-Host "installed at: $installDir"

$exeName = if (Test-Path (Join-Path $installDir "ONYX Launcher.exe")) { "ONYX Launcher.exe" } else { "onyx-tauri.exe" }

$desktop = [Environment]::GetFolderPath("Desktop")
$shortcutPath = Join-Path $desktop "ONYX Launcher.lnk"
if (-not (Test-Path $shortcutPath)) {
    $shell = New-Object -ComObject WScript.Shell
    $sc = $shell.CreateShortcut($shortcutPath)
    $sc.TargetPath = Join-Path $installDir $exeName
    $sc.WorkingDirectory = $installDir
    $sc.Description = "ONYX Launcher — Minecraft platform"
    $sc.IconLocation = Join-Path $installDir "$exeName,0"
    $sc.Save()
    Write-Host "desktop shortcut created: $shortcutPath"
}

Write-Host ""
Write-Host "INSTALL COMPLETE" -ForegroundColor Green
Write-Host "  app:      $installDir\$exeName"
Write-Host "  shortcut: $shortcutPath"
