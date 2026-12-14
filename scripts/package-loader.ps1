# Package the ONYX native platform runtime:
#   runtimes/onyx-loader/onyx-loader-bootstrap.jar  (loader-api + loader-impl + onyx-api + client classes, Main-Class bootstrap)
#   runtimes/onyx-loader/onyx-client.jar            (first-party client mod jar: metadata + classes)
#   runtimes/onyx-loader/libs/*.jar                 (asm, jna)
# Usage: powershell -ExecutionPolicy Bypass -File scripts\package-loader.ps1 [-OutDir <onyx home runtimes dir>]
param(
    [string]$OutDir = ""
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

function Get-ShortPath([string]$Path) {
    if (-not (Test-Path $Path)) { return $Path }
    $item = Get-Item $Path
    $short = cmd /c "for %I in (`"$($item.FullName)`") do @echo %~sI" 2>$null
    $short = ($short | Select-Object -First 1).Trim()
    if ($short -and (-not $short.Contains(' '))) { return $short }
    return ($Path -replace '\\', '/')
}

function Compile([string]$Name, [string]$SourceDir, [string]$Dest, [string]$Cp) {
    $classes = Join-Path $root $Dest
    New-Item -ItemType Directory -Force -Path $classes | Out-Null
    $classesShort = Get-ShortPath $classes
    $sources = Join-Path $env:TEMP "onyx-sources-$Name.txt"
    Get-ChildItem -Recurse (Join-Path $root $SourceDir) -Filter *.java |
        ForEach-Object { '"' + ($_.FullName -replace '\\', '/') + '"' } | Out-File -Encoding ascii $sources
    Write-Host "compiling $Name..."
    $cpShort = ""
    if (-not [string]::IsNullOrWhiteSpace($Cp)) {
        $cpShort = ($Cp -split ';' | ForEach-Object { Get-ShortPath $_ }) -join ';'
    }
    # The platform must run on EVERY Java the game can use (8..25).
    if ([string]::IsNullOrWhiteSpace($cpShort)) {
        javac --release 8 -Xlint:-options -encoding UTF-8 -d $classesShort "@$sources"
    } else {
        javac --release 8 -Xlint:-options -encoding UTF-8 -cp $cpShort -d $classesShort "@$sources"
    }
    if ($LASTEXITCODE -ne 0) { throw "javac failed for $Name" }
    return $classes
}

# 1) Compile in dependency order: loader-api -> onyx-api -> loader-impl -> client
$apiClasses = Compile "loader-api" "loader\onyx-loader-api\src" "build\pkg\loader-api" ""
$onyxApiClasses = Compile "onyx-api" "api\onyx-api\src" "build\pkg\onyx-api" $apiClasses
$asmCp = "$(Join-Path $root 'loader\libs\asm-9.7.jar');$(Join-Path $root 'loader\libs\asm-tree-9.7.jar');$(Join-Path $root 'loader\libs\asm-commons-9.7.jar')"
$implClasses = Compile "loader-impl" "loader\onyx-loader-impl\src" "build\pkg\loader-impl" "$apiClasses;$onyxApiClasses;$asmCp"
$clientCp = "$apiClasses;$onyxApiClasses;$implClasses;$asmCp"
if (Test-Path "client\libs\jna-5.14.0.jar") { $clientCp += ";" + (Join-Path $root "client\libs\jna-5.14.0.jar") + ";" + (Join-Path $root "client\libs\jna-platform-5.14.0.jar") }
$clientClasses = Compile "client" "client\src" "build\pkg\client" $clientCp

# 2) Target directory (defaults to the dev ONYX home runtimes dir)
if ([string]::IsNullOrWhiteSpace($OutDir)) {
    $envHome = $env:ONYX_HOME
    if ([string]::IsNullOrWhiteSpace($envHome)) {
        $envHome = Join-Path $env:APPDATA "onyx"
    }
    $OutDir = Join-Path $envHome "runtimes\onyx-loader"
}
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
Write-Host "packaging into $OutDir"

# 3) libs
$libsDir = Join-Path $OutDir "libs"
New-Item -ItemType Directory -Force -Path $libsDir | Out-Null
foreach ($jar in @("loader\libs\asm-9.7.jar", "loader\libs\asm-tree-9.7.jar", "loader\libs\asm-commons-9.7.jar", "client\libs\jna-5.14.0.jar", "client\libs\jna-platform-5.14.0.jar")) {
    $src = Join-Path $root $jar
    if (Test-Path $src) { Copy-Item $src $libsDir -Force }
}

# 4) Bootstrap fat jar (all platform classes merged) with Main-Class + Class-Path
$manifest = Join-Path $env:TEMP "onyx-bootstrap-manifest.txt"
$cpEntries = @(Get-ChildItem $libsDir -Filter *.jar | ForEach-Object { "libs/$($_.Name)" })
$cpLine = $cpEntries -join " "
@"
Main-Class: net.onyx.loader.OnyxLoaderBootstrap
Implementation-Title: ONYX Native Loader Platform
Implementation-Version: 2.0.0
Class-Path: $cpLine
"@ | Out-File -Encoding ascii $manifest

$bootstrapJar = Join-Path $OutDir "onyx-loader-bootstrap.jar"
if (Test-Path $bootstrapJar) { Remove-Item $bootstrapJar -Force }
jar cfm $bootstrapJar $manifest "-C" $apiClasses "." "-C" $implClasses "." "-C" $onyxApiClasses "." "-C" $clientClasses "."
if ($LASTEXITCODE -ne 0) { throw "jar (bootstrap) failed" }

# 5) Client mod jar (metadata + client classes so validators see entrypoints)
$clientMeta = Join-Path $root "client\onyx.mod.json"
if (-not (Test-Path $clientMeta)) { throw "client\onyx.mod.json missing" }
$clientJar = Join-Path $OutDir "onyx-client.jar"
if (Test-Path $clientJar) { Remove-Item $clientJar -Force }
jar cf $clientJar "-C" (Split-Path $clientMeta) "onyx.mod.json" "-C" $clientClasses "."
if ($LASTEXITCODE -ne 0) { throw "jar (client) failed" }

# 5b) Self-contained fat jar for EXTERNAL launchers (Fabric-style profile):
#     platform classes + ASM + JNA merged into one jar, signatures stripped.
$fatStage = Join-Path $env:TEMP "onyx-fat-stage"
if (Test-Path $fatStage) { Remove-Item $fatStage -Recurse -Force }
New-Item -ItemType Directory -Force -Path $fatStage | Out-Null
$fatManifest = Join-Path $env:TEMP "onyx-fat-manifest.txt"
@"
Main-Class: net.onyx.loader.OnyxLoaderBootstrap
Implementation-Title: ONYX Native Loader (self-contained)
Implementation-Version: 2.0.0
"@ | Out-File -Encoding ascii $fatManifest
$fatJar = Join-Path $OutDir "onyx-loader-fat.jar"
if (Test-Path $fatJar) { Remove-Item $fatJar -Force }
$mergeDirs = @($apiClasses, $implClasses, $onyxApiClasses, $clientClasses)
$mergeArgs = @()
foreach ($d in $mergeDirs) { $mergeArgs += @("-C", $d, ".") }
jar cfm $fatJar $fatManifest @mergeArgs
if ($LASTEXITCODE -ne 0) { throw "jar (fat base) failed" }
Add-Type -AssemblyName System.IO.Compression.FileSystem
foreach ($lib in @("loader\libs\asm-9.7.jar", "loader\libs\asm-tree-9.7.jar", "loader\libs\asm-commons-9.7.jar", "client\libs\jna-5.14.0.jar", "client\libs\jna-platform-5.14.0.jar")) {
    $libPath = Join-Path $root $lib
    if (-not (Test-Path $libPath)) { continue }
    $zip = [System.IO.Compression.ZipFile]::OpenRead($libPath)
    foreach ($entry in $zip.Entries) {
        $name = $entry.FullName
        if ($name.StartsWith("META-INF/") -and ($name -match '\.(SF|RSA|DSA)$' -or $name -like "META-INF/SIG-*" -or $name -eq "META-INF/MANIFEST.MF" -or $name -like "META-INF/*.SF" -or $name -like "META-INF/*.RSA" -or $name -like "META-INF/*.DSA")) { continue }
        if ($name.EndsWith("/")) { continue }
        $target = Join-Path $fatStage ($name -replace '/', '\')
        New-Item -ItemType Directory -Force -Path (Split-Path $target -Parent) | Out-Null
        [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $target, $true)
    }
    $zip.Dispose()
}
jar uf $fatJar "-C" $fatStage "."
if ($LASTEXITCODE -ne 0) { throw "jar (fat libs) failed" }
Write-Host "fat jar (self-contained): $fatJar"

# 6) Also mirror into the repo-local dist folder for the installer resources
$dist = Join-Path $root "app\src-tauri\resources\onyx-loader"
New-Item -ItemType Directory -Force -Path (Join-Path $dist "libs") | Out-Null
Copy-Item $bootstrapJar $dist -Force
Copy-Item $clientJar $dist -Force
Copy-Item $fatJar $dist -Force
Copy-Item $libsDir\*.jar (Join-Path $dist "libs") -Force

Write-Host ""
Write-Host "PACKAGE-LOADER: SUCCESS" -ForegroundColor Green
Write-Host "  bootstrap: $bootstrapJar"
Write-Host "  client:    $clientJar"
