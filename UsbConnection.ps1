param([switch]$Disconnect, [switch]$ForwardOnly)
$ErrorActionPreference = 'Stop'

$adb = (Get-Command adb.exe -ErrorAction SilentlyContinue | Select-Object -First 1).Source
if (-not $adb) { $adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe' }
$phonePort = 'tcp:28894'

function Get-ReverseMapping {
    $mappings = & $adb -d reverse --list
    if ($LASTEXITCODE -ne 0) { throw 'ADB could not reach the USB phone. Unlock it and approve USB debugging.' }
    $mappings | Where-Object { $_ -match '\s+tcp:28894\s+tcp:\d+\s*$' } | Select-Object -First 1
}

function Get-LocalAddress {
    $line = (& opencode service status | Out-String).Trim()
    if ($LASTEXITCODE -ne 0 -or $line -notmatch '^http://127\.0\.0\.1:(\d+)/?$') {
        throw 'Expected OpenCode to be running on laptop loopback. Start OpenCode locally and retry.'
    }
    return "tcp:$($Matches[1])"
}

$mapping = Get-ReverseMapping
if ($Disconnect) {
    if ($mapping) {
        $destination = Get-LocalAddress
        if ($mapping -notmatch ('\s' + [regex]::Escape($destination) + '\s*$')) { throw 'This port is mapped elsewhere; nothing was changed.' }
        & $adb -d reverse --remove $phonePort
        if ($LASTEXITCODE -ne 0) { throw 'Could not remove the USB connection.' }
    }
    Write-Host 'OpenCode USB access is off. This does not change the separate internet tunnel setting.'
    return
}

$destination = Get-LocalAddress
if ($mapping -and $mapping -notmatch ('\s' + [regex]::Escape($destination) + '\s*$')) {
    throw 'USB port 28894 is already forwarded to a different destination; nothing was changed.'
}
if (-not $mapping) {
    & $adb -d reverse --no-rebind $phonePort $destination
    if ($LASTEXITCODE -ne 0) { throw 'Could not create the USB connection.' }
}
Write-Host 'USB connection is ready. The internet tunnel was not enabled.'
if ($ForwardOnly) { return }

$answer = Read-Host 'For first-time USB pairing, open OpenCode Mobile Lite, tap the empty pairing field, then type PAIR here. If already paired, press Enter and tap Open saved server on the phone'
if ($answer -cne 'PAIR') { return }
$output = & opencode pair --url http://127.0.0.1:28894 | Out-String
$link = [regex]::Match($output, 'http://127\.0\.0\.1:28894/auth/connect/[A-Za-z0-9._~-]+(?=\s|\x1b|$)')
if ($LASTEXITCODE -ne 0 -or -not $link.Success) { throw 'OpenCode did not return a usable USB pairing link.' }
# Pass the one-time link via stdin, not via arguments to the Windows adb process.
# Use the preselected field so the phone owner controls where it goes.
"input text '$($link.Value)'" | & $adb -d shell -T sh
if ($LASTEXITCODE -ne 0) { throw 'Could not enter the pairing link on the phone.' }
Write-Host 'Check the link is in OpenCode Mobile Lite, then tap Connect within five minutes.'
