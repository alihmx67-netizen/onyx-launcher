# Build the standalone ONYX Native installer (Java 8 bytecode).
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$classes = Join-Path $root "installer\build\classes"
$dist = Join-Path $root "installer\dist"
if (Test-Path $classes) { Remove-Item $classes -Recurse -Force }
if (Test-Path $dist) { Remove-Item $dist -Recurse -Force }
New-Item -ItemType Directory -Force -Path $classes, $dist | Out-Null

# javac needs short (8.3) paths because the repo path contains spaces.
function Short([string]$p) {
    $full = (Resolve-Path $p).Path
    $s = cmd /c "for %I in (`"$full`") do @echo %~sI" 2>$null
    $s = ($s | Select-Object -First 1).Trim()
    if ($s -and -not $s.Contains(' ')) { return $s }
    return $full
}

$shortRoot = Short $root
$sources = Get-ChildItem -Recurse (Join-Path $root "installer\src") -Filter *.java |
    ForEach-Object { '"' + ($_.FullName -replace '\\', '/') + '"' }
$argfile = Join-Path $env:TEMP "onyx-installer-sources.txt"
$sources | Out-File -Encoding ascii $argfile

javac --release 8 -Xlint:-options -encoding UTF-8 -d (Short $classes) "@$argfile"
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

# self test
java -cp (Short $classes) net.onyx.installer.selftest.InstallerSelfTest
if ($LASTEXITCODE -ne 0) { throw "installer self test failed" }

# installer jar
$manifest = Join-Path $env:TEMP "onyx-installer-manifest.txt"
@"
Main-Class: net.onyx.installer.OnyxInstaller
Implementation-Title: ONYX Native Installer
Implementation-Version: 2.0.0
"@ | Out-File -Encoding ascii $manifest
jar cfm (Join-Path $dist "onyx-installer.jar") $manifest "-C" $classes "."

# ship the loader + client next to the installer
$platform = Join-Path $env:APPDATA "onyx\runtimes\onyx-loader"
if (-not (Test-Path (Join-Path $platform "onyx-loader-fat.jar"))) {
    $platform = Join-Path $root "app\src-tauri\resources\onyx-loader"
}
Copy-Item (Join-Path $platform "onyx-loader-fat.jar") $dist -Force
Copy-Item (Join-Path $platform "onyx-client.jar") $dist -Force

# one-click distribution zip (keep the three files together)
$zip = Join-Path $root "installer\onyx-native-installer-2.0.0.zip"
if (Test-Path $zip) { Remove-Item $zip -Force }
Compress-Archive -Path (Join-Path $dist "*") -DestinationPath $zip -CompressionLevel Optimal
Write-Host "packaged $zip" -ForegroundColor Cyan

Write-Host ""
Write-Host "INSTALLER BUILD OK" -ForegroundColor Green
Get-ChildItem $dist | Select-Object Name, Length | Format-Table -AutoSize
