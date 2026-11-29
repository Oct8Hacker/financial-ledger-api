# Reconciliation benchmark (NFR-3, TBD-12)

NFR-3 targets a full reconciliation response in under five seconds with 100,000 ledger entries. This is a single-client latency check. The 100-concurrent-transfer test and idempotency lease measurements have their own workloads.

## Reproduce the run

From a repository checkout, start a local Docker engine and ensure Python 3.11+ and JDK 21+ are on your path. Build the jar from the revision you want to measure:

```bash
./mvnw -B -DskipTests package
python scripts/benchmark_reconciliation.py target/financial-ledger-api-0.0.1-SNAPSHOT.jar
```

In PowerShell, use `./mvnw.cmd` for the first command. The harness defaults to six requests. `--java` selects a specific JDK and `--runs` changes the request count.

The script launches a disposable PostgreSQL 18 container and API on separate ephemeral loopback ports. It commits 50,000 simulated deposits across 100 wallets, with one debit and one credit per deposit in INR or USD. The fixture generator produces the HMAC chain and retained genesis and tip records. The real API recomputes the chain and compares it to those records during every measured request. This fixture exercises the reconciliation reader. Operator deployment and checkpoint publication have a separate verification procedure in [checkpoint operations](../checkpoints.md).

Every timed request must return HTTP 200 with `ok`, all four checks passing, 100 wallets, and 3,125,000 minor units of debits and of credits in each currency. Timing starts immediately before the HTTP request and ends after the full response body is read. JVM startup, fixture generation, and client-side response validation are outside the measurement. The script prints the first request and the repeat timings separately and exits nonzero if any completed request reaches five seconds.

## First laptop run

- Date: 2026-11-29 (IST). Measured Git revision: `592f670cb71f41026fd763944683f609f22ccec7`.
- Lenovo model 82XT, AMD Ryzen 7 7840HS, 16 logical processors and 15.2 GiB usable RAM. Windows 11 build 26300.
- JDK 25.0.1, Docker Engine 29.7.2 with 16 CPUs and about 7.4 GiB visible to its Linux backend, PostgreSQL 18.7. Image digest `sha256:64c8b0d31e4ab6ea665e8426ea406a94bf52de3c05b3a4a8bf713704eefa9328`.
- Exactly 100,000 rows were confirmed in `ledger_entries`. All six HTTP responses passed all four checks. Times below are in seconds.

| Request | Seconds |
|---|---:|
| First reconciliation after seeding | 1.944 |
| Repeat 1 | 1.604 |
| Repeat 2 | 1.595 |
| Repeat 3 | 1.559 |
| Repeat 4 | 1.632 |
| Repeat 5 | 1.200 |

Repeat median was 1.595 s. The slowest request was 1.944 s. **All six requests met NFR-3 on this laptop.** Record a reproduction run and its environment with the Stage 3 load-test evidence.

A second run on the same laptop passed all six checks again. The first response took 2.094 s. Repeat times were 1.623, 1.590, 1.817, 1.644 and 1.422 s, with a median of 1.623 s.
