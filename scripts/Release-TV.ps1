# Run from a clean, reviewed TV branch with JDK 17, Android SDK 35 and gh on PATH.
[CmdletBinding()]
param([switch]$Stable)
$ErrorActionPreference = 'Stop'
Push-Location "$PSScriptRoot/.."
try {
    if (git status --porcelain) { throw 'Commit the reviewed version and release notes before publishing.' }
    $head = git rev-parse HEAD
    $remote = git ls-remote origin refs/heads/tv/compose-preview
    if (!$head -or !$remote -or $remote.Split()[0] -ne $head) { throw 'Push the reviewed TV branch first.' }
    & ./gradlew.bat :app:testReleaseUnitTest :app:assembleRelease
    if ($LASTEXITCODE) { throw 'Release build failed.' }
    $info = (Get-Content app/build/outputs/apk/release/output-metadata.json -Raw | ConvertFrom-Json).elements[0]
    $version = $info.versionName -replace '-preview$', ''
    $notes = "releases/tv-v$version.md"
    if (!(Test-Path $notes)) { throw "Missing $notes" }
    & "$PSScriptRoot/Sign-TvRelease.ps1"
    & "$PSScriptRoot/Publish-TvRelease.ps1" -Apk "app/build/distribution/Streambert-TV-$($info.versionCode).apk" -Notes $notes -Target $head -Stable:$Stable
} finally { Pop-Location }
