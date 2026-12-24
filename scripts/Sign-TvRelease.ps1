[CmdletBinding()]
param(
    [string]$InputApk = "$PSScriptRoot/../app/build/outputs/apk/release/app-release-unsigned.apk",
    [string]$Destination = "$PSScriptRoot/../app/build/distribution",
    [string]$SigningDirectory = "$env:LOCALAPPDATA/StreambertTV/Signing"
)
$ErrorActionPreference = 'Stop'
$tools = Join-Path $env:ANDROID_HOME 'build-tools/35.0.0'
$key = Join-Path $SigningDirectory 'streambert.p12'
$secretFile = Join-Path $SigningDirectory 'password.dpapi'
$info = & "$tools/aapt.exe" dump badging $InputApk | Select-String "^package: name='tv.streambert' versionCode='([0-9]+)'"
if (!$info) { throw 'Expected a Streambert TV APK.' }
$code = $info.Matches[0].Groups[1].Value
New-Item -ItemType Directory -Force $Destination | Out-Null
$out = Join-Path $Destination "Streambert-TV-$code.apk"
if (Test-Path $out) { throw "Output already exists. Use a new destination or increment versionCode." }
$password = Get-Content -LiteralPath $secretFile -Raw | ForEach-Object { ConvertTo-SecureString $_.Trim() }
try {
    $env:STREAMBERT_KS_PASS = [Net.NetworkCredential]::new('', $password).Password
    & "$tools/apksigner.bat" sign --ks $key --ks-key-alias streambert --ks-pass env:STREAMBERT_KS_PASS --out $out $InputApk
    if ($LASTEXITCODE) { throw 'APK signing failed.' }
} finally {
    Remove-Item Env:STREAMBERT_KS_PASS -ErrorAction SilentlyContinue
    $password.Dispose()
}
& "$tools/apksigner.bat" verify --verbose --print-certs $out
if ($LASTEXITCODE) { throw 'APK verification failed.' }
Get-FileHash $out -Algorithm SHA256
