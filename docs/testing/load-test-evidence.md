# Stage 3 load-test evidence

## NFR-3 reconciliation latency

The SRS target is a full reconciliation response in under five seconds with 100,000 ledger entries. The [benchmark harness](../../scripts/benchmark_reconciliation.py) uses a single HTTP client and a disposable PostgreSQL database seeded with 50,000 deposits across 100 INR and USD wallets. It times each request through the complete response body. Each response must return HTTP 200 with `ok`, pass all four reconciliation checks, and match the expected wallet count and currency totals. The setup and reproduction commands are in the [benchmark guide](reconciliation-benchmark.md).

| Tester and run | Measured revision | First request (s) | Repeat requests (s) | Repeat median (s) | Slowest (s) | Valid responses under 5 s |
|---|---|---:|---|---:|---:|---:|
| Om, first run | `592f670` | 1.944 | 1.604, 1.595, 1.559, 1.632, 1.200 | 1.595 | 1.944 | 6/6 |
| Om, second run | Unrecorded | 2.094 | 1.623, 1.590, 1.817, 1.644, 1.422 | 1.623 | 2.094 | 6/6 |
| Aryan, reproduction | `93178c2` | 0.931 | 0.669, 0.669, 0.633, 0.647, 0.523 | 0.647 | 0.931 | 6/6 |
| Taneesh, reproduction | `f67bba6` | 1.392245 | 1.176834, 1.098828, 1.009367, 0.987035, 0.837761 | 1.009367 | 1.392245 | 6/6 |

- **Om** ran on Windows 11 build 26300 with a Ryzen 7 7840HS, 16 logical processors and 15.2 GiB usable RAM. He used JDK 25.0.1, Docker 29.7.2 and PostgreSQL 18.7. [Merged benchmark and raw timings](reconciliation-benchmark.md#first-laptop-run)
- **Aryan** ran on Windows 11 build 26300 with JDK 25.0.1, Docker 29.7.2 and PostgreSQL 18.7. [Reproduction in the PR review](https://github.com/Oct8Hacker/financial-ledger-api/pull/54#pullrequestreview-6101602367)
- **Taneesh** ran on 29 November 2026 (IST) on Windows 11 build 26300 with a Ryzen 7 8845HS, 16 logical processors and 15.3 GiB RAM. He used Temurin JDK 21.0.12.1, Docker 29.9.3 and PostgreSQL 18.7. Docker had 16 CPUs and 7.4 GiB RAM available. Maven packaged `f67bba6` from a temporary checkout. The benchmark exited successfully and its container was removed.

**All 24 requests** passed all four checks and stayed under five seconds across the four runs. The slowest was 2.094 s.

## Separate Stage 3 workloads

Record the concurrent workloads for NFR-1 and NFR-2 and the posting durations used to assess the 30-second idempotency lease (TBD-12) separately when those runs are available.
