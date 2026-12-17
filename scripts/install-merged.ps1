param(
    [string]$Adb = 'adb.exe',
    [switch]$NoReboot
)

$ErrorActionPreference = 'Stop'
$apk = Join-Path $PSScriptRoot 'K90-AirDrop-merged-v0.4.8.apk'
if (-not (Test-Path $apk)) { throw "APK not found: $apk" }
if (-not (Test-Path $Adb)) {
    $found = Get-Command adb.exe -ErrorAction SilentlyContinue
    if (-not $found) { throw "adb not found; pass -Adb <path-to-adb.exe>" }
    $Adb = $found.Source
}

$devices = (& $Adb devices 2>&1 | Out-String)
if ($devices -notmatch '(?m)^\S+\s+device\s*$') {
    throw "No authorized ADB device. Phone: $devices"
}

& $Adb push $apk /data/local/tmp/k90-merged.apk
if ($LASTEXITCODE -ne 0) { throw 'adb push failed' }

$install = & $Adb shell "su -c 'chmod 644 /data/local/tmp/k90-merged.apk; chcon u:object_r:shell_data_file:s0 /data/local/tmp/k90-merged.apk; pm install -r --user 0 /data/local/tmp/k90-merged.apk'" 2>&1 | Out-String
Write-Output $install
if ($install -notmatch 'Success') { throw 'pm install failed' }

$version = & $Adb shell "dumpsys package org.annibale.xoscompat | grep -E 'versionName|versionCode' | head -3" 2>&1 | Out-String
Write-Output $version

$uninstall = & $Adb shell "su -c 'pm uninstall --user 0 io.github.wxxsfxyzm.miairdrop.coex'" 2>&1 | Out-String
Write-Output $uninstall

if (-not $NoReboot) {
    & $Adb reboot
    Write-Output 'Phone rebooted. Unlock it, wait for watcher, then verify hooks in logcat.'
}
