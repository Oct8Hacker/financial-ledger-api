"""Run the Stage 3 transfer scenarios against a disposable local ledger."""

import argparse
import base64
import json
import os
import socket
import subprocess
import sys
import tempfile
import time
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from datetime import datetime, timezone
from http.client import HTTPConnection, HTTPException
from pathlib import Path
from threading import Barrier, BrokenBarrierError
from typing import NamedTuple
from uuid import UUID, uuid4


class Response(NamedTuple):
    status: int
    body: bytes
    location: str | None

    def json(self):
        return json.loads(self.body)


def request(port, method, path, payload=None, headers=None):
    body = json.dumps(payload).encode() if payload is not None else None
    headers = dict(headers or {})
    if body is not None:
        headers["Content-Type"] = "application/json"
    # A direct connection preserves the response bytes and bypasses proxy and redirect handling.
    connection = HTTPConnection("127.0.0.1", port, timeout=20)
    try:
        connection.request(method, path, body, headers)
        reply = connection.getresponse()
        return Response(reply.status, reply.read(), reply.getheader("Location"))
    finally:
        connection.close()


class CheckFailed(Exception):
    """An assertion failed with a message safe to print."""


def require(condition, message):
    if not condition:
        raise CheckFailed(message)


def expect_status(response, expected, operation):
    require(response.status == expected, f"{operation} returned HTTP {response.status}, expected {expected}")
    return response.json()


STEPS = ("Setup", "Funding", "Transfer", "Replay", "Concurrent debits", "Reconciliation")


def evaluate(port, admin_key):
    def get(path, headers=None):
        return expect_status(request(port, "GET", path, headers=headers), 200, f"GET {path}")

    def post(path, payload, key=None):
        headers = {"Idempotency-Key": key} if key else None
        return request(port, "POST", path, payload, headers)

    def wallet_path(wallet):
        return f"/v1/wallets/{wallet}"

    def balances(expected):
        actual = [get(wallet_path(wallet))["balance"] for wallet in wallets]
        require(all(type(value) is int for value in actual) and actual == expected,
                f"wallet balances differed from {expected} minor units")

    def check_history(transfers):
        for wallet, direction, deposit in zip(wallets, ("debit", "credit"), deposits):
            page = get(f"{wallet_path(wallet)}/transactions")
            observed = sorted(
                (entry["transaction_id"], entry["transaction_type"], entry["direction"], entry["amount"])
                for entry in page["items"]
            )
            expected = [(deposit[0], "deposit", "credit", deposit[1])]
            expected.extend((identifier, "transfer", direction, amount) for identifier, amount in transfers)
            require(page["next_cursor"] is None and observed == sorted(expected),
                    f"{direction} wallet history differed from the expected postings")

    def transfer_payload(amount):
        return {
            "source_wallet_id": wallets[0],
            "destination_wallet_id": wallets[1],
            "amount": amount,
            "reference_id": str(uuid4()),
        }

    def post_transfer(payload, key):
        return post("/v1/transfers", payload, key)

    def pass_step(message):
        nonlocal step
        print(f"[PASS] {STEPS[step]} - {message}")
        step += 1

    step = 0
    try:
        health = get("/v1/health")
        require(health["status"] == health["database"] == "ok", "health or database is unhealthy")
        wallets = []
        for _ in range(2):
            user = expect_status(post("/v1/users", {}), 201, "POST /v1/users")
            wallet = expect_status(post("/v1/wallets", {"user_id": user["id"], "currency": "INR"}),
                                   201, "POST /v1/wallets")
            require(wallet["currency"] == "INR", "wallet currency differed from INR")
            wallets.append(str(UUID(wallet["id"])))
        require(len(set(wallets)) == 2, "wallet creation returned duplicate IDs")
        balances([0, 0])
        pass_step(f"two new INR wallets at 0 / 0 ({', '.join(wallets)})")

        deposits = []
        for wallet, amount in zip(wallets, (1000, 100)):
            path = f"{wallet_path(wallet)}/deposits"
            response = post(path, {"amount": amount, "reference_id": str(uuid4())}, str(uuid4()))
            deposits.append((expect_status(response, 201, f"POST {path}")["id"], amount))
        balances([1000, 100])
        check_history([])
        pass_step("two deposits, starting balances 1000 / 100")

        payload, key = transfer_payload(300), str(uuid4())
        original = post_transfer(payload, key)
        transfer_id = expect_status(original, 201, "POST /v1/transfers")["id"]
        transfers = [(transfer_id, 300)]
        balances([700, 400])
        check_history(transfers)
        pass_step(f"HTTP 201, balances 700 / 400, one debit and one credit ({UUID(transfer_id)})")

        replay = post_transfer(payload, key)
        require(replay.status == original.status, f"replay returned HTTP {replay.status}, expected 201")
        require(replay.body == original.body, "replay response bytes differed")
        require(replay.location == original.location, "replay Location differed")
        balances([700, 400])
        check_history(transfers)
        location = "Location matched" if original.location is not None else "Location absent in both"
        pass_step(f"HTTP 201 and {len(replay.body)} exact body bytes matched, {location}, "
                  "balances 700 / 400 and both histories unchanged")

        start = Barrier(2, timeout=5)

        def race(payload, key):
            start.wait()
            return post_transfer(payload, key)

        with ThreadPoolExecutor(max_workers=2) as pool:
            pending = [pool.submit(race, transfer_payload(500), str(uuid4())) for _ in range(2)]
            results = sorted((future.result() for future in pending), key=lambda response: response.status)
        statuses = [response.status for response in results]
        require(statuses == [201, 422], f"expected one HTTP 201 and one HTTP 422, received {statuses}")
        success, rejected = results
        require(rejected.json()["type"] == "/problems/insufficient-funds",
                "HTTP 422 was not insufficient funds")
        balances([200, 900])
        check_history([*transfers, (success.json()["id"], 500)])
        pass_step("HTTP 201 and 422 insufficient funds, balances 200 / 900, one additional posting")

        report = get("/v1/reconciliation", {"X-Admin-Key": admin_key})
        checks = {check["name"]: (check["result"], check["failure_count"]) for check in report["checks"]}
        expected = {"currency_totals", "wallet_balances", "transaction_balance", "hash_chain"}
        require(report["status"] == "ok" and checks == dict.fromkeys(expected, ("pass", 0)),
                "reconciliation did not report ok with all four checks passing")
        pass_step("HTTP 200, all four checks pass, final balances 200 / 900")
    except (CheckFailed, BrokenBarrierError, HTTPException, OSError, ValueError, KeyError, TypeError) as exc:
        # Untrusted response data and header errors can include credentials.
        reason = str(exc) if isinstance(exc, CheckFailed) else type(exc).__name__
        print(f"[FAIL] {STEPS[step]} - {reason}")
        for skipped in STEPS[step + 1:]:
            print(f"[SKIP] {skipped}")
        return 1

    return 0


def docker(*args):
    host = "npipe:////./pipe/docker_engine" if os.name == "nt" else "unix:///var/run/docker.sock"
    return subprocess.run(
        ["docker", "--host", host, *args],
        check=True, capture_output=True, text=True, timeout=120,
    ).stdout.strip()


def wait_until(probe, description):
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        if probe():
            return
        time.sleep(0.5)
    raise CheckFailed(f"{description} did not become ready")


def stop_server(server):
    if server.poll() is not None:
        return
    if os.name == "nt":
        try:
            subprocess.run(
                ["taskkill", "/T", "/F", "/PID", str(server.pid)],
                check=True, capture_output=True, timeout=10,
            )
            server.wait(timeout=10)
            return
        except (OSError, subprocess.SubprocessError):
            pass
        if server.poll() is None:
            server.kill()
            server.wait()
            raise CheckFailed("could not stop the disposable API process tree")
        return
    server.terminate()
    try:
        server.wait(timeout=10)
    except subprocess.TimeoutExpired:
        server.kill()
        server.wait()


@contextmanager
def disposable_ledger(jar):
    name = f"simulate-transfer-{uuid4()}"
    with tempfile.TemporaryDirectory(prefix="simulate-transfer-") as directory:
        checkpoints = Path(directory)
        timestamp = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        (checkpoints / "0000000000.anchor").write_bytes(f"0|null|{0:064d}|{timestamp}\n".encode("ascii"))
        admin_key = base64.b64encode(os.urandom(32)).decode()
        # Supply only the runtime configuration needed by the child JVM.
        env = {
            "PATH": os.environ.get("PATH", os.defpath),
            "LEDGER_ADMIN_KEY": admin_key,
            "LEDGER_HMAC_KEY": base64.b64encode(os.urandom(32)).decode(),
            "LEDGER_CHECKPOINT_DIR": directory,
        }
        if os.name == "nt":
            env.update({key: os.environ[key] for key in ("SYSTEMROOT", "TEMP", "TMP") if key in os.environ})
        try:
            try:
                docker("run", "-d", "--rm", "--name", name, "-p", "127.0.0.1::5432",
                       "-e", "POSTGRES_DB=ledger", "-e", "POSTGRES_USER=ledger",
                       "-e", "POSTGRES_PASSWORD=ledger_local_only", "postgres:18")
            except (OSError, subprocess.SubprocessError):
                raise CheckFailed("docker run could not start disposable PostgreSQL on the local engine") from None

            def postgres_ready():
                try:
                    docker("exec", name, "pg_isready", "-h", "127.0.0.1", "-U", "ledger", "-d", "ledger")
                    return True
                except subprocess.CalledProcessError:
                    return False

            wait_until(postgres_ready, "PostgreSQL")
            db_port = int(docker("port", name, "5432/tcp").removeprefix("127.0.0.1:"))
            env["DB_URL"] = f"jdbc:postgresql://127.0.0.1:{db_port}/ledger"
            with socket.socket() as listener:
                listener.bind(("127.0.0.1", 0))
                port = listener.getsockname()[1]
            with subprocess.Popen(
                ["java", "-jar", str(jar), "--server.address=127.0.0.1", f"--server.port={port}"],
                cwd=directory, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            ) as server:
                try:
                    def api_ready():
                        require(server.poll() is None, "the API process exited during startup")
                        try:
                            return request(port, "GET", "/v1/health").status == 200
                        except OSError:
                            return False

                    wait_until(api_ready, "ledger API")
                    yield port, admin_key
                finally:
                    stop_server(server)
        finally:
            original_error = sys.exc_info()[0] is not None
            try:
                docker("rm", "-f", "-v", name)
            except (OSError, subprocess.SubprocessError) as exc:
                missing = isinstance(exc, subprocess.CalledProcessError) and "No such container" in exc.stderr
                if not missing:
                    message = "could not remove the disposable PostgreSQL container"
                    if original_error:
                        print(f"[FAIL] Cleanup - {message}")
                    else:
                        raise CheckFailed(message) from None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", required=True, type=Path, help="path to the packaged ledger API")
    args = parser.parse_args()
    jar = args.jar.resolve()
    if not jar.is_file():
        parser.error("--jar must point to a packaged ledger API")
    try:
        with disposable_ledger(jar) as (port, admin_key):
            result = evaluate(port, admin_key)
    except (CheckFailed, OSError, ValueError, subprocess.SubprocessError) as exc:
        reason = str(exc) if isinstance(exc, CheckFailed) else type(exc).__name__
        print(f"[FAIL] Disposable ledger - {reason}")
        result = 1
    print("RESULT: PASS" if result == 0 else "RESULT: FAIL")
    return result


if __name__ == "__main__":
    raise SystemExit(main())
