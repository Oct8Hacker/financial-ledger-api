"""Run Stage 3 HTTP scenarios against the packaged API and disposable PostgreSQL."""

import argparse
import base64
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from dataclasses import dataclass
from email.message import Message
import json
from pathlib import Path
import platform
import secrets
from tempfile import TemporaryDirectory
from threading import Barrier
from time import perf_counter_ns
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request
from uuid import UUID, uuid4

from benchmark_reconciliation import HTTP, api, database, java_runtime, psql, require_local_docker


@dataclass(frozen=True)
class Response:
    status: int
    raw: bytes
    headers: Message
    ms: float

    def json(self):
        return json.loads(self.raw)


def check(condition, description):
    if not condition:
        raise RuntimeError(description)


class Ledger:
    def __init__(self, base, admin):
        self.base = base
        self.admin = admin

    def request(self, method, path, payload=None, *, key=None, admin=None):
        headers = {}
        data = None
        if payload is not None:
            data = json.dumps(payload).encode()
            headers["Content-Type"] = "application/json"
        if key is not None:
            headers["Idempotency-Key"] = key
        if admin is not None:
            headers["X-Admin-Key"] = admin
        request = Request(self.base + path, data=data, headers=headers, method=method)
        start = perf_counter_ns()
        try:
            response = HTTP.open(request, timeout=60)
        except HTTPError as error:
            response = error
        with response:
            raw = response.read()
            elapsed = (perf_counter_ns() - start) / 1_000_000
            return Response(response.status, raw, response.headers, elapsed)

    def expect(self, status, method, path, payload=None, **headers):
        response = self.request(method, path, payload, **headers)
        check(response.status == status, f"{method} {path} returned {response.status}, expected {status}")
        return response

    def wallet(self):
        user = self.expect(201, "POST", "/v1/users", {}).json()["id"]
        wallet = self.expect(201, "POST", "/v1/wallets", {"user_id": user, "currency": "INR"}).json()
        check(wallet["balance"] == 0 and wallet["currency"] == "INR", "Wallet must start at zero in INR")
        return wallet["id"]

    def deposit(self, wallet, amount):
        fields = {"amount": amount, "reference_id": uuid4().hex}
        return self.expect(201, "POST", f"/v1/wallets/{wallet}/deposits", fields, key=str(uuid4())).json()["id"]

    def balance(self, wallet):
        return self.expect(200, "GET", f"/v1/wallets/{wallet}").json()["balance"]

    def reconciled(self):
        report = self.expect(200, "GET", "/v1/reconciliation", admin=self.admin).json()
        checks = {item["name"]: item["result"] for item in report["checks"]}
        expected = {name: "pass" for name in ("currency_totals", "wallet_balances", "transaction_balance", "hash_chain")}
        check(report["status"] == "ok" and checks == expected, "Reconciliation did not pass all four checks")
        return report


def transfer_fields(sender, recipient, amount):
    return {"source_wallet_id": sender, "destination_wallet_id": recipient, "amount": amount,
            "reference_id": uuid4().hex}


def concurrent_transfers(ledger, pairs, count, amount):
    start = Barrier(len(pairs), timeout=30)

    def send(pair):
        start.wait()
        return [ledger.request("POST", "/v1/transfers", transfer_fields(*pair, amount), key=str(uuid4()))
                for _ in range(count)]

    with ThreadPoolExecutor(max_workers=len(pairs)) as pool:
        return [response for client_results in pool.map(send, pairs) for response in client_results]


def check_insufficient_funds(responses):
    for response in responses:
        if response.status == 422:
            check(response.json()["type"] == "/problems/insufficient-funds", "Unexpected business rejection")


def ledger_count(container):
    return int(psql(container, "-c", "SELECT count(*) FROM ledger_entries"))


@contextmanager
def unchanged_ledger(container):
    snapshot = "SELECT to_jsonb(e) FROM ledger_entries e ORDER BY e.chain_seq"
    before = psql(container, "-c", snapshot)
    yield
    check(psql(container, "-c", snapshot) == before, "Reconciliation changed ledger row contents")


def e2e_initial(ledger, container):
    sender, recipient = ledger.wallet(), ledger.wallet()
    first_deposit = UUID(ledger.deposit(sender, 600))
    requested_wallet = UUID(sender)
    sides = psql(container, "-c", f"""
        SELECT e.direction || '|' || e.amount || '|' || a.currency || '|' || a.account_type
            || '|' || (e.account_id = '{requested_wallet}')::text
        FROM ledger_entries e JOIN accounts a ON a.id = e.account_id
        WHERE e.transaction_id = '{first_deposit}'
        ORDER BY e.direction
        """).splitlines()
    check(sides == ["C|600|INR|wallet|true", "D|600|INR|funding|false"],
          "Deposit must credit the requested wallet and debit the funding account in the same currency")
    second_deposit = ledger.deposit(sender, 400)
    ledger.deposit(recipient, 100)
    history = f"/v1/wallets/{sender}/transactions"
    first_page = ledger.expect(200, "GET", history + "?limit=1").json()
    check([(item["transaction_id"], item["amount"]) for item in first_page["items"]] == [(second_deposit, 400)],
          "The first page must contain exactly the newer deposit")
    check(first_page["next_cursor"], "The first page must have a next cursor")
    next_page = ledger.expect(200, "GET", history + "?" + urlencode(
        {"limit": 1, "cursor": first_page["next_cursor"]})).json()
    check([(item["transaction_id"], item["amount"]) for item in next_page["items"]] == [(str(first_deposit), 600)],
          "The next page must contain exactly the first deposit")
    check(next_page["next_cursor"] is None and ledger.balance(sender) == 1000, "History terminates at the first deposit")

    fields = transfer_fields(sender, recipient, 300)
    key = str(uuid4())
    before = ledger_count(container)
    original = ledger.expect(201, "POST", "/v1/transfers", fields, key=key)
    replay = ledger.expect(201, "POST", "/v1/transfers", fields, key=key)
    location = original.headers["Location"]
    check(location and replay.headers["Location"] == location and replay.raw == original.raw,
          "Same-key replay must preserve 201, Location and the exact body")
    reference_replay = ledger.expect(200, "POST", "/v1/transfers", fields, key=str(uuid4()))
    check(reference_replay.json() == original.json() and reference_replay.headers["Location"] is None,
          "A new key with the original reference must return the same transfer")
    query = urlencode({"reference_id": fields["reference_id"]})
    by_reference = ledger.expect(200, "GET", "/v1/transfers?" + query).json()
    check(by_reference == ledger.expect(200, "GET", location).json() == original.json(), "Transfer reads must agree")
    check(ledger_count(container) == before + 2 and [ledger.balance(w) for w in (sender, recipient)] == [700, 400],
          "Transfer and retries must post precisely once")

    before = ledger_count(container)
    raced = concurrent_transfers(ledger, [(sender, recipient)] * 2, 1, 500)
    check(sorted(response.status for response in raced) == [201, 422], "Two competing debits must allow one success")
    check_insufficient_funds(raced)
    check(ledger_count(container) == before + 2 and [ledger.balance(w) for w in (sender, recipient)] == [200, 900],
          "One concurrent debit must add two entries and no wallet can go negative")
    return sender, recipient, location, original.json()


def e2e_after_restart(ledger, container, checkpoint, fixture):
    sender, recipient, location, original = fixture
    before = ledger_count(container)
    check([ledger.balance(w) for w in (sender, recipient)] == [200, 900] and before == 10,
          "Committed postings and balances must survive an application restart")
    check(ledger.expect(200, "GET", location).json() == original, "Original transfer must survive restart")
    route = location + "/reversals"
    ledger.expect(401, "POST", route)
    ledger.expect(401, "POST", route, admin="invalid-test-credential")
    for method in ("PUT", "PATCH", "DELETE"):
        error = ledger.expect(405, method, location)
        check({"type", "title", "status", "detail"} <= error.json().keys(), "405 must have all Problem Details fields")
    check(ledger_count(container) == before, "Rejected admin and mutation requests must post nothing")
    reversal = ledger.expect(201, "POST", route, admin=ledger.admin).json()
    ledger.expect(422, "POST", route, admin=ledger.admin)
    linked = ledger.expect(200, "GET", location).json()
    check(linked == {**original, "reversal_id": reversal["id"]}
          and reversal["original_transfer_id"] == original["id"], "The immutable transfer must link to one reversal")
    check(ledger_count(container) == before + 2 and [ledger.balance(w) for w in (sender, recipient)] == [500, 600],
          "Exactly one balanced reversal must restore the original amount")

    with unchanged_ledger(container):
        ledger.expect(401, "GET", "/v1/reconciliation")
    with unchanged_ledger(container):
        ledger.reconciled()
    wallet = UUID(sender)

    # Only a wallet balance in this disposable fixture is changed. The ledger stays untouched.
    psql(container, "-c", f"UPDATE accounts SET stored_balance = 501 WHERE id = '{wallet}'")
    try:
        with unchanged_ledger(container):
            report = ledger.expect(200, "GET", "/v1/reconciliation", admin=ledger.admin).json()
        check(report["status"] == "mismatch" and any(
            item["name"] == "wallet_balances" and item["result"] == "fail" for item in report["checks"]),
            "A completed scan must identify the deliberately mismatched wallet balance")
        check(ledger.balance(sender) == 501, "Reconciliation must leave the mismatched wallet balance unchanged")
    finally:
        psql(container, "-c", f"UPDATE accounts SET stored_balance = 500 WHERE id = '{wallet}'")

    removed = checkpoint.parent.parent / "retained-genesis.anchor"
    checkpoint.rename(removed)
    try:
        with unchanged_ledger(container):
            response = ledger.expect(503, "GET", "/v1/reconciliation", admin=ledger.admin)
        incomplete = response.json()
        check(response.headers.get_content_type() == "application/problem+json"
              and incomplete.get("type") == "/problems/checkpoint-unavailable"
              and incomplete.get("status") == 503
              and all(isinstance(incomplete.get(field), str) and incomplete[field].strip()
                      for field in ("title", "detail")),
              "Missing checkpoint must return a 503 Problem Details response with type, title, status and detail")
    finally:
        removed.rename(checkpoint)
    with unchanged_ledger(container):
        ledger.reconciled()


def workload_summary(responses):
    timings = sorted(response.ms for response in responses)
    return {"requests": len(responses), "statuses": dict(sorted(Counter(r.status for r in responses).items())),
            "p95_ms": timings[(95 * len(timings) + 99) // 100 - 1],
            "max_ms": timings[-1]}


def load(ledger, container):
    pairs = [(ledger.wallet(), ledger.wallet()) for _ in range(10)]
    for sender, _ in pairs:
        ledger.deposit(sender, 10_000)
    before = ledger_count(container)
    responses = concurrent_transfers(ledger, pairs, 100, 100)
    normal = workload_summary(responses)
    for index, (sender, recipient) in enumerate(pairs):
        succeeded = sum(r.status == 201 for r in responses[index * 100:(index + 1) * 100])
        check([ledger.balance(sender), ledger.balance(recipient)] == [10_000 - 100 * succeeded, 100 * succeeded],
              "A latency workload wallet pair must match its successful postings")
    posts = normal["statuses"].get(201, 0)
    check(ledger_count(container) == before + 2 * posts, "The latency workload must post exactly one pair per success")
    ledger.reconciled()
    normal["passed"] = posts == 1000 and normal["p95_ms"] < 200

    sender, recipient = ledger.wallet(), ledger.wallet()
    ledger.deposit(sender, 5_000)
    before = ledger_count(container)
    responses = concurrent_transfers(ledger, [(sender, recipient)] * 100, 1, 100)
    check_insufficient_funds(responses)
    contended = workload_summary(responses)
    posts = contended["statuses"].get(201, 0)
    balances = [ledger.balance(sender), ledger.balance(recipient)]
    check(balances == [5_000 - 100 * posts, 100 * posts] and min(balances) >= 0,
          "The contended wallet balances must match successful debits without overdrafts")
    check(ledger_count(container) == before + 2 * posts, "The contended workload must post one pair per success")
    ledger.reconciled()
    contended["wallet_balances"] = balances
    contended["passed"] = contended["statuses"] == {201: 50, 422: 50}
    return {"NFR-1": normal, "NFR-2": contended}


def run_suite(suite, java, jar):
    admin = base64.b64encode(secrets.token_bytes(32)).decode()
    key = base64.b64encode(secrets.token_bytes(32)).decode()
    db_password, app_password = secrets.token_hex(32), secrets.token_hex(32)
    environment = {"LEDGER_ADMIN_KEY": admin, "LEDGER_HMAC_KEY": key}
    with TemporaryDirectory(prefix="ledger-stage3-") as temp, database(db_password) as (container, port):
        directory = Path(temp)
        checkpoint = directory / "checkpoints" / "0000000000.anchor"
        checkpoint.parent.mkdir()
        checkpoint.write_bytes(f"0|null|{'0' * 64}|2026-01-01T00:00:00Z\n".encode("ascii"))
        version = psql(container, "-c", "SHOW server_version")
        with api(java, jar, directory, port, db_password, environment, app_password=app_password) as base:
            ledger = Ledger(base, admin)
            if suite == "load":
                return version, load(ledger, container)
            fixture = e2e_initial(ledger, container)
        with api(java, jar, directory, port, db_password, environment, app_password=app_password) as base:
            e2e_after_restart(Ledger(base, admin), container, checkpoint, fixture)
        return version, {f"E2E-0{i}": {"passed": True} for i in range(1, 6)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    parser.add_argument("--suite", required=True, choices=("e2e", "load"))
    parser.add_argument("--java", default="java")
    args = parser.parse_args()
    jar = args.jar.resolve(strict=True)
    docker = require_local_docker()
    java, java_version = java_runtime(args.java)
    postgres, results = run_suite(args.suite, java, jar)
    print(json.dumps({"os": platform.platform(), "java": java_version, "docker": docker,
                      "postgresql": postgres, "results": results}, indent=2))
    return 0 if all(item["passed"] for item in results.values()) else 1


if __name__ == "__main__":
    raise SystemExit(main())
