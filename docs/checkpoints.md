# W5 ledger chain and checkpoint operations

W3 calls `LedgerChain.lockHead()` after locking affected accounts in UUID order. In that same transaction it inserts the transaction, passes exactly two `NewEntry` records to `append` (debit first), updates balances, and calls `advanceHead` with the returned credit. W4 completes a claimed key last. The JDBC implementation requires an active posting transaction. It records the locked head for that transaction and refuses to append or advance without it. Insert the transaction row before calling append because W5 reads the row to validate currency. The returned entries include the exact persisted timestamps from the shared UTC clock. An unchecked exception from a chain method marks the posting transaction rollback-only. Let the failure propagate so the retry wrapper can classify it. A rollback undoes the entries, balances and head update. The [posting interface](design/posting-service-interface.md) describes the rejection and reversal paths.

The API and the operator verifier need the same protected `LEDGER_HMAC_KEY` for the lifetime of v1 data. Supply strict standard Base64 encoding of at least 32 random bytes. Generate the key once per new ledger, back it up in the operator's secret store, and keep it distinct from `LEDGER_ADMIN_KEY`. Changing it for existing data causes verification to fail. Spring tests generate a disposable key per test JVM.

## Linux operator setup

Use a trusted independently managed host and storage outside PostgreSQL. Install the packaged Java 21+ application jar as root-owned `/opt/ledger/ledger.jar`. Install [the publisher wrapper](../ops/checkpoints/ledger-publish-checkpoint) root-owned and executable at `/usr/local/libexec/ledger-publish-checkpoint`. Keep these paths and their parents outside the service users' write permissions.

- Give the worker identity `ledger-checkpoint` a database login with CONNECT, schema USAGE and SELECT on `accounts`, `ledger_entries` and `chain_head` on the primary. Provision it separately from the app login and migration owner. The job opens a read-only Repeatable Read transaction.
- Create a separate non-login identity `ledger-archive` for the publication helper. Use a reader group containing the worker and the API identity. Create `/var/lib/ledger-checkpoints/records` and `staging` on the same filesystem, owned by the archive identity and that group, with mode **2750** on records and **2700** on staging. The parent is root-owned. The setgid bit gives new records the reader group. The database identity requires no access. If the API is on another host, expose only a read-only view of records.
- Allow only the worker to invoke the fixed helper as the archive identity through sudo. Use a sudoers entry such as `ledger-checkpoint ALL=(ledger-archive) NOPASSWD: NOSETENV: /usr/local/libexec/ledger-publish-checkpoint ""` and validate it with visudo. The wrapper discards the environment and accepts an ordinal and record on stdin. It publishes by linking a synced, read-only file into the next slot and syncing the directory. Existing names cannot be replaced through the helper. The worker and API cannot edit or delete retained files. The archive host administrator is trusted; use an independently managed immutable backup for disaster recovery.
- Provide `CHECKPOINT_DB_URL`, `CHECKPOINT_DB_USER`, `CHECKPOINT_DB_PASSWORD` and `LEDGER_HMAC_KEY` in the protected service environment, e.g. root-owned mode 0600 `/etc/ledger/checkpoint.env`. The URL must identify the ledger primary. Keep secrets out of command lines, logs and source control.

## Initialization and recurring runs

Run this command once under the worker identity with the protected environment, against a **new, empty retained store**:

```sh
/usr/bin/java -Dloader.main=io.github.oct8hacker.ledger.chain.CheckpointWriter \
  -cp /opt/ledger/ledger.jar org.springframework.boot.loader.launch.PropertiesLauncher init
```

Initialization verifies from genesis, publishes genesis and, for a nonempty ledger, its verified tip. Routine runs require a retained genesis. Restore missing storage from its independent backup before resuming. Never reinitialize an existing ledger to silence an integrity failure.

Install the [service](../ops/checkpoints/ledger-checkpoint.service) and [timer](../ops/checkpoints/ledger-checkpoint.timer) in `/etc/systemd/system/`, run `systemctl daemon-reload`, then `systemctl enable --now ledger-checkpoint.timer`. Use `systemctl start ledger-checkpoint.service` for an on-demand run. Configure operator monitoring for failed units and missed schedules. The journal reports the latest retained checkpoint sequence and its publication timestamp, including when an unchanged tip is skipped.

Each run captures and validates the retained record list, reads the previous anchor and suffix in one primary snapshot, recomputes HMACs and checks the chain head. A ledger HMAC, sequence, anchor or head mismatch exits with status 2 before publication. Database connection and storage errors exit with status 1. W6 can call `CheckpointStore.capture()` before opening its own database snapshot. Earlier history and all retained anchors are checked by the full reconciliation scan.

Before accepting a deployment, verify on the actual host that the worker can publish through the helper, the API can read but cannot create or remove a record, the worker cannot overwrite a published record, and a repeat run at the same tip creates no new file. Confirm alert delivery on a failed run. These checks depend on the deployed identities and filesystem.
