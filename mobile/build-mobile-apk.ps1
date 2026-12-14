# Build ONYX Mobile into a signed, installable APK without Gradle.
#
# Requirements (already present on this machine):
#   - Android SDK build-tools 36.0.0 + platform android-37.0
#   - JDK 17+ on PATH (javac)
#
# Output:
#   mobile\build\ONYX-Mobile-2.0.1.apk
#   %USERPROFILE%\Desktop\ONYX Mobile 2.0.1.apk
[CmdletBinding()]
param(
  [switch]$SkipDesktopCopy
)

$ErrorActionPreference = "Stop"
$root = $PSScriptRoot
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }
$buildTools = Join-Path $sdk "build-tools\36.0.0"
$androidJar = Join-Path $sdk "platforms\android-37.0\android.jar"
$aapt2 = Join-Path $buildTools "aapt2.exe"
$d8 = Join-Path $buildTools "d8.bat"
$zipalign = Join-Path $buildTools "zipalign.exe"
$apksigner = Join-Path $buildTools "apksigner.bat"

foreach ($tool in @($aapt2, $d8, $zipalign, $apksigner, $androidJar)) {
  if (-not (Test-Path -LiteralPath $tool)) { throw "Missing Android tool: $tool" }
}

$keyDir = Join-Path (Split-Path $root -Parent) "keys"
$keystore = Join-Path $keyDir "onyx-mobile.keystore"
$passwordFile = Join-Path $keyDir "mobile-password.txt"
New-Item -ItemType Directory -Force -Path $keyDir | Out-Null

if (-not (Test-Path -LiteralPath $keystore)) {
  $chars = (48..57) + (65..90) + (97..122)
  $password = -join ($chars | Get-Random -Count 30 | ForEach-Object { [char]$_ })
  Set-Content -LiteralPath $passwordFile -Value $password -NoNewline
  $keytool = (Get-Command keytool -ErrorAction Stop).Source
  & $keytool -genkeypair -v `
    -keystore $keystore -alias onyx-mobile -keyalg RSA -keysize 3072 -validity 10000 `
    -storepass $password -keypass $password `
    -dname "CN=ONYX Mobile, OU=ONYX, O=ONYX, L=Beirut, C=LB"
  if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

if (-not (Test-Path -LiteralPath $passwordFile)) { throw "Missing $passwordFile" }

$out = Join-Path $root "build"
if (Test-Path -LiteralPath $out) { Remove-Item -LiteralPath $out -Recurse -Force }
New-Item -ItemType Directory -Force -Path $out, (Join-Path $out "gen"), (Join-Path $out "classes"), (Join-Path $out "dex") | Out-Null

Write-Host "1/6 compiling resources"
& $aapt2 compile --dir (Join-Path $root "res") -o (Join-Path $out "res.zip")
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "2/6 linking manifest + assets"
& $aapt2 link `
  -o (Join-Path $out "base.apk") `
  -I $androidJar `
  --manifest (Join-Path $root "AndroidManifest.xml") `
  -R (Join-Path $out "res.zip") `
  --java (Join-Path $out "gen") `
  --auto-add-overlay `
  --min-sdk-version 29 `
  --target-sdk-version 36 `
  -A (Join-Path $root "assets")
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "3/6 compiling Java"
$sources = @(Get-ChildItem -Path (Join-Path $root "src"), (Join-Path $out "gen") -Recurse -Filter *.java | ForEach-Object FullName)
& javac -encoding UTF-8 -source 11 -target 11 -classpath $androidJar -d (Join-Path $out "classes") @sources
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "4/6 dexing"
$classFiles = @(Get-ChildItem -Path (Join-Path $out "classes") -Recurse -Filter *.class | ForEach-Object FullName)
& $d8 --lib $androidJar --min-api 29 --output (Join-Path $out "dex") @classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "5/6 packaging"
& jar --update --file (Join-Path $out "base.apk") -C (Join-Path $out "dex") classes.dex
if ($LASTEXITCODE -ne 0) { throw "jar update failed" }
& $zipalign -f 4 (Join-Path $out "base.apk") (Join-Path $out "aligned.apk")
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "6/6 signing"
$apk = Join-Path $out "ONYX-Mobile-2.0.1.apk"
& $apksigner sign `
  --ks $keystore `
  --ks-key-alias onyx-mobile `
  --ks-pass "file:$passwordFile" `
  --key-pass "file:$passwordFile" `
  --out $apk `
  (Join-Path $out "aligned.apk")
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }

& $apksigner verify --verbose --print-certs $apk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

if (-not $SkipDesktopCopy) {
  $desktop = Join-Path $env:USERPROFILE "Desktop"
  Copy-Item -LiteralPath $apk -Destination (Join-Path $desktop "ONYX Mobile 2.0.1.apk") -Force
  Write-Host "Copied to $desktop\ONYX Mobile 2.0.1.apk"
}

$size = (Get-Item -LiteralPath $apk).Length
Write-Host ("APK ready: {0} ({1:N0} bytes)" -f $apk, $size)
