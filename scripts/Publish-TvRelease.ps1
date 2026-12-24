[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Apk,
    [Parameter(Mandatory)][string]$Notes,
    [string]$Target = 'tv/compose-preview',
    [switch]$Stable
)
$ErrorActionPreference = 'Stop'
$repo = 'Huythvu/streambert'
$tools = Join-Path $env:ANDROID_HOME 'build-tools/35.0.0'
$signer = & "$tools/apksigner.bat" verify --print-certs $Apk
if ($LASTEXITCODE -or !($signer -match 'SHA-256 digest: b915b60fe7dd99495fef0b324efc41603c3c7cfd9323ff6b723ee9b7e11e2910')) { throw 'Wrong APK signer.' }
$info = & "$tools/aapt.exe" dump badging $Apk | Select-String "^package: name='tv.streambert' versionCode='([0-9]+)' versionName='([0-9]+\.[0-9]+\.[0-9]+)(-preview)?'"
if (!$info) { throw 'Unexpected app identity.' }
$groups = $info.Matches[0].Groups
if ((Split-Path $Apk -Leaf) -cne "Streambert-TV-$($groups[1].Value).apk") { throw 'Unexpected APK filename.' }
if ($Stable.IsPresent -eq $groups[3].Success) { throw 'Build channel does not match release channel.' }
$tag = 'tv-v' + $groups[2].Value
$channel = @()
if (!$Stable) { $channel += '--prerelease' }
gh release create $tag $Apk --repo $repo --target $Target --title "Streambert TV $($groups[2].Value)" --notes-file $Notes --latest=false @channel
if ($LASTEXITCODE) { throw 'GitHub publishing failed.' }
