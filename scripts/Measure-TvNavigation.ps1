# Start with the first poster focused in Trending movies. Runs a reversible
# horizontal D-pad sequence on the specified emulator, without launching the app.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^emulator-[0-9]+$')][string]$Serial,
    [ValidateRange(1,20)][int]$Runs = 3
)

$ErrorActionPreference = 'Stop'
$adb = Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe'
function Invoke-StreambertShell([string]$Command) {
    $out = & $adb -s $Serial shell $Command
    if ($LASTEXITCODE) { throw 'Android shell failed' }
    $out
}
function Read-Metric([string]$Report,[string]$Pattern) {
    if ($Report -match $Pattern) { return [int]$Matches[1] }
    throw "Metric missing from Android report ($Pattern)"
}

$package = (Invoke-StreambertShell 'dumpsys package tv.streambert') -join "`n"
$build = Read-Metric $package 'versionCode=(\d+)'
foreach ($run in 1..$Runs) {
    $activity = Invoke-StreambertShell 'dumpsys activity activities'
    if (!($activity -match 'mResumedActivity.*tv\.streambert/')) {
        throw 'Open Streambert TV and focus the first Trending movies poster.'
    }
    $report = (Invoke-StreambertShell 'dumpsys gfxinfo tv.streambert reset >/dev/null; for k in 22 22 22 22 22 22 21 21 21 21 21 21; do input keyevent $k; sleep 0.25; done; sleep 2; dumpsys gfxinfo tv.streambert; dumpsys meminfo tv.streambert') -join "`n"
    [pscustomobject]@{
        Build = $build
        Run = $run
        Frames = Read-Metric $report 'Total frames rendered:\s+(\d+)'
        LateFrames = Read-Metric $report 'Janky frames:\s+(\d+)'
        MedianMs = Read-Metric $report '50th percentile:\s+(\d+)ms'
        P95Ms = Read-Metric $report '95th percentile:\s+(\d+)ms'
        PssKiB = Read-Metric $report 'TOTAL(?: PSS)?:\s+(\d+)'
    }
}
