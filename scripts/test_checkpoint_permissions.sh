#!/usr/bin/env bash
# Acceptance check on the disposable Ubuntu CI runner and its throwaway PostgreSQL service only.
set -euo pipefail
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
sudo -u ledger-api test -r "$record"
for identity in ledger-api ledger-checkpoint; do
    sudo -u "$identity" test ! -w "$record"
    sudo -u "$identity" test ! -w "$root/records"
done
[[ $(sudo ls -1 "$root/records" | wc -l) == 1 ]]
psql -X -q -v ON_ERROR_STOP=1 -c 'UPDATE chain_head SET last_seq=1'
if run_worker run; then
    echo "Expected refusal of inconsistent ledger head" >&2
    exit 1
fi
[[ $(sudo ls -1 "$root/records" | wc -l) == 1 ]]
