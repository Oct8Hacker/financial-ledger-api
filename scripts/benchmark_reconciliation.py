"""Run the W6 NFR-3 benchmark against an isolated, disposable PostgreSQL 18 container."""

import argparse
import base64
from contextlib import contextmanager
from datetime import datetime, timezone
import hmac
import json
import os
from pathlib import Path
import platform
import re
import secrets
import statistics
import subprocess
import sys
import tempfile
import time
from urllib.error import URLError
from urllib.request import ProxyHandler, Request, build_opener
from uuid import UUID, uuid4


POSTINGS = 50_000
WALLETS = 100
AMOUNT = 125
CURRENCIES = ("INR", "USD")
ENTRY_TIME = "2026-01-01T00:00:00.123456Z"
ZERO_HASH = bytes(32)
DATABASE = "ledger_benchmark"
HTTP = build_opener(ProxyHandler({}))


def command(*args, **kwargs):
    return subprocess.run(args, check=True, text=True, stdout=subprocess.PIPE, **kwargs).stdout.strip()


def require_local_docker():
    context = command("docker", "context", "show")
    endpoint = command("docker", "context", "inspect", context, "--format", '{{.Endpoints.docker.Host}}')
    for address in (endpoint, os.environ.get("DOCKER_HOST", endpoint)):
        if not address.startswith(("unix://", "npipe://")):
            raise RuntimeError("The benchmark requires a local Docker engine")
    return command("docker", "info", "--format", "{{.ServerVersion}}")


@contextmanager
def database(password):
    env = dict(os.environ, POSTGRES_PASSWORD=password)
    name = "ledger-nfr3-" + uuid4().hex
    container = command(
        "docker", "run", "--rm", "-d", "--name", name,
        "-p", "127.0.0.1::5432", "-e", "POSTGRES_PASSWORD",
        "-e", "POSTGRES_USER=ledger", "-e", f"POSTGRES_DB={DATABASE}", "postgres:18", env=env,
    )
    if not re.fullmatch(r"[0-9a-f]{64}", container):
        raise RuntimeError("Docker did not return the new container ID")
    try:
        deadline = time.monotonic() + 60
        while time.monotonic() < deadline:
            probe = subprocess.run(
                ("docker", "exec", container, "pg_isready", "-h", "127.0.0.1", "-U", "ledger", "-d", DATABASE),
                capture_output=True,
            )
            if probe.returncode == 0:
                break
            time.sleep(1)
        else:
            raise RuntimeError("The new PostgreSQL container did not start")
        binding = command("docker", "port", container, "5432/tcp")
        address = re.fullmatch(r"127\.0\.0\.1:(\d+)", binding)
        if not address:
            raise RuntimeError("PostgreSQL must bind to a local ephemeral port")
        yield container, address[1]
    finally:
        subprocess.run(("docker", "rm", "-f", "-v", container), check=True, stdout=subprocess.DEVNULL)


def psql(container, *args, **kwargs):
    return command("docker", "exec", "-i", container, "psql", "-X", "-qAt", "-v", "ON_ERROR_STOP=1",
                   "-U", "ledger", "-d", DATABASE, *args, **kwargs)


def fixture_id(number):
    return str(UUID(int=number, version=4))


def copy_rows(sql, table, columns, rows):
    sql.write(f"COPY {table} ({columns}) FROM STDIN WITH (FORMAT csv);\n")
    for row in rows:
        sql.write(",".join(map(str, row)) + "\n")
    sql.write("\\.\n")


def seed(container, file, key):
    funding = dict(line.split("|") for line in psql(
        container, "-c", "SELECT currency || '|' || account_id FROM funding_accounts",
    ).splitlines())
    if set(funding) != set(CURRENCIES):
        raise RuntimeError("The benchmark database is missing its funding accounts")

    currencies = tuple(CURRENCIES[i % len(CURRENCIES)] for i in range(WALLETS))
    users = [fixture_id(1_000_000 + i) for i in range(WALLETS)]
    wallets = [fixture_id(2_000_000 + i) for i in range(WALLETS)]
    wallet_balance = AMOUNT * (POSTINGS // WALLETS)

    with file.open("w", encoding="ascii", newline="\n") as sql:
        sql.write("BEGIN;\n")
        copy_rows(sql, "users", "id,created_at", ((user, ENTRY_TIME) for user in users))
        copy_rows(sql, "accounts", "id,account_type,currency,stored_balance,created_at",
                  ((wallet, "wallet", currency, wallet_balance, ENTRY_TIME)
                   for wallet, currency in zip(wallets, currencies)))
        copy_rows(sql, "wallets", "account_id,currency,user_id", zip(wallets, currencies, users))
        copy_rows(sql, "transactions", "id,type,currency,reference_id,request_fingerprint,created_at",
                  ((fixture_id(i + 1), "deposit", currencies[i % WALLETS], f"nfr3-{i + 1}",
                    "\\x" + ZERO_HASH.hex(), ENTRY_TIME) for i in range(POSTINGS)))

        sql.write("COPY ledger_entries (id,transaction_id,account_id,direction,amount,chain_seq,"
                  "prev_hash,entry_hash,format_version,key_id,created_at) FROM STDIN WITH (FORMAT csv);\n")
        seq = 0
        previous = ZERO_HASH
        for i in range(POSTINGS):
            transaction = fixture_id(i + 1)
            currency = currencies[i % WALLETS]
            sides = (("funding", funding[currency], "D"), ("wallet", wallets[i % WALLETS], "C"))
            for account_type, account, direction in sides:
                seq += 1
                entry = fixture_id(3_000_000 + seq)
                canonical = (
                    f"v1|1|{seq}|{entry}|{transaction}|{account_type}|{account}|"
                    f"{direction}|{AMOUNT}|{currency}|{ENTRY_TIME}"
                )
                digest = hmac.digest(key, previous + canonical.encode("ascii"), "sha256")
                sql.write(f"{entry},{transaction},{account},{direction},{AMOUNT},{seq},"
                          f"\\x{previous.hex()},\\x{digest.hex()},1,1,{ENTRY_TIME}\n")
                previous = digest

        sql.write("\\.\n")
        sql.write(f"UPDATE accounts SET stored_balance = {-AMOUNT * POSTINGS // len(CURRENCIES)} "
                  "WHERE account_type = 'funding';\n")
        sql.write(f"UPDATE chain_head SET last_seq = {seq}, last_hash = decode('{previous.hex()}','hex') "
                  "WHERE id = 1;\nCOMMIT;\nANALYZE;\n")
    with file.open("rb") as sql_input:
        psql(container, stdin=sql_input)
    count = int(psql(container, "-c", "SELECT count(*) FROM ledger_entries"))
    if count != 2 * POSTINGS:
        raise RuntimeError(f"Expected {2 * POSTINGS:,} ledger entries but found {count:,}")
    return count, entry, previous.hex()


def get(url, headers=None):
    with HTTP.open(Request(url, headers=headers or {}), timeout=60) as response:
        if response.status != 200:
            raise RuntimeError(f"Expected HTTP 200, got {response.status}")
        return response.read()


def clean_java_env():
    options = {"JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS", "DB_APP_USERNAME"}
    return {key: value for key, value in os.environ.items()
            if not key.upper().replace(".", "_").replace("-", "_").startswith("SPRING_")
            and key.upper() not in options}


def java_runtime(launcher):
    info = command(launcher, "-XshowSettings:properties", "-version",
                   stderr=subprocess.STDOUT, env=clean_java_env())
    home = re.search(r"^\s*java\.home = (.+)$", info, re.MULTILINE)
    version = re.search(r"^(?:openjdk|java) version .+$", info, re.MULTILINE)
    if not home or not version:
        raise RuntimeError("Could not locate the Java runtime")
    # Windows can resolve java to a redirector. Launch the JVM binary so cleanup owns it.
    executable = "java.exe" if os.name == "nt" else "java"
    return str(Path(home[1].strip(), "bin", executable).resolve(strict=True)), version[0]


@contextmanager
def api(java, jar, directory, db_port, db_password, environment, *, app_password=None):
    env = clean_java_env()
    env.update(environment)
    env.update(
        DB_URL=f"jdbc:postgresql://127.0.0.1:{db_port}/{DATABASE}",
        DB_USERNAME="ledger", DB_PASSWORD=db_password, DB_APP_USERNAME="ledger_app",
        DB_APP_PASSWORD=app_password or secrets.token_hex(32), SERVER_ADDRESS="127.0.0.1", SERVER_PORT="0",
        LEDGER_CHECKPOINT_DIR=str(directory / "checkpoints"),
    )
    log = directory / "api.log"
    with log.open("wb") as output:
        process = subprocess.Popen((java, "-jar", str(jar)), env=env, stdout=output, stderr=subprocess.STDOUT)
        try:
            deadline = time.monotonic() + 90
            while time.monotonic() < deadline:
                if process.poll() is not None:
                    raise RuntimeError(f"The benchmark API exited with code {process.returncode}")
                listener = re.search(r"Tomcat started on port (\d+)", log.read_text(errors="replace"))
                if listener:
                    base = f"http://127.0.0.1:{listener[1]}"
                    try:
                        if json.loads(get(base + "/v1/health")).get("database") == "ok":
                            break
                    except URLError:
                        pass
                time.sleep(0.25)
            else:
                raise RuntimeError("The benchmark API did not become healthy")
            yield base
        finally:
            if process.poll() is None:
                process.terminate()
                process.wait(timeout=15)


def validate(report):
    names = {"currency_totals", "wallet_balances", "transaction_balance", "hash_chain"}
    checks = report["checks"]
    if (report["status"] != "ok" or len(checks) != len(names)
            or {check["name"] for check in checks} != names
            or any(check["result"] != "pass" or check["failure_count"] != 0 for check in checks)
            or report["wallets_checked"] != WALLETS):
        raise RuntimeError("The reconciliation response did not confirm a complete, clean fixture")
    expected = POSTINGS // len(CURRENCIES) * AMOUNT
    totals = {row["currency"]: (row["total_debits"], row["total_credits"], row["balanced"])
              for row in report["currency_totals"]}
    if totals != {currency: (expected, expected, True) for currency in CURRENCIES}:
        raise RuntimeError("Unexpected reconciliation currency totals")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    parser.add_argument("--runs", type=int, default=6)
    parser.add_argument("--java", default="java")
    args = parser.parse_args()
    jar = args.jar.resolve(strict=True)
    if args.runs < 2:
        parser.error("--runs must be at least 2 to report repeat timings")

    docker_version = require_local_docker()
    java, java_version = java_runtime(args.java)
    password = secrets.token_hex(32)
    key = secrets.token_bytes(32)
    admin = base64.b64encode(secrets.token_bytes(32)).decode("ascii")
    environment = dict(LEDGER_HMAC_KEY=base64.b64encode(key).decode("ascii"), LEDGER_ADMIN_KEY=admin)
    with tempfile.TemporaryDirectory(prefix="ledger-nfr3-") as temp, database(password) as (container, port):
        directory = Path(temp)
        store = directory / "checkpoints"
        store.mkdir()
        version = psql(container, "-c", "SHOW server_version")
        with api(java, jar, directory, port, password, environment) as base:
            entries, tip_entry, tip_hash = seed(container, directory / "fixture.sql", key)
            recorded_at = datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")
            (store / "0000000000.anchor").write_bytes(
                f"0|null|{ZERO_HASH.hex()}|{recorded_at}\n".encode("ascii"))
            (store / "0000000001.anchor").write_bytes(
                f"{entries}|{tip_entry}|{tip_hash}|{recorded_at}\n".encode("ascii"))

            times = []
            for _ in range(args.runs):
                start = time.perf_counter_ns()
                raw = get(base + "/v1/reconciliation", {"X-Admin-Key": admin})
                times.append((time.perf_counter_ns() - start) / 1_000_000_000)
                validate(json.loads(raw))

    print(json.dumps({
        "ledger_entries": entries, "wallets": WALLETS, "os": platform.platform(),
        "java": java_version, "postgresql": version, "docker": docker_version,
        "first_request_seconds": round(times[0], 6),
        "repeat_request_seconds": [round(value, 6) for value in times[1:]],
        "repeat_median_seconds": round(statistics.median(times[1:]), 6),
        "slowest_request_seconds": round(max(times), 6),
        "all_four_checks_passed": True, "under_five_seconds_on_every_run": max(times) < 5,
    }, indent=2))
    return 0 if max(times) < 5 else 1


if __name__ == "__main__":
    sys.exit(main())
