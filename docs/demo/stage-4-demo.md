# Stage 4 live demo runbook

This runbook demonstrates FR-1 to FR-5 live against a disposable ledger, followed by the product workflow, `local-check` and a brain query (SRS §7.1, Stage 4). Every command below was rehearsed on Windows 11 with PowerShell 7, Docker Desktop and JDK 25 against `main` at `6c91908`. All 28 checks passed, and cleanup left no container, JVM or key behind. The [isolation checks](#isolation-checks) cover inherited settings, pre-existing resources, remote Docker engines, an unreachable engine at teardown and two starts racing.

## Running order

| Part | Shows | Presenter (to confirm) | Time |
|---|---|---|---|
| 1. Setup, done before the audience joins | Disposable database and API | Oct8Hacker | 2 min |
| 2. FR-1 wallets and deposits | Users, wallets, deposits, balance, history | Oct8Hacker | 3 min |
| 3. FR-2 idempotent transfer | Transfer, exact same-key replay, new-key reference replay, lookups | Oct8Hacker | 4 min |
| 4. FR-3 concurrent debits | Two debits of 500 from 700: one succeeds, one is rejected | Oct8Hacker | 2 min |
| 5. FR-4 reversal and immutability | Admin reversal, reversal link, at most once, 405 on mutations | Oct8Hacker | 3 min |
| 6. FR-5 reconciliation | All four checks pass; admin key required | OmAghera | 2 min |
| 7. Product workflow | [`simulate-transfer`](../../skills/simulate-transfer/SKILL.md) end to end | coDEmaVEriCK06 | 3 min |
| 8. `local-check` and brain query | [`local-check`](../../skills/local-check/SKILL.md), [`brain-query`](../../skills/brain-query/SKILL.md) | Taneesh-Bhojawala | 5 min |
| 9. Traceability walkthroughs | FR-3 ([walkthrough](fr-3-traceability.md)), FR-2, FR-5 | Oct8Hacker, coDEmaVEriCK06, OmAghera | 8 min |

## 1. Setup (before the audience joins)

From the repository root, in PowerShell 7:

```powershell
.\mvnw.cmd -B -DskipTests package
. .\scripts\demo\start-demo.ps1
```

`start-demo.ps1` first checks three things, and starts nothing if any fails:
- Docker points at the local engine (a `npipe://` or `unix://` endpoint; a remote `DOCKER_HOST` or context is refused);
- ports 8080 and 5433 are free;
- no earlier demo state exists.

It then:
- starts PostgreSQL 18 in a uniquely named `ledger-demo-…` container on `127.0.0.1:5433`, with an anonymous volume;
- writes a genesis checkpoint to `.local\demo\checkpoints`;
- starts the packaged API on `127.0.0.1:8080`, using the real `java.exe` rather than a launcher.

The API gets an environment built from scratch. Inherited `SPRING_*` (any spelling), `DB_*`, `LEDGER_*`, `SERVER_*` and `LOGGING_*` settings and JVM option variables are dropped, and only the demo's database, roles, keys and checkpoint folder are passed. The throwaway keys are never printed or exported to your session's environment. Your normal `docker compose` database is not touched.

The container ID, Docker endpoint and the JVM's process ID and start time are recorded in `.local\demo\state.json`, so cleanup removes only what this run created. The file is claimed atomically and held with an exclusive lock until startup has finished or failed. A second start, or a stop run during startup, refuses rather than sharing or consuming an incomplete record. Dot-sourcing the script (the leading `. `) keeps the `Invoke-Ledger` helper in the session. The helper prints each response's status, `Location` and JSON body; `-Admin` sends the admin key without showing it.

## 2. FR-1: wallets and deposits

```powershell
$alice = Invoke-Ledger POST /v1/users @{}
$bob   = Invoke-Ledger POST /v1/users @{}
$a = (Invoke-Ledger POST /v1/wallets @{ user_id = $alice.Json.id; currency = 'INR' }).Json.id
$b = (Invoke-Ledger POST /v1/wallets @{ user_id = $bob.Json.id;   currency = 'INR' }).Json.id
Invoke-Ledger POST "/v1/wallets/$a/deposits" @{ amount = 1000; reference_id = 'demo-deposit-a' } -Key (New-Guid).Guid
Invoke-Ledger POST "/v1/wallets/$b/deposits" @{ amount = 100;  reference_id = 'demo-deposit-b' } -Key (New-Guid).Guid
Invoke-Ledger GET "/v1/wallets/$a"
Invoke-Ledger GET "/v1/wallets/$a/transactions"
```

Expect two wallets at balance `0`, then 201 for both deposits. Wallet A reads `balance: 1000`, and its history has one `deposit` credit of 1000. Point out: amounts are integers in minor units (TQ-6), and each deposit is one balanced pair against the INR funding account (FR-1.7).

## 3. FR-2: idempotent transfer

```powershell
$key = (New-Guid).Guid
$payload = @{ source_wallet_id = $a; destination_wallet_id = $b; amount = 300; reference_id = 'demo-transfer-1' }
$t = Invoke-Ledger POST /v1/transfers $payload -Key $key        # 201 with Location
$r = Invoke-Ledger POST /v1/transfers $payload -Key $key        # same key: replay
$r.Raw -ceq $t.Raw                                              # True: byte-identical body
Invoke-Ledger POST /v1/transfers $payload -Key (New-Guid).Guid  # new key, same reference: 200, nothing posted
$changed = $payload.Clone(); $changed.amount = 301
Invoke-Ledger POST /v1/transfers $changed -Key $key             # same key, different payload: 422
Invoke-Ledger GET $t.Location                                   # read by ID: 200
Invoke-Ledger GET '/v1/transfers?reference_id=demo-transfer-1'  # lookup by reference: same transfer
Invoke-Ledger GET "/v1/wallets/$a"                              # 700
Invoke-Ledger GET "/v1/wallets/$b"                              # 400
```

Expect 201, then 201 with the same body and `Location` (`True`), 200, 422 `idempotency-key-reused`, 200 and the same `id`. Balances end at 700 and 400: the money moved exactly once (FR-2.4, FR-2.5, FR-2.12, FR-2.14).

## 4. FR-3: concurrent debits

Wallet A holds 700. Two transfers of 500 run at the same time with distinct keys and references:

```powershell
$base = $global:LedgerBase
1..2 | ForEach-Object -Parallel {
    $body = @{ source_wallet_id = $using:a; destination_wallet_id = $using:b; amount = 500;
        reference_id = "demo-race-$_" } | ConvertTo-Json -Compress
    (Invoke-WebRequest -Method POST "$using:base/v1/transfers" -Body $body -ContentType 'application/json' `
        -Headers @{ 'Idempotency-Key' = (New-Guid).Guid } -NoProxy -SkipHttpErrorCheck).StatusCode
} -ThrottleLimit 2
Invoke-Ledger GET "/v1/wallets/$a"   # 200
Invoke-Ledger GET "/v1/wallets/$b"   # 900
```

Expect one `201` and one `422` (insufficient funds), in either order. Balances end at 200 and 900: no lost update, and no overdraft (FR-3.1, FR-3.2). The [FR-3 walkthrough](fr-3-traceability.md) shows why.

## 5. FR-4: reversal and immutability

```powershell
Invoke-Ledger POST "$($t.Location)/reversals"          # no admin key: 401
$rev = Invoke-Ledger POST "$($t.Location)/reversals" -Admin   # 201, a new linked transaction
Invoke-Ledger POST "$($t.Location)/reversals" -Admin   # second reversal: 422 transfer-already-reversed
Invoke-Ledger GET $t.Location                          # original unchanged, plus reversal_id
Invoke-Ledger PUT $t.Location                          # 405
Invoke-Ledger DELETE "/v1/wallets/$a/transactions"     # 405
Invoke-Ledger GET "/v1/wallets/$a"                     # 500
Invoke-Ledger GET "/v1/wallets/$b"                     # 600
```

Expect 401, then 201, then 422. The original transfer reads back with every field unchanged, plus `reversal_id` equal to `$rev.Json.id` (FR-4.7). PUT and DELETE return 405 with Problem Details and an `Allow` header (FR-4.2). The 300 moved back: 500 and 600 (FR-4.3, FR-4.4).

## 6. FR-5: reconciliation

```powershell
Invoke-Ledger GET /v1/reconciliation -Admin
(Invoke-Ledger GET /v1/reconciliation -Quiet).Status    # 401 without the admin key
```

Expect HTTP 200, `status: ok`, and `currency_totals`, `wallet_balances`, `transaction_balance` and `hash_chain` all `pass` with zero failures. Without the key it returns 401. Point out: the whole ledger, including the reversal, verifies against the HMAC chain and the genesis checkpoint (FR-5, ADR-004).

## 7. Product workflow: simulate-transfer

`simulate-transfer` brings its own disposable database and API, so stop the demo ledger first:

```powershell
.\scripts\demo\stop-demo.ps1
python skills\simulate-transfer\scripts\simulate-transfer.py --jar target\financial-ledger-api-0.0.1-SNAPSHOT.jar
```

Expect six `[PASS]` lines and `RESULT: PASS`, exit code 0. [Recorded evaluations](../testing/skill-evaluations.md#simulate-transfer-stage-3-sk-11sk-16-tq-7).

## 8. local-check and brain query

```powershell
bash skills/local-check/scripts/local-check.sh
```

Expect steps 0–4 `PASS` and `RESULT: PASS`. local-check uses your normal `docker compose` database, so it runs after the demo ledger is stopped. Then answer one question live with [`brain-query`](../../skills/brain-query/SKILL.md), for example "How does a client find a transfer after its key expires?", citing the vault notes it uses.

## 9. Traceability walkthroughs

- **FR-3** (concurrency): [walkthrough](fr-3-traceability.md).
- **FR-2** (idempotency): brain note [idempotency keys](../../brain/resources/idempotency-keys.md), then [ADR-003](../adr/ADR-003-idempotency.md), then W4 and W7, then their tests. See the [traceability matrix](../traceability-matrix.md).
- **FR-5** (reconciliation and the hash chain): brain note [ledger hash chain](../../brain/resources/ledger-hash-chain.md), then [ADR-004](../adr/ADR-004-tamper-evidence.md), then W5 and W6, then their tests.

## Known limitation to state

NFR-1 missed its target: the p95 was about 324–331 ms against 200 ms with 10 clients. It is recorded as a known gap in `v0.3`, and Taneesh-Bhojawala owns the investigation, starting with the single chain-head lock. [Measurements](../testing/load-test-evidence.md#nfr-1-and-nfr-2-transfer-workloads).

## Cleanup and recovery

```powershell
.\scripts\demo\stop-demo.ps1
```

This reads `.local\demo\state.json` and removes only what this run recorded:
- the API process, if the recorded ID, start time and `java` program still match;
- the container, by its recorded ID, on the recorded Docker endpoint, with its anonymous volume;
- then `.local\demo`, the demo key and the helper.

Without a state file, or while a start still holds the record's lock, it changes nothing. If the recorded process now belongs to another program, it is left running and `.local\demo` is kept, so you can check it. A ledger, listener or container the demo didn't create is never stopped or removed.

If something goes wrong mid-demo, run `stop-demo.ps1`, then `. .\scripts\demo\start-demo.ps1`, and restart from part 2. A fresh run takes about 30 seconds. The API log is in `.local\demo\api.log` while the demo runs.

## Isolation checks

These cases were added after OmAghera's #68 reviews, and rerun with the scripts in this folder on Windows 11 with PowerShell 7.7. The baseline is the first version of the scripts, `68ec8b5`.

| Case | Setup | Result | Baseline |
|---|---|---|---|
| D1 Inherited overrides | Before starting, point inherited settings at a decoy listener on `127.0.0.1:18998`: `SPRING_DATASOURCE_URL`, `spring.datasource.url`, `SPRING_FLYWAY_URL`, `SPRING_DATASOURCE_HIKARI_JDBC_URL`, `SPRING_APPLICATION_JSON`, `SPRING_PROFILES_ACTIVE`, `DB_URL`, `JAVA_TOOL_OPTIONS` (with `-Dspring.datasource.url` and `-Dspring.flyway.url`) and `LEDGER_CHECKPOINT_DIR` | Pass: the API started on the demo database (the created user is in the demo container), the decoy got 0 connections, reconciliation was `ok`, and no decoy checkpoint folder was created | Fail: the API connected to the decoy and never became healthy |
| D2 Pre-existing resources | A listener on 8080 whose command line contains `financial-ledger-api`, plus a running container named `ledger-demo-db` | Pass: start refused the port and created nothing; stop found no state and left both running | Fail: stop removed the pre-existing `ledger-demo-db` container |
| D3 Stale state | Edit `state.json` to name another live process | Pass: stop left that process running and kept `.local\demo` | Not run |
| D4 Remote Docker | `DOCKER_HOST=tcp://192.0.2.1:2375` | Pass: refused before creating `.local\demo` or any container | Not run |
| E1 Unreachable engine at teardown | Point the recorded Docker endpoint at a pipe that doesn't exist, then stop | Pass: stop reported that Docker could not confirm the container, kept the container and `state.json`; a retry with the engine back removed both | Not run |
| E2 Container already gone | Remove the demo container by hand, then stop | Pass: Docker confirmed "No such object", and stop removed the state | Not run |
| E3 Existing state | A `state.json` is already present | Pass: start refused, left the file byte for byte and created no container | Not run |
| E4 Two starts racing | Two starts in parallel, on ports 8080/5433 and 8081/5434 | Pass: exactly one won, `state.json` names the winner's port and process, the loser created nothing and left the winner alone, and one stop removed everything | Not run |
| E5 Stop during startup | Pause a start for 20 s after it claims `state.json`, before any resource ID is saved, and run stop | Pass: stop said a start was still in progress and changed nothing. The start then finished with a complete record and a healthy API, and one stop removed everything | Not run |
| E6 Startup fails after the claim | During that pause, bind the demo's database port with an unrelated container, so `docker run` fails | Pass: the start reported Docker's own reason ("port is already allocated"), released the lock and cleaned up through its record. No demo container or state was left, and the unrelated container was untouched | Not run |

After each case, no demo container, no listener on 8080 and no `.local\demo` remained, apart from D3's deliberately kept state, which was then cleaned up. The full rehearsal also passed again: 28 of 28 checks, no `LEDGER_*` variable or key in the session environment, and no key in the API log. In E4 the winning start's PowerShell exited while its JVM kept running, and nothing waited on it: the API is started without inheriting the caller's console or pipes.
