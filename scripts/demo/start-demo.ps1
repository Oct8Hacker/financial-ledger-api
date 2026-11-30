#Requires -Version 7
<#
.SYNOPSIS
    Starts a disposable ledger for the Stage 4 live demo (docs/demo/stage-4-demo.md).

.DESCRIPTION
    Dot-source it from the repository root so the demo helper stays in your session:

        . .\scripts\demo\start-demo.ps1

    It refuses to start unless Docker points at the local engine, the demo ports are free and no
    earlier demo state exists. It then starts PostgreSQL 18 in a uniquely named container on
    127.0.0.1:5433 and writes a genesis checkpoint to .local\demo\checkpoints. It starts the
    packaged API on 127.0.0.1:8080, with an environment built from scratch: inherited SPRING_*,
    DB_*, LEDGER_* and JVM option variables are dropped, and only the demo's database, keys and
    checkpoint folder are passed. The keys are generated for this demo, kept in this session only
    and never printed or exported.

    It records the container ID, the Docker endpoint and the JVM's process ID and start time in
    .local\demo\state.json. stop-demo.ps1 removes only what that file names. The file is held
    with an exclusive lock from the moment it is claimed until startup has finished or failed, so a
    stop run during startup refuses instead of consuming an incomplete record.

    -PauseAfterClaimSeconds is for testing only: it holds the claimed, still-empty record that long
    before the first resource starts.
#>
param(
    [int]$Port = 8080,
    [int]$DbPort = 5433,
    [int]$PauseAfterClaimSeconds = 0
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$jar = Join-Path $root 'target\financial-ledger-api-0.0.1-SNAPSHOT.jar'
$state = Join-Path $root '.local\demo'

# Environment variables that can redirect the API's database, migrations, profile or JVM. Spring
# also accepts dotted and hyphenated spellings, so names are compared after normalizing.
function Test-InheritedOverride([string]$Name) {
    $normal = $Name.ToUpperInvariant().Replace('.', '_').Replace('-', '_')
    return $normal.StartsWith('SPRING_') -or $normal.StartsWith('DB_') -or $normal.StartsWith('LEDGER_') -or
        $normal.StartsWith('SERVER_') -or $normal.StartsWith('LOGGING_') -or
        $normal -in 'JAVA_TOOL_OPTIONS', '_JAVA_OPTIONS', 'JDK_JAVA_OPTIONS', 'CLASSPATH'
}

# A ProcessStartInfo whose environment is the current one minus every override above.
function New-CleanStartInfo([string]$FileName, [string[]]$Arguments) {
    $info = [Diagnostics.ProcessStartInfo]::new($FileName)
    foreach ($argument in $Arguments) { $info.ArgumentList.Add($argument) }
    $info.UseShellExecute = $false
    foreach ($name in @($info.Environment.Keys)) {
        if (Test-InheritedOverride $name) { $info.Environment.Remove($name) | Out-Null }
    }
    return $info
}

# The Docker endpoint every call is pinned to. Only the local engine is accepted.
$dockerHost = if ($env:DOCKER_HOST) { $env:DOCKER_HOST } else {
    (docker context inspect --format '{{.Endpoints.docker.Host}}' 2>$null | Select-Object -First 1)
}
if ($dockerHost -notmatch '^(npipe|unix)://') {
    throw "Docker does not point at the local engine (DOCKER_HOST or the docker context is remote). Nothing was started."
}
function Invoke-Docker { docker --host $dockerHost @args }

if (-not (Test-Path $jar)) {
    throw "No packaged API at $jar. Build it first: .\mvnw.cmd -B -DskipTests package"
}
foreach ($p in $Port, $DbPort) {
    if (Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue) {
        throw "Port $p is already in use. Nothing was started. Stop whatever is listening there, or pass -Port / -DbPort."
    }
}

# The real JVM binary, not a launcher such as Oracle's javapath redirector, so the recorded
# process ID is the process that listens on the port.
$probe = New-CleanStartInfo 'java' @('-XshowSettings:properties', '-version')
$probe.RedirectStandardError = $true
$probe.RedirectStandardOutput = $true
$probeProcess = [Diagnostics.Process]::Start($probe)
$settings = $probeProcess.StandardError.ReadToEnd()
$probeProcess.WaitForExit()
$javaHome = [regex]::Match($settings, '(?m)^\s*java\.home = (.+)$').Groups[1].Value.Trim()
$javaExe = Join-Path $javaHome 'bin\java.exe'
if (-not $javaHome -or -not (Test-Path $javaExe)) { throw 'Could not locate the Java runtime (java.home).' }

$record = [ordered]@{ docker_host = $dockerHost; container_id = $null; api_pid = $null; api_start_utc = $null;
    api_port = $Port }
$stateFile = Join-Path $state 'state.json'

# Claim the demo state exclusively. Creating state.json with CreateNew is atomic, so of two starts
# racing here exactly one wins. The other stops without touching the winner's folder or record.
# The handle stays open with FileShare.None until startup has finished or failed: every update goes
# through it, and stop-demo.ps1 cannot open the record (so refuses) while a start is in progress.
New-Item -ItemType Directory -Force (Join-Path $state 'checkpoints') | Out-Null
try {
    $claim = [IO.File]::Open($stateFile, [IO.FileMode]::CreateNew, [IO.FileAccess]::ReadWrite, [IO.FileShare]::None)
} catch [IO.IOException] {
    throw "Demo state already exists in $stateFile (an earlier demo, or another start in progress). Nothing was started. Run .\scripts\demo\stop-demo.ps1 once that demo is done."
}
function Save-DemoState {
    $bytes = [Text.UTF8Encoding]::new($false).GetBytes(($record | ConvertTo-Json))
    $claim.SetLength(0)
    $claim.Write($bytes, 0, $bytes.Length)
    $claim.Flush($true)
}
function Close-DemoClaim { if ($claim) { $claim.Dispose() } }   # Dispose is safe to repeat
Save-DemoState

try {
    if ($PauseAfterClaimSeconds -gt 0) { Start-Sleep -Seconds $PauseAfterClaimSeconds }

    $name = "ledger-demo-$([guid]::NewGuid().ToString('N').Substring(0, 12))"
    Write-Host "Starting PostgreSQL 18 ($name on 127.0.0.1:$DbPort)..."
    $runOutput = @(Invoke-Docker run -d --rm --name $name -p "127.0.0.1:${DbPort}:5432" `
        -e POSTGRES_DB=ledger -e POSTGRES_USER=ledger -e POSTGRES_PASSWORD=ledger_local_only postgres:18 2>&1 |
        ForEach-Object { "$_" })
    $containerId = $runOutput | Where-Object { $_ -match '^[0-9a-f]{64}$' } | Select-Object -Last 1
    if ($LASTEXITCODE -ne 0 -or -not $containerId) {
        $reason = $runOutput | Where-Object { $_ -match '\S' -and $_ -notmatch '^[0-9a-f]{64}$' } | Select-Object -First 1
        throw "docker run failed: $reason"
    }
    $record.container_id = $containerId
    Save-DemoState
    $deadline = (Get-Date).AddSeconds(60)
    do {
        Start-Sleep -Milliseconds 500
        Invoke-Docker exec $record.container_id pg_isready -h 127.0.0.1 -U ledger -d ledger *> $null
    } until ($LASTEXITCODE -eq 0 -or (Get-Date) -gt $deadline)
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL did not become ready within 60 s.' }

    # Genesis checkpoint: exactly the record CheckpointStore.Anchor.encode() writes, with a LF line ending.
    $stamp = [DateTime]::UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'")
    [IO.File]::WriteAllText((Join-Path $state 'checkpoints\0000000000.anchor'), "0|null|$('0' * 64)|$stamp`n")

    # Throwaway keys for this demo only: kept in this session, never printed or exported.
    $adminKey = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
    $demoEnvironment = [ordered]@{
        DB_URL = "jdbc:postgresql://127.0.0.1:$DbPort/ledger"
        DB_USERNAME = 'ledger'
        DB_PASSWORD = 'ledger_local_only'
        DB_APP_USERNAME = 'ledger_app'
        DB_APP_PASSWORD = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(16))
        LEDGER_HMAC_KEY = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
        LEDGER_ADMIN_KEY = $adminKey
        LEDGER_CHECKPOINT_DIR = Join-Path $state 'checkpoints'
    }
    $arguments = @('-jar', "`"$jar`"", '--server.address=127.0.0.1', "--server.port=$Port",
        '--logging.file.name=api.log', '--logging.pattern.console=', '--spring.main.banner-mode=off')

    Write-Host "Starting the API on 127.0.0.1:$Port (log: .local\demo\api.log)..."
    # Start-Process without redirection uses ShellExecute, which passes the JVM no handles, so it never
    # holds this console or a caller's pipe open. It does pass this process's environment, so for the
    # launch only, every inherited override is removed and the demo's settings are set; the original
    # values are restored straight after, and the demo values never stay in the session.
    $saved = @{}
    foreach ($name in @([Environment]::GetEnvironmentVariables().Keys)) {
        if (Test-InheritedOverride $name) {
            $saved[$name] = [Environment]::GetEnvironmentVariable($name)
            [Environment]::SetEnvironmentVariable($name, [NullString]::Value)
        }
    }
    try {
        foreach ($name in $demoEnvironment.Keys) { [Environment]::SetEnvironmentVariable($name, $demoEnvironment[$name]) }
        $process = Start-Process -FilePath $javaExe -ArgumentList $arguments -WorkingDirectory $state `
            -WindowStyle Hidden -PassThru
    } finally {
        foreach ($name in $demoEnvironment.Keys) { [Environment]::SetEnvironmentVariable($name, [NullString]::Value) }
        foreach ($name in $saved.Keys) { [Environment]::SetEnvironmentVariable($name, $saved[$name]) }
    }
    $record.api_pid = $process.Id
    $record.api_start_utc = $process.StartTime.ToUniversalTime().ToString('o')
    Save-DemoState

    $global:LedgerBase = "http://127.0.0.1:$Port"
    $deadline = (Get-Date).AddSeconds(90)
    $healthy = $false
    do {
        Start-Sleep -Seconds 1
        if ($process.HasExited) { throw "The API exited during startup. See .local\demo\api.log." }
        try {
            $healthy = (Invoke-WebRequest "$global:LedgerBase/v1/health" -NoProxy -SkipHttpErrorCheck).StatusCode -eq 200
        } catch { $healthy = $false }
    } until ($healthy -or (Get-Date) -gt $deadline)
    if (-not $healthy) { throw "The API did not become healthy within 90 s. See .local\demo\api.log." }
    $owner = (Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue).OwningProcess |
        Select-Object -Unique
    if ($owner -ne $process.Id) { throw "Port $Port is not held by the demo API (process $($process.Id))." }
    Close-DemoClaim
} catch {
    Write-Warning "Demo startup failed: $($_.Exception.Message) Cleaning up what this run created."
    # Release the lock first: the record is complete up to the step that failed, so stop can use it.
    Close-DemoClaim
    & (Join-Path $PSScriptRoot 'stop-demo.ps1')
    throw
}

$global:LedgerDemoAdminKey = $adminKey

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
    if ($Admin) { $headers['X-Admin-Key'] = $global:LedgerDemoAdminKey }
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
