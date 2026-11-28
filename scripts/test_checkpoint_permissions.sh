#!/usr/bin/env bash
# Acceptance check on the disposable Ubuntu CI runner and its throwaway PostgreSQL service only.
set -Eeuo pipefail
trap 'echo "Checkpoint acceptance check failed at line ${LINENO}" >&2' ERR
[[ ${GITHUB_ACTIONS:-} == true && ${RUNNER_ENVIRONMENT:-} == github-hosted ]]
sudo groupadd ledger-readers
for identity in ledger-archive ledger-checkpoint ledger-api; do
    sudo useradd --system --no-create-home --shell /usr/sbin/nologin "$identity"
done
sudo usermod -aG ledger-readers ledger-checkpoint
sudo usermod -aG ledger-readers ledger-api
root=/var/lib/ledger-checkpoints
sudo install -d -m 0755 "$root" /opt/ledger /usr/local/libexec
sudo install -d -o ledger-archive -g ledger-readers -m 2750 "$root/records"
sudo install -d -o ledger-archive -g ledger-readers -m 2700 "$root/staging"
sudo install -m 0644 target/financial-ledger-api-*.jar /opt/ledger/ledger.jar
sudo install -m 0755 ops/checkpoints/ledger-publish-checkpoint /usr/local/libexec/
sudo update-alternatives --install /usr/bin/java java "$JAVA_HOME/bin/java" 2100
sudo update-alternatives --set java "$JAVA_HOME/bin/java"
printf '%s\n' 'ledger-checkpoint ALL=(ledger-archive) NOPASSWD: NOSETENV: /usr/local/libexec/ledger-publish-checkpoint ""' \
    | sudo tee /etc/sudoers.d/ledger-publisher >/dev/null
sudo chmod 0440 /etc/sudoers.d/ledger-publisher
sudo visudo -cf /etc/sudoers.d/ledger-publisher

export PGHOST=localhost PGDATABASE=ledger_test PGUSER=ledger PGPASSWORD=ledger_local_only
export CHECKPOINT_DB_USER=w5_checkpoint_reader CHECKPOINT_DB_URL=jdbc:postgresql://localhost:5432/ledger_test
CHECKPOINT_DB_PASSWORD=$(openssl rand -hex 24)
LEDGER_HMAC_KEY=$(openssl rand -base64 32)
export CHECKPOINT_DB_PASSWORD LEDGER_HMAC_KEY
psql -X -q -v ON_ERROR_STOP=1 <<'SQL'
\getenv reader_password CHECKPOINT_DB_PASSWORD
CREATE ROLE w5_checkpoint_reader LOGIN PASSWORD :'reader_password';
GRANT SELECT ON accounts, ledger_entries, chain_head TO w5_checkpoint_reader;
SQL
run_worker() {
    sudo --preserve-env=CHECKPOINT_DB_URL,CHECKPOINT_DB_USER,CHECKPOINT_DB_PASSWORD,LEDGER_HMAC_KEY \
        -u ledger-checkpoint /usr/bin/java -Dloader.main=io.github.oct8hacker.ledger.chain.CheckpointWriter \
        -cp /opt/ledger/ledger.jar org.springframework.boot.loader.launch.PropertiesLauncher "$1"
}
cd /opt/ledger
run_worker init
run_worker run
record="$root/records/0000000000.anchor"
for identity in ledger-api ledger-checkpoint; do
    sudo -u "$identity" /usr/bin/python3 - "$record" <<'PY'
import os
from pathlib import Path
import sys

record = Path(sys.argv[1])
assert record.read_bytes().startswith(b"0|null|"), "reader could not read genesis"
for path, flags in [(record, os.O_WRONLY), (record.parent / "unexpected.anchor", os.O_CREAT | os.O_EXCL | os.O_WRONLY)]:
    try:
        fd = os.open(path, flags, 0o600)
    except PermissionError:
        continue
    os.close(fd)
    raise AssertionError(f"unexpected write access: {path}")
PY
done
[[ $(sudo find "$root/records" -maxdepth 1 -name "*.anchor" -printf x | wc -c) == 1 ]]
# Independently compute a committed INR pair using PostgreSQL's pgcrypto as the test oracle.
psql -X -q -v ON_ERROR_STOP=1 <<'SQL'
\getenv signing_key LEDGER_HMAC_KEY
BEGIN;
CREATE EXTENSION pgcrypto;
INSERT INTO users VALUES (gen_random_uuid(), now()) RETURNING id AS user_id \gset
INSERT INTO accounts (id, account_type, currency) VALUES (gen_random_uuid(),'wallet','INR')
RETURNING id AS wallet_id \gset
INSERT INTO wallets(account_id,currency,user_id) VALUES (:'wallet_id','INR',:'user_id');
SELECT account_id AS funding_id FROM funding_accounts WHERE currency='INR' \gset
INSERT INTO transactions(id,type,currency,reference_id,request_fingerprint,created_at)
VALUES(gen_random_uuid(),'deposit','INR','checkpoint-ci',decode(repeat('00',32),'hex'),now())
RETURNING id AS tx_id \gset
SELECT gen_random_uuid() AS debit_id, gen_random_uuid() AS credit_id \gset
\set stamp '2026-11-01T12:01:02.120000Z'
WITH fields(seq,id,kind,account,dir) AS (
  VALUES (1,:'debit_id','funding',:'funding_id','D'),(2,:'credit_id','wallet',:'wallet_id','C')
), canonical AS (
  SELECT *,convert_to(concat_ws('|','v1','1',seq,id,:'tx_id',kind,account,dir,125,'INR',:'stamp'),'UTF8') AS bytes
  FROM fields
), debit AS (
  SELECT *,decode(repeat('00',32),'hex') AS prev FROM canonical WHERE seq=1
), pair AS (
  SELECT * FROM debit UNION ALL
  SELECT c.*,hmac(d.prev || d.bytes,decode(:'signing_key','base64'),'sha256') FROM canonical c,debit d WHERE c.seq=2
)
INSERT INTO ledger_entries(id,transaction_id,account_id,direction,amount,chain_seq,
                           prev_hash,entry_hash,format_version,key_id,created_at)
SELECT id::uuid,:'tx_id',account::uuid,dir,125,seq,prev,
       hmac(prev || bytes,decode(:'signing_key','base64'),'sha256'),1,1,:'stamp' FROM pair;
UPDATE accounts SET stored_balance=125 WHERE id=:'wallet_id';
UPDATE accounts SET stored_balance=-125 WHERE id=:'funding_id';
UPDATE chain_head SET last_seq=2,last_hash=(SELECT entry_hash FROM ledger_entries WHERE chain_seq=2);
COMMIT;
SQL
run_worker run
run_worker run
[[ $(sudo find "$root/records" -maxdepth 1 -name "*.anchor" -printf x | wc -c) == 2 ]]
sudo -u ledger-api grep -q '^2|' "$root/records/0000000001.anchor"
psql -X -q -v ON_ERROR_STOP=1 -c 'UPDATE ledger_entries SET amount=126 WHERE chain_seq=2'
status=0
run_worker run || status=$?
if [[ $status != 2 ]]; then
    echo "Expected ledger integrity failure (exit 2), got $status" >&2
    exit 1
fi
[[ $(sudo find "$root/records" -maxdepth 1 -name "*.anchor" -printf x | wc -c) == 2 ]]
