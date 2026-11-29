#!/usr/bin/env bash
# local-check (SK-2): build, test, start the server, call GET /v1/health, report each step.
#
# Usage: bash skills/local-check/scripts/local-check.sh [--port N] [--keep-running]
#   --port N         port for the local server, 1-65535 (default 8080)
#   --keep-running   after a fully successful run, leave the server (and the database) running
#
# Exit code: 0 when every step passed, 1 when a step failed, 2 on a usage error,
#            3 when reconciliation was inconclusive (only a hash_mismatch, under throwaway keys),
#            130 when interrupted (Ctrl-C) or terminated.
# Logs: target/local-check/step-N.log
# Works in Git Bash (Windows), macOS and Linux. Needs JDK 21+, Docker with Compose, curl.
#
# Safety: the build, the tests and the server only ever use the database container that this
# repository's docker-compose.yml runs on the local Docker engine. Ambient database settings
# (DB_URL, TEST_DB_URL, SPRING_DATASOURCE_*, SPRING_FLYWAY_*, ...) are overridden or rejected.

set -u

usage_error() {
    echo "local-check: $1" >&2
    echo "Usage: bash skills/local-check/scripts/local-check.sh [--port N] [--keep-running]" >&2
    exit 2
}

PORT=8080
KEEP_RUNNING=0
while [ $# -gt 0 ]; do
    case "$1" in
        --port)
            [ $# -ge 2 ] || usage_error "--port needs a value"
            PORT="$2"
            shift 2
            ;;
        --keep-running) KEEP_RUNNING=1; shift ;;
        -h|--help) sed -n '2,17p' "$0"; exit 0 ;;
        *) usage_error "unknown option: $1" ;;
    esac
done
case "$PORT" in ''|*[!0-9]*) usage_error "--port must be a number from 1 to 65535" ;; esac
if [ "${#PORT}" -gt 5 ] || [ "$PORT" -lt 1 ] || [ "$PORT" -gt 65535 ]; then
    usage_error "--port must be a number from 1 to 65535"
fi

ROOT="$(git rev-parse --show-toplevel 2>/dev/null)" || usage_error "run it inside the repository"
cd "$ROOT" || exit 2
LOG_DIR="target/local-check"
mkdir -p "$LOG_DIR"

STEP_NAMES=("Preflight" "Build" "Tests" "Start server" "Read-only API")
RESULTS=()
TIMES=()
DETAILS=()
FAILED_AT=""
CURRENT_STEP=0
CURRENT_PID=""      # the command a step is running right now
SERVER_PID=""       # the server this run started
DB_STARTED_BY_US=0
FINISHED_OK=0
CLEANED_UP=0
# Every JVM this run starts carries a unique marker, so cleanup can find and stop exactly the
# processes this run owns (on Windows a JVM's parent is not the shell that started it).
RUN_ID="lc$$-$RANDOM$RANDOM"
BUILD_MARK="-Dlocalcheck.run=$RUN_ID-build"
SERVER_MARK="-Dlocalcheck.run=$RUN_ID-server"

# ---- process and cleanup helpers --------------------------------------------------------

# Stops a process and everything it started (mvnw starts a JVM, for example).
kill_tree() {
    local pid="$1"
    [ -n "$pid" ] || return 0
    kill -0 "$pid" 2>/dev/null || return 0
    if [ -r "/proc/$pid/winpid" ] && command -v taskkill >/dev/null 2>&1; then
        # Git Bash on Windows: the JVM is a native process; stop the whole Windows process tree.
        taskkill //T //F //PID "$(cat "/proc/$pid/winpid")" >/dev/null 2>&1
    fi
    if command -v pkill >/dev/null 2>&1; then
        pkill -TERM -P "$pid" 2>/dev/null
    fi
    kill -TERM "$pid" 2>/dev/null
    for _ in 1 2 3 4 5 6 7 8 9 10; do
        kill -0 "$pid" 2>/dev/null || break
        sleep 1
    done
    kill -KILL "$pid" 2>/dev/null
    wait "$pid" 2>/dev/null
}

# kill_marked MARK: stops every process whose command line contains MARK, with its children.
kill_marked() {
    local mark="$1" pids pid
    if command -v powershell >/dev/null 2>&1 && command -v taskkill >/dev/null 2>&1; then
        pids="$(powershell -NoProfile -Command "Get-CimInstance Win32_Process | Where-Object { \$_.CommandLine -like '*$mark*' -and \$_.Name -ne 'powershell.exe' } | ForEach-Object { \$_.ProcessId }" 2>/dev/null | tr -d '\r')"
        for pid in $pids; do
            taskkill //T //F //PID "$pid" >/dev/null 2>&1
        done
    elif command -v pkill >/dev/null 2>&1; then
        pkill -TERM -f -- "$mark" 2>/dev/null
        sleep 2
        pkill -KILL -f -- "$mark" 2>/dev/null
    fi
}

cleanup() {
    [ "$CLEANED_UP" -eq 1 ] && return
    CLEANED_UP=1
    kill_tree "$CURRENT_PID"
    CURRENT_PID=""
    kill_marked "$BUILD_MARK"
    # --keep-running applies only to a fully successful run.
    if [ "$FINISHED_OK" -eq 1 ] && [ "$KEEP_RUNNING" -eq 1 ]; then
        return
    fi
    kill_tree "$SERVER_PID"
    SERVER_PID=""
    kill_marked "$SERVER_MARK"
    # Stop the database only if this run started it; a database that was already running stays.
    if [ "$DB_STARTED_BY_US" -eq 1 ]; then
        docker compose stop db >/dev/null 2>&1
    fi
}

on_signal() {
    trap - INT TERM
    echo "" >&2
    echo "local-check: interrupted during step $CURRENT_STEP (${STEP_NAMES[$CURRENT_STEP]}); cleaning up" >&2
    cleanup
    echo "RESULT: INTERRUPTED at step $CURRENT_STEP" >&2
    exit 130
}
trap on_signal INT TERM
trap cleanup EXIT

# run_limited SECONDS LOGFILE COMMAND...: runs a command with a time limit and returns its exit
# code, or 124 when it ran out of time. The command can be stopped by cleanup at any moment.
run_limited() {
    local limit="$1" log="$2"; shift 2
    "$@" >"$log" 2>&1 &
    CURRENT_PID=$!
    local waited=0
    while kill -0 "$CURRENT_PID" 2>/dev/null; do
        if [ "$waited" -ge "$limit" ]; then
            kill_tree "$CURRENT_PID"
            CURRENT_PID=""
            kill_marked "$BUILD_MARK"
            echo "local-check: timed out after ${limit}s" >>"$log"
            return 124
        fi
        sleep 1
        waited=$((waited + 1))
    done
    wait "$CURRENT_PID"
    local code=$?
    CURRENT_PID=""
    return "$code"
}

port_open() {
    (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null
}

record() {   # record STEP RESULT SECONDS DETAIL
    RESULTS[$1]="$2"; TIMES[$1]="$3"; DETAILS[$1]="$4"
    if [ "$2" = "FAIL" ] && [ -z "$FAILED_AT" ]; then FAILED_AT="$1"; fi
}

# env_file_value NAME: NAME's value from the repository's own .env (gitignored), read by name only.
# The file is never sourced or executed, and the value is never printed.
env_file_value() {
    [ -f .env ] || return 0
    tr -d '\r' <.env \
        | grep -m1 -E "^[[:space:]]*(export[[:space:]]+)?$1=" \
        | sed -E "s/^[[:space:]]*(export[[:space:]]+)?$1=//; s/^\"(.*)\"$/\1/; s/^'(.*)'$/\1/"
}

# local_get PATH [CURL ARGS...]: a request to this run's server only. -q (first) skips every curl config
# file and --noproxy '*' ignores proxy settings, so the admin key cannot leave this machine or reach a
# configured trace; the URL is the loopback address, never a name to resolve.
local_get() {
    local path="$1"; shift
    curl -q --noproxy '*' -s "$@" "http://127.0.0.1:$PORT$path"
}

# init_local_checkpoints DIR: for the script-managed folder only. Creates it and, when it is empty,
# publishes the genesis record atomically: written to a temporary file outside the folder, then
# hard-linked into place, which fails rather than replace an anchor that appeared meanwhile.
init_local_checkpoints() {
    local dir="$1" entries tmp anchor="$1/0000000000.anchor"
    mkdir -p "$dir" || return 1
    entries="$(ls -A "$dir")" || return 1
    [ -z "$entries" ] || return 0
    tmp="$(mktemp "$dir/../.genesis.XXXXXX")" || return 1
    if ! printf '0|null|%s|%s\n' "$(printf '0%.0s' $(seq 1 64))" "$(date -u +%Y-%m-%dT%H:%M:%SZ)" >"$tmp"; then
        rm -f "$tmp"
        return 1
    fi
    if ! ln "$tmp" "$anchor" 2>/dev/null && [ ! -e "$anchor" ]; then
        rm -f "$tmp"
        return 1
    fi
    rm -f "$tmp"
}

# random_key: 32 random bytes as canonical Base64 (44 characters), or nothing if no source produced one.
# /dev/urandom first: openssl rand inside $( ) has failed on Git Bash with an fflush error and left an
# unusable key. Never printed.
random_key() {
    local key
    key="$(head -c 32 /dev/urandom 2>/dev/null | base64 2>/dev/null | tr -d '\r\n')"
    if ! [[ "$key" =~ ^[A-Za-z0-9+/]{43}=$ ]] && command -v openssl >/dev/null 2>&1; then
        key="$(openssl rand -base64 32 2>/dev/null | tr -d '\r\n')"
    fi
    [[ "$key" =~ ^[A-Za-z0-9+/]{43}=$ ]] && printf '%s' "$key"
}

# ---- the only database this run may use -------------------------------------------------
# Scan the process environment because Bash's exported-variable list omits names containing dots
# or hyphens. Match Spring spellings on a normalized name and remove the original spelling.
spring_override_names() (
    shopt -s nocasematch
    while IFS= read -r name; do
        case "${name//[.-]/_}" in
            SPRING_APPLICATION_JSON|SPRING_DATASOURCE_*|SPRING_FLYWAY_*|SPRING_CONFIG_*|SPRING_PROFILES_*)
                # A line in a multiline value can look like another setting. Confirm it exists.
                if printenv "$name" >/dev/null; then printf '%s\n' "$name"; fi
                ;;
        esac
    done < <(env | cut -s -d= -f1)
)

OVERRIDE_ENV_ARGS=(-u MAVEN_ARGS)
ignored=""
while IFS= read -r var; do
    OVERRIDE_ENV_ARGS+=(-u "$var")
    ignored="$ignored $var"
done < <(spring_override_names)
# Options every JVM picks up automatically. The JVM prints them ("Picked up JAVA_TOOL_OPTIONS: ...")
# and they can carry secrets, so they are never passed to a JVM this script starts and their
# values are never printed.
JVM_OPTION_VARS="JAVA_TOOL_OPTIONS _JAVA_OPTIONS JDK_JAVA_OPTIONS"

# java_version_line: the "java version" / "openjdk version" line only, read with the JVM option
# variables removed, so no other Java output can reach the report.
java_version_line() {
    (
        for var in $JVM_OPTION_VARS; do unset "$var"; done
        java -version 2>&1
    ) | tr -d '\r' | grep -m1 -oE '(openjdk|java) version "[0-9][0-9._+-]*"'
}

# Credentials for the local container: the same defaults docker-compose.yml uses.
LOCAL_DB_USER="${DB_USERNAME:-ledger}"
LOCAL_DB_PASSWORD="${DB_PASSWORD:-ledger_local_only}"
LOCAL_DB_URL=""
LOCAL_TEST_DB_URL=""
DB_PORT=""

# safe_env COMMAND...: runs a command with the database pinned to the local container. The values
# are exported in a subshell (not passed as arguments), so no password appears in a command line.
safe_env() {
    (
        for var in $JVM_OPTION_VARS; do unset "$var"; done
        export DB_URL="$LOCAL_DB_URL" TEST_DB_URL="$LOCAL_TEST_DB_URL"
        export DB_USERNAME="$LOCAL_DB_USER" DB_PASSWORD="$LOCAL_DB_PASSWORD"
        exec env "${OVERRIDE_ENV_ARGS[@]}" "$@"
    )
}

# safe_maven ARGS...: the Maven wrapper under safe_env; its JVM carries the build marker.
safe_maven() {
    (
        export MAVEN_OPTS="${MAVEN_OPTS:-} $BUILD_MARK"
        safe_env ./mvnw "$@"
    )
}

docker_is_local() {
    local host
    host="${DOCKER_HOST:-$(docker context inspect --format '{{.Endpoints.docker.Host}}' 2>/dev/null)}"
    case "$host" in
        unix://*|npipe://*) return 0 ;;
        *) return 1 ;;
    esac
}

# ---- Step 0: preflight ------------------------------------------------------------------
CURRENT_STEP=0
start=$SECONDS
problem=""
for var in DB_URL TEST_DB_URL MAVEN_ARGS $JVM_OPTION_VARS; do
    if [ -n "${!var:-}" ]; then ignored="$ignored $var"; fi
done
# JVM and Maven options are checked before any Java runs. Only variable names are reported,
# never their values.
conflicting=""
for var in $JVM_OPTION_VARS MAVEN_OPTS; do
    if printf '%s' "${!var:-}" | grep -qiE 'spring\.|datasource|flyway'; then
        conflicting="$conflicting $var"
    fi
done
JAVA_VERSION="$(java_version_line)"
java_major="$(printf '%s' "$JAVA_VERSION" | sed -E 's/.*version "([0-9]+).*/\1/')"
if [ -n "$conflicting" ]; then
    problem="Spring or database settings found in:$conflicting; unset them (values not shown)"
elif ! [[ "$java_major" =~ ^[0-9]+$ ]] || [ "$java_major" -lt 21 ]; then
    problem="JDK 21 or newer not found"
elif ! docker_is_local; then
    problem="Docker does not point at the local engine (DOCKER_HOST or the docker context is remote)"
elif ! docker info >"$LOG_DIR/step-0.log" 2>&1; then
    problem="Docker is not running (docker info failed)"
elif port_open "$PORT"; then
    problem="port $PORT is already in use; stop that process or use --port"
else
    if docker compose ps --status running --services 2>/dev/null | grep -qx db; then
        DB_STARTED_BY_US=0
    else
        DB_STARTED_BY_US=1
    fi
    if ! run_limited 120 "$LOG_DIR/step-0.log" docker compose up -d --wait db; then
        problem="PostgreSQL container did not become healthy (docker compose up -d --wait db)"
    else
        mapping="$(docker compose port db 5432 2>/dev/null | tr -d '\r' | tail -1)"
        DB_PORT="${mapping##*:}"
        if ! [[ "$DB_PORT" =~ ^[0-9]+$ ]]; then
            problem="could not find the local port of the db container (docker compose port db 5432)"
        else
            LOCAL_DB_URL="jdbc:postgresql://localhost:$DB_PORT/ledger"
            LOCAL_TEST_DB_URL="jdbc:postgresql://localhost:$DB_PORT/ledger_test"
        fi
    fi
fi
if [ -n "$problem" ]; then
    record 0 FAIL $((SECONDS - start)) "$problem"
else
    detail="Java $java_major, local Docker, PostgreSQL 18 on localhost:$DB_PORT, port $PORT free"
    [ -n "$ignored" ] && detail="$detail; ignored:$ignored"
    record 0 PASS $((SECONDS - start)) "$detail"
fi

# ---- Step 1: build ----------------------------------------------------------------------
JAR=""
if [ -z "$FAILED_AT" ]; then
    CURRENT_STEP=1
    start=$SECONDS
    if run_limited 300 "$LOG_DIR/step-1.log" safe_maven -B -DskipTests package; then
        JAR="$(ls target/*.jar 2>/dev/null | grep -v '\.original$' | head -1)"
        if [ -n "$JAR" ]; then
            record 1 PASS $((SECONDS - start)) "$JAR"
        else
            record 1 FAIL $((SECONDS - start)) "build succeeded but no jar in target/"
        fi
    else
        tr -d '\r' <"$LOG_DIR/step-1.log" >"$LOG_DIR/step-1.clean.log"
        # Prefer a compiler error with file and line, then Maven's "Failed to execute goal" line.
        first_error="$(grep -m1 -E '\.java:\[[0-9]+' "$LOG_DIR/step-1.clean.log")"
        [ -z "$first_error" ] && first_error="$(grep -m1 'Failed to execute goal' "$LOG_DIR/step-1.clean.log")"
        first_error="$(echo "$first_error" | sed -E 's/^\[ERROR\] *//; s/^Failed to execute goal .*maven-([a-z]+)-plugin[^(]*\(([^)]*)\) on project [^:]*: /\1: /; s#([A-Za-z]:)?[^ ]*[\\/]([A-Za-z0-9_]+\.java)#\2#g' | cut -c1-200)"
        record 1 FAIL $((SECONDS - start)) "${first_error:-build failed}"
    fi
fi

# ---- Step 2: tests ----------------------------------------------------------------------
if [ -z "$FAILED_AT" ]; then
    CURRENT_STEP=2
    start=$SECONDS
    run_limited 600 "$LOG_DIR/step-2.log" safe_maven -B verify
    code=$?
    tr -d '\r' <"$LOG_DIR/step-2.log" >"$LOG_DIR/step-2.clean.log"
    summary="$(grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$' "$LOG_DIR/step-2.clean.log" | tail -1 \
        | sed -E 's/.*Tests run: ([0-9]+), Failures: ([0-9]+), Errors: ([0-9]+), Skipped: ([0-9]+)/\1 run, \2 failed, \3 errors, \4 skipped/')"
    if [ "$code" -eq 0 ]; then
        record 2 PASS $((SECONDS - start)) "${summary:-tests passed}"
    else
        failed_tests="$(grep -E '^\[ERROR\]   [A-Za-z0-9_.]+\.[A-Za-z0-9_]+' "$LOG_DIR/step-2.clean.log" | awk '{print $2}' \
            | sed 's/:.*//' | sort -u | head -5 | tr '\n' ' ')"
        checkstyle="$(grep -m1 -E 'You have [1-9][0-9]* Checkstyle' "$LOG_DIR/step-2.clean.log" | cut -c1-120)"
        reason="${summary:-${checkstyle:-verify failed (code $code)}}"
        [ -n "$failed_tests" ] && reason="$reason: $failed_tests"
        record 2 FAIL $((SECONDS - start)) "$reason"
    fi
fi

# ---- Step 3: start the server -----------------------------------------------------------
if [ -z "$FAILED_AT" ]; then
    CURRENT_STEP=3
    start=$SECONDS
    # Keys (NFR-8): the developer's own LEDGER_HMAC_KEY and LEDGER_ADMIN_KEY from the environment or .env,
    # so the local ledger stays verifiable across runs; otherwise throwaway keys for this run only.
    # Never printed or written to logs.
    HMAC_KEY="${LEDGER_HMAC_KEY:-$(env_file_value LEDGER_HMAC_KEY)}"
    ADMIN_KEY="${LEDGER_ADMIN_KEY:-$(env_file_value LEDGER_ADMIN_KEY)}"
    STABLE_KEYS=0
    KEY_SOURCE="throwaway keys"
    key_problem=""
    if [ -n "$HMAC_KEY" ] || [ -n "$ADMIN_KEY" ]; then
        if [ -z "$HMAC_KEY" ] || [ -z "$ADMIN_KEY" ]; then
            key_problem="set both LEDGER_HMAC_KEY and LEDGER_ADMIN_KEY (environment or .env), or neither"
        fi
        STABLE_KEYS=1
        KEY_SOURCE="keys from .env or the environment"
    else
        HMAC_KEY="$(random_key)"
        ADMIN_KEY="$(random_key)"
        if [ -z "$HMAC_KEY" ] || [ -z "$ADMIN_KEY" ]; then
            key_problem="could not generate throwaway keys (/dev/urandom and openssl both failed)"
        fi
    fi
    # Retained checkpoints (ADR-004) for reconciliation, outside PostgreSQL. A folder set in
    # LEDGER_CHECKPOINT_DIR is an archive: it is passed to the server as it is and never written. Only the
    # script-managed .local/checkpoints is created and, when empty, given the genesis record.
    CHECKPOINT_DIR="${LEDGER_CHECKPOINT_DIR:-$(env_file_value LEDGER_CHECKPOINT_DIR)}"
    : >"$LOG_DIR/step-3.log"
    if [ -n "$CHECKPOINT_DIR" ]; then
        CHECKPOINT_NOTE="checkpoints in $CHECKPOINT_DIR (configured, not written)"
    else
        CHECKPOINT_DIR=".local/checkpoints"
        CHECKPOINT_NOTE="checkpoints in $CHECKPOINT_DIR"
        if [ -z "$key_problem" ] && ! init_local_checkpoints "$CHECKPOINT_DIR" 2>>"$LOG_DIR/step-3.log"; then
            key_problem="could not prepare the local checkpoint folder $CHECKPOINT_DIR (see step-3.log)"
        fi
    fi
    if [ -n "$key_problem" ]; then
        printf '%s\n' "$key_problem" >>"$LOG_DIR/step-3.log"
        record 3 FAIL $((SECONDS - start)) "$key_problem"
    else
        # The command-line datasource URL outranks every other Spring setting.
        LEDGER_ADMIN_KEY="$ADMIN_KEY" LEDGER_HMAC_KEY="$HMAC_KEY" LEDGER_CHECKPOINT_DIR="$CHECKPOINT_DIR" \
            SERVER_PORT="$PORT" \
            safe_env java "$SERVER_MARK" -jar "$JAR" "--spring.datasource.url=$LOCAL_DB_URL" \
            >"$LOG_DIR/step-3.log" 2>&1 &
        SERVER_PID=$!
    fi
    up=0
    for _ in $(seq 1 60); do
        if [ -z "$SERVER_PID" ] || ! kill -0 "$SERVER_PID" 2>/dev/null; then break; fi
        if port_open "$PORT"; then up=1; break; fi
        sleep 1
    done
    if [ -n "$key_problem" ]; then
        :
    elif [ "$up" -eq 1 ]; then
        record 3 PASS $((SECONDS - start)) "port $PORT, $KEY_SOURCE, $CHECKPOINT_NOTE"
    elif kill -0 "$SERVER_PID" 2>/dev/null; then
        record 3 FAIL $((SECONDS - start)) "server did not open port $PORT within 60s"
    else
        record 3 FAIL $((SECONDS - start)) "server exited: $(grep -m1 -E 'APPLICATION FAILED|ERROR' "$LOG_DIR/step-3.log" | cut -c1-140)"
        SERVER_PID=""
    fi
fi

# ---- Step 4: call the read-only endpoints -----------------------------------------------
if [ -z "$FAILED_AT" ]; then
    CURRENT_STEP=4
    start=$SECONDS
    status="$(local_get /v1/health -o "$LOG_DIR/health-body.json" -w '%{http_code}' --max-time 15)"
    body="$(cat "$LOG_DIR/health-body.json" 2>/dev/null)"
    # Reconciliation never changes data (FR-5.10). The admin key reaches curl on stdin as a config line,
    # so it is never on a command line, in a file or in the logs.
    recon_status="$(printf 'header = "X-Admin-Key: %s"\n' "$ADMIN_KEY" \
        | local_get /v1/reconciliation -K - -o "$LOG_DIR/reconciliation-body.json" -w '%{http_code}' --max-time 30)"
    recon="$(grep -m1 -oE '"status":"(ok|mismatch)"' "$LOG_DIR/reconciliation-body.json" 2>/dev/null \
        | sed -E 's/.*:"(.*)"/\1/')"
    # The failed checks by name (docs/reconciliation.md). Only hash_chain depends on the HMAC key.
    failed_checks="$(grep -oE '"name":"[a-z_]+","result":"fail"' "$LOG_DIR/reconciliation-body.json" 2>/dev/null \
        | sed -E 's/"name":"([a-z_]+)".*/\1/' | sort -u | tr '\n' ' ' | sed 's/ $//')"
    key_independent="$(printf '%s\n' $failed_checks | grep -v -x -e hash_chain -e '' | tr '\n' ' ' | sed 's/ $//')"
    # The hash_chain check's failure reasons. Only hash_mismatch (a MAC that does not verify) can come from
    # another key; a sequence gap, a predecessor mismatch, bad metadata, a checkpoint or head problem cannot.
    chain_reasons="$(tr -d '\r\n' <"$LOG_DIR/reconciliation-body.json" 2>/dev/null \
        | sed -n 's/.*"name":"hash_chain"//p' | sed 's/{"name":".*//' \
        | grep -oE '"reason":"[a-z_]+"' | sed -E 's/"reason":"([a-z_]+)"/\1/' | sort -u | tr '\n' ' ' | sed 's/ $//')"
    printf 'GET /v1/health: HTTP %s\n%s\nGET /v1/reconciliation: HTTP %s, status %s, failed checks: %s, hash_chain reasons: %s (body in reconciliation-body.json)\n' \
        "$status" "$body" "$recon_status" "${recon:-none}" "${failed_checks:-none}" "${chain_reasons:-none}" \
        >"$LOG_DIR/step-4.log"
    if ! { [ "$status" = "200" ] && echo "$body" | grep -q '"status":"ok"' && echo "$body" | grep -q '"database":"ok"'; }; then
        record 4 FAIL $((SECONDS - start)) "health: ${status:-no response} ${body}"
    elif [ "$recon_status" != "200" ] || [ -z "$recon" ]; then
        record 4 FAIL $((SECONDS - start)) "health ok; reconciliation: HTTP ${recon_status:-no response}: read the \
problem details in reconciliation-body.json (a 503 can mean a missing checkpoint archive)"
    elif [ "$recon" = "ok" ]; then
        record 4 PASS $((SECONDS - start)) "health ok; reconciliation ok"
    elif [ -n "$key_independent" ] || [ -z "$failed_checks" ]; then
        # Totals, balances or transaction shape: wrong whatever the keys (FR-5).
        record 4 FAIL $((SECONDS - start)) "health ok; reconciliation mismatch in ${key_independent:-unnamed checks}: \
see reconciliation-body.json"
    elif [ "$STABLE_KEYS" -eq 1 ]; then
        record 4 FAIL $((SECONDS - start)) "health ok; reconciliation mismatch in hash_chain (${chain_reasons:-no \
reason}) with stable keys: read reconciliation-body.json"
    elif [ "$chain_reasons" != "hash_mismatch" ]; then
        # A structural break: no key explains a missing sequence, a broken link or a moved head.
        record 4 FAIL $((SECONDS - start)) "health ok; hash_chain ${chain_reasons:-failure without a reason} is a \
structural break that no key explains: read reconciliation-body.json"
    else
        # Entries hashed with other throwaway keys fail exactly like a tampered MAC: no verdict either way.
        record 4 INCONCLUSIVE $((SECONDS - start)) "health ok; hash_mismatch under throwaway keys cannot be told \
apart from tampering: read reconciliation-body.json, then rerun with your own LEDGER_HMAC_KEY and LEDGER_ADMIN_KEY"
    fi
fi

# ---- Step 5: report and clean up --------------------------------------------------------
INCONCLUSIVE_AT=""
[ "${RESULTS[4]:-}" = "INCONCLUSIVE" ] && INCONCLUSIVE_AT=4
[ -z "$FAILED_AT" ] && [ -z "$INCONCLUSIVE_AT" ] && FINISHED_OK=1
trap - INT TERM
cleanup

echo "local-check  $(date '+%Y-%m-%d %H:%M')  ($(uname -s), ${JAVA_VERSION:-Java version unknown})"
for i in 0 1 2 3 4; do
    result="${RESULTS[$i]:-SKIP}"
    if [ "$result" = "SKIP" ]; then
        printf '[SKIP] %d %s\n' "$i" "${STEP_NAMES[$i]}"
    else
        printf '[%s] %d %-15s %4ss  %s\n' "$result" "$i" "${STEP_NAMES[$i]}" "${TIMES[$i]}" "${DETAILS[$i]}"
    fi
done
if [ "$FINISHED_OK" -eq 1 ]; then
    if [ "$KEEP_RUNNING" -eq 1 ]; then
        echo "RESULT: PASS  (server left running on port $PORT)"
    else
        echo "RESULT: PASS"
    fi
    exit 0
fi
if [ -z "$FAILED_AT" ]; then
    echo "RESULT: INCONCLUSIVE at step $INCONCLUSIVE_AT  (log: $LOG_DIR/step-$INCONCLUSIVE_AT.log)"
    exit 3
fi
echo "RESULT: FAIL at step $FAILED_AT  (log: $LOG_DIR/step-$FAILED_AT.log)"
exit 1
