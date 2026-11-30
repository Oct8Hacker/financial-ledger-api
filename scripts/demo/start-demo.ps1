#Requires -Version 7
<#
.SYNOPSIS
    Starts a disposable ledger for the Stage 4 live demo (docs/demo/stage-4-demo.md).

.DESCRIPTION
    Dot-source it from the repository root so the demo helper stays in your session:

        . .\scripts\demo\start-demo.ps1

    It starts PostgreSQL 18 in its own container (ledger-demo-db) on 127.0.0.1:5433 with an
    anonymous volume, writes a genesis checkpoint to .local\demo\checkpoints, generates throwaway
    LEDGER_HMAC_KEY and LEDGER_ADMIN_KEY values in this session's environment (never printed), and
    starts the packaged API on 127.0.0.1:8080. Your normal docker compose database is not touched.
    Stop everything with .\scripts\demo\stop-demo.ps1.
#>
param(
    [int]$Port = 8080,
    [int]$DbPort = 5433
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$jar = Join-Path $root 'target\financial-ledger-api-0.0.1-SNAPSHOT.jar'
$state = Join-Path $root '.local\demo'
$container = 'ledger-demo-db'

if (-not (Test-Path $jar)) {
    throw "No packaged API at $jar. Build it first: .\mvnw.cmd -B -DskipTests package"
}
if (Test-Path $state) {
    throw "A demo is already set up in $state. Run .\scripts\demo\stop-demo.ps1 first."
}
foreach ($p in $Port, $DbPort) {
    if (Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue) {
        throw "Port $p is already in use. Stop whatever is listening there, or pass -Port / -DbPort."
    }
}

New-Item -ItemType Directory -Force (Join-Path $state 'checkpoints') | Out-Null

Write-Host "Starting PostgreSQL 18 ($container on 127.0.0.1:$DbPort)..."
docker run -d --rm --name $container -p "127.0.0.1:${DbPort}:5432" `
    -e POSTGRES_DB=ledger -e POSTGRES_USER=ledger -e POSTGRES_PASSWORD=ledger_local_only postgres:18 | Out-Null
if ($LASTEXITCODE -ne 0) { throw "docker run failed. Is Docker Desktop running?" }
$deadline = (Get-Date).AddSeconds(60)
do {
    Start-Sleep -Milliseconds 500
    docker exec $container pg_isready -h 127.0.0.1 -U ledger -d ledger *> $null
} until ($LASTEXITCODE -eq 0 -or (Get-Date) -gt $deadline)
if ($LASTEXITCODE -ne 0) { throw "PostgreSQL did not become ready within 60 s." }

# Genesis checkpoint: exactly the record CheckpointStore.Anchor.encode() writes, with a LF line ending.
$stamp = [DateTime]::UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'")
[IO.File]::WriteAllText((Join-Path $state 'checkpoints\0000000000.anchor'), "0|null|$('0' * 64)|$stamp`n")

# Throwaway keys for this demo only. They live in this session's environment and are never printed.
$env:LEDGER_HMAC_KEY = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
$env:LEDGER_ADMIN_KEY = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
$env:LEDGER_CHECKPOINT_DIR = Join-Path $state 'checkpoints'
$env:DB_URL = "jdbc:postgresql://127.0.0.1:$DbPort/ledger"

Write-Host "Starting the API on 127.0.0.1:$Port (log: .local\demo\api.log)..."
Start-Process java -ArgumentList '-jar', "`"$jar`"", '--server.address=127.0.0.1', "--server.port=$Port" `
    -WorkingDirectory $state -WindowStyle Hidden `
    -RedirectStandardOutput (Join-Path $state 'api.log') -RedirectStandardError (Join-Path $state 'api.err')

$global:LedgerBase = "http://127.0.0.1:$Port"
$deadline = (Get-Date).AddSeconds(90)
$healthy = $false
do {
    Start-Sleep -Seconds 1
    try {
        $healthy = (Invoke-WebRequest "$global:LedgerBase/v1/health" -NoProxy -SkipHttpErrorCheck).StatusCode -eq 200
    } catch { $healthy = $false }
} until ($healthy -or (Get-Date) -gt $deadline)
if (-not $healthy) { throw "The API did not become healthy within 90 s. See .local\demo\api.log." }

<#
.SYNOPSIS
    Calls the demo API and prints the status, Location and JSON body.
.EXAMPLE
    Invoke-Ledger POST /v1/transfers @{ amount = 300 } -Key $key
    Invoke-Ledger GET /v1/reconciliation -Admin
#>
function global:Invoke-Ledger {
    param(
        [Parameter(Mandatory)][ValidateSet('GET', 'POST', 'PUT', 'PATCH', 'DELETE')][string]$Method,
        [Parameter(Mandatory)][string]$Path,
        [hashtable]$Body,
        [string]$Key,
        [switch]$Admin,
        [switch]$Quiet
    )
    $headers = @{}
    if ($Key) { $headers['Idempotency-Key'] = $Key }
    if ($Admin) { $headers['X-Admin-Key'] = $env:LEDGER_ADMIN_KEY }
    $request = @{ Method = $Method; Uri = "$global:LedgerBase$Path"; Headers = $headers; NoProxy = $true;
        SkipHttpErrorCheck = $true }
    if ($Body) { $request.Body = ($Body | ConvertTo-Json -Compress); $request.ContentType = 'application/json' }
    $response = Invoke-WebRequest @request
    $raw = [Text.Encoding]::UTF8.GetString($response.RawContentStream.ToArray())
    $location = $response.Headers['Location'] | Select-Object -First 1
    $json = if ($raw) { $raw | ConvertFrom-Json } else { $null }
    if (-not $Quiet) {
        $line = "HTTP $($response.StatusCode)"
        if ($location) { $line += "   Location: $location" }
        Write-Host $line -ForegroundColor Cyan
        if ($json) { Write-Host ($json | ConvertTo-Json -Depth 6) }
    }
    [pscustomobject]@{ Status = [int]$response.StatusCode; Location = $location; Raw = $raw; Json = $json }
}

Write-Host "Demo ledger ready at $global:LedgerBase. Use Invoke-Ledger; stop with .\scripts\demo\stop-demo.ps1." `
    -ForegroundColor Green
