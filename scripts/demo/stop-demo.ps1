#Requires -Version 7
<#
.SYNOPSIS
    Stops the Stage 4 demo ledger started by start-demo.ps1 and removes only what that run created.

.DESCRIPTION
    Reads .local\demo\state.json, the record start-demo.ps1 writes. It then:
    - stops the API only if a process with the recorded ID, start time and java executable is
      still running;
    - removes the container only by its recorded ID, on the recorded Docker endpoint, together with
      its anonymous volume;
    - deletes .local\demo and the session's demo key and helper.

    Without a state file it changes nothing: a ledger, container or listener the demo did not create
    is never stopped or removed.
#>

$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$state = Join-Path $root '.local\demo'
$stateFile = Join-Path $state 'state.json'

if (-not (Test-Path $stateFile)) {
    Write-Host 'No demo state in .local\demo\state.json: nothing to stop. Nothing else was touched.'
    return
}
$record = Get-Content $stateFile -Raw | ConvertFrom-Json
$kept = @()

if ($record.api_pid) {
    $process = Get-Process -Id $record.api_pid -ErrorAction SilentlyContinue
    $sameStart = $process -and
        $process.StartTime.ToUniversalTime().ToString('o') -eq ([DateTime]$record.api_start_utc).ToUniversalTime().ToString('o')
    if ($process -and $sameStart -and $process.ProcessName -eq 'java') {
        Stop-Process -Id $process.Id -Force -Confirm:$false
        $process.WaitForExit(10000) | Out-Null
        Write-Host "Stopped the demo API (process $($process.Id))."
    } elseif ($process) {
        Write-Warning "Process $($record.api_pid) is not the demo API any more (different start time or program). Left running."
        $kept += 'process'
    } else {
        Write-Host 'The demo API had already exited.'
    }
}

if ($record.container_id) {
    $inspect = docker --host $record.docker_host inspect --format '{{.Id}}' $record.container_id 2>$null
    if ($LASTEXITCODE -eq 0 -and $inspect -eq $record.container_id) {
        docker --host $record.docker_host rm -f -v $record.container_id *> $null
        if ($LASTEXITCODE -eq 0) {
            Write-Host 'Removed the demo PostgreSQL container and its volume.'
        } else {
            Write-Warning "Could not remove container $($record.container_id.Substring(0, 12))."
            $kept += 'container'
        }
    } else {
        Write-Host 'The demo container was already gone.'
    }
}

$global:LedgerDemoAdminKey = $null
Remove-Variable -Name LedgerDemoAdminKey, LedgerDemoProcess -Scope Global -ErrorAction SilentlyContinue
Remove-Item Function:Invoke-Ledger -ErrorAction SilentlyContinue

if ($kept.Count -eq 0) {
    Start-Sleep -Milliseconds 500
    Remove-Item -Recurse -Force $state -Confirm:$false
    Write-Host 'Removed .local\demo.'
    Write-Host 'Demo stopped.' -ForegroundColor Green
} else {
    Write-Warning "Kept .local\demo because the $($kept -join ' and ') could not be removed safely. Fix that, then run this again."
}
