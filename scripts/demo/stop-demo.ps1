#Requires -Version 7
<#
.SYNOPSIS
    Stops the Stage 4 demo ledger started by start-demo.ps1 and removes everything it created.

.DESCRIPTION
    Stops the API listening on the demo port (the real JVM, even when java on PATH is a launcher),
    removes the ledger-demo-db container and its anonymous volume, deletes .local\demo and clears the
    demo keys from this session. It touches nothing else: not your docker compose database or volume.
#>
param([int]$Port = 8080)

$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$state = Join-Path $root '.local\demo'

$listeners = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
foreach ($owner in ($listeners.OwningProcess | Sort-Object -Unique)) {
    $process = Get-Process -Id $owner -ErrorAction SilentlyContinue
    # Only stop the demo API: a java process started with the demo's working directory.
    $commandLine = (Get-CimInstance Win32_Process -Filter "ProcessId=$owner").CommandLine
    if ($process -and $process.ProcessName -eq 'java' -and $commandLine -like '*financial-ledger-api*') {
        Stop-Process -Id $owner -Force -Confirm:$false
        Write-Host "Stopped the demo API (process $owner)."
    } elseif ($process) {
        Write-Warning "Port $Port is held by $($process.ProcessName) ($owner), which is not the demo API. Left running."
    }
}

docker rm -f -v ledger-demo-db *> $null
if ($LASTEXITCODE -eq 0) { Write-Host 'Removed the ledger-demo-db container and its volume.' }

if (Test-Path $state) {
    Start-Sleep -Milliseconds 500
    Remove-Item -Recurse -Force $state -Confirm:$false
    Write-Host 'Removed .local\demo.'
}

Remove-Item Env:LEDGER_HMAC_KEY, Env:LEDGER_ADMIN_KEY, Env:LEDGER_CHECKPOINT_DIR, Env:DB_URL -ErrorAction SilentlyContinue
Remove-Item Function:Invoke-Ledger -ErrorAction SilentlyContinue
Write-Host 'Demo stopped.' -ForegroundColor Green
