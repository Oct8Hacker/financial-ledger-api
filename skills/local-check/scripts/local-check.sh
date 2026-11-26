#!/usr/bin/env bash
# local-check (SK-2): build, test, start the server, call GET /v1/health, report each step.
#
# Usage: bash skills/local-check/scripts/local-check.sh [--port N] [--keep-running]
#   --port N         port for the local server (default 8080)
#   --keep-running   leave the server running after step 4
#
# Exit code: 0 when every step passed, 1 when a step failed, 2 on a usage error.
# Logs: target/local-check/step-N.log
# Works in Git Bash (Windows), macOS and Linux. Needs JDK 21+, Docker with Compose, curl.

set -u

PORT=8080
KEEP_RUNNING=0
while [ $# -gt 0 ]; do
    case "$1" in
        --port) PORT="${2:-}"; shift 2 ;;
        --keep-running) KEEP_RUNNING=1; shift ;;
        -h|--help) sed -n '2,10p' "$0"; exit 0 ;;
        *) echo "Unknown option: $1" >&2; exit 2 ;;
    esac
done
case "$PORT" in ''|*[!0-9]*) echo "--port needs a number" >&2; exit 2 ;; esac

ROOT="$(git rev-parse --show-toplevel 2>/dev/null)" || { echo "Run inside the repository." >&2; exit 2; }
cd "$ROOT" || exit 2
LOG_DIR="target/local-check"
mkdir -p "$LOG_DIR"

STEP_NAMES=("Preflight" "Build" "Tests" "Start server" "GET /v1/health")
RESULTS=()      # PASS / FAIL / SKIP per step
TIMES=()        # seconds per step
DETAILS=()      # one-line detail per step
FAILED_AT=""
SERVER_PID=""
DB_STARTED_BY_US=0

port_open() {
    (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null
}

# run_limited SECONDS LOGFILE COMMAND...: runs a command with a time limit; returns its exit
# code, or 124 when it ran out of time.
run_limited() {
    local limit="$1" log="$2"; shift 2
    "$@" >"$log" 2>&1 &
    local pid=$! waited=0
    while kill -0 "$pid" 2>/dev/null; do
        if [ "$waited" -ge "$limit" ]; then
            kill "$pid" 2>/dev/null
            sleep 1
            kill -9 "$pid" 2>/dev/null
            echo "local-check: timed out after ${limit}s" >>"$log"
            return 124
        fi
        sleep 1
        waited=$((waited + 1))
    done
    wait "$pid"
}

record() {   # record STEP RESULT SECONDS DETAIL
    RESULTS[$1]="$2"; TIMES[$1]="$3"; DETAILS[$1]="$4"
    if [ "$2" = "FAIL" ] && [ -z "$FAILED_AT" ]; then FAILED_AT="$1"; fi
}

random_key() {   # 32 random bytes, base64; never printed
    if command -v openssl >/dev/null 2>&1; then
        openssl rand -base64 32
    else
        head -c 32 /dev/urandom | base64
    fi
}

stop_server() {
    [ -n "$SERVER_PID" ] || return 0
    kill "$SERVER_PID" 2>/dev/null
    for _ in 1 2 3 4 5 6 7 8 9 10; do
        port_open "$PORT" || break
        sleep 1
    done
    if port_open "$PORT" && command -v taskkill >/dev/null 2>&1; then
        # Windows: the JVM can outlive the shell's kill; stop whatever this run started on the port.
        for pid in $(netstat -ano 2>/dev/null | grep -E "[:.]$PORT .*LISTEN" | awk '{print $NF}' | sort -u); do
            taskkill //PID "$pid" //F >/dev/null 2>&1
        done
    fi
    SERVER_PID=""
}

# ---- Step 0: preflight ------------------------------------------------------------------
start=$SECONDS
problem=""
java_major="$(java -version 2>&1 | head -1 | sed -E 's/.*version "([0-9]+).*/\1/')"
if ! [[ "$java_major" =~ ^[0-9]+$ ]] || [ "$java_major" -lt 21 ]; then
    problem="JDK 21 or newer not found (java -version: ${java_major:-none})"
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
    fi
fi
if [ -n "$problem" ]; then
    record 0 FAIL $((SECONDS - start)) "$problem"
else
    record 0 PASS $((SECONDS - start)) "Java $java_major, Docker up, PostgreSQL 18 healthy, port $PORT free"
fi

# ---- Step 1: build ----------------------------------------------------------------------
JAR=""
if [ -z "$FAILED_AT" ]; then
    start=$SECONDS
    if run_limited 300 "$LOG_DIR/step-1.log" ./mvnw -B -DskipTests package; then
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
    start=$SECONDS
    run_limited 600 "$LOG_DIR/step-2.log" ./mvnw -B verify
    code=$?
    tr -d '\r' <"$LOG_DIR/step-2.log" >"$LOG_DIR/step-2.clean.log"
    summary="$(grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$' "$LOG_DIR/step-2.clean.log" | tail -1 \
        | sed -E 's/.*Tests run: ([0-9]+), Failures: ([0-9]+), Errors: ([0-9]+), Skipped: ([0-9]+)/\1 run, \2 failed, \3 errors, \4 skipped/')"
    if [ "$code" -eq 0 ]; then
        record 2 PASS $((SECONDS - start)) "${summary:-tests passed}"
    else
        failed_tests="$(grep -E '^\[ERROR\]   [A-Za-z0-9_.]+\.[A-Za-z0-9_]+' "$LOG_DIR/step-2.clean.log" | awk '{print $2}' \
            | sed 's/:.*//' | sort -u | head -5 | tr '\n' ' ')"
        checkstyle="$(grep -m1 -E 'Checkstyle violation|You have [1-9][0-9]* Checkstyle' "$LOG_DIR/step-2.clean.log" | cut -c1-120)"
        reason="${summary:-${checkstyle:-verify failed (code $code)}}"
        [ -n "$failed_tests" ] && reason="$reason: $failed_tests"
        record 2 FAIL $((SECONDS - start)) "$reason"
    fi
fi

# ---- Step 3: start the server -----------------------------------------------------------
if [ -z "$FAILED_AT" ]; then
    start=$SECONDS
    # Throwaway local keys (NFR-8): generated per run, never printed or written to logs.
    LEDGER_ADMIN_KEY="$(random_key)" LEDGER_HMAC_KEY="$(random_key)" SERVER_PORT="$PORT" \
        java -jar "$JAR" >"$LOG_DIR/step-3.log" 2>&1 &
    SERVER_PID=$!
    up=0
    for _ in $(seq 1 60); do
        if ! kill -0 "$SERVER_PID" 2>/dev/null; then break; fi
        if port_open "$PORT"; then up=1; break; fi
        sleep 1
    done
    if [ "$up" -eq 1 ]; then
        record 3 PASS $((SECONDS - start)) "port $PORT"
    elif kill -0 "$SERVER_PID" 2>/dev/null; then
        record 3 FAIL $((SECONDS - start)) "server did not open port $PORT within 60s"
    else
        record 3 FAIL $((SECONDS - start)) "server exited: $(grep -m1 -E 'APPLICATION FAILED|ERROR' "$LOG_DIR/step-3.log" | cut -c1-140)"
        SERVER_PID=""
    fi
fi

# ---- Step 4: call the read-only endpoint ------------------------------------------------
if [ -z "$FAILED_AT" ]; then
    start=$SECONDS
    status="$(curl -s -o "$LOG_DIR/health-body.json" -w '%{http_code}' --max-time 15 "http://localhost:$PORT/v1/health")"
    body="$(cat "$LOG_DIR/health-body.json" 2>/dev/null)"
    printf 'HTTP %s\n%s\n' "$status" "$body" >"$LOG_DIR/step-4.log"
    if [ "$status" = "200" ] && echo "$body" | grep -q '"status":"ok"' && echo "$body" | grep -q '"database":"ok"'; then
        record 4 PASS $((SECONDS - start)) "200 $body"
    else
        record 4 FAIL $((SECONDS - start)) "${status:-no response} ${body}"
    fi
fi

# ---- Step 5: report and clean up --------------------------------------------------------
if [ "$KEEP_RUNNING" -eq 0 ] || [ -n "$FAILED_AT" ]; then
    stop_server
fi
if [ "$DB_STARTED_BY_US" -eq 1 ] && { [ "$KEEP_RUNNING" -eq 0 ] || [ -n "$FAILED_AT" ]; }; then
    docker compose stop db >/dev/null 2>&1
fi

java_line="$(java -version 2>&1 | head -1)"
echo "local-check  $(date '+%Y-%m-%d %H:%M')  ($(uname -s), ${java_line})"
for i in 0 1 2 3 4; do
    result="${RESULTS[$i]:-SKIP}"
    if [ "$result" = "SKIP" ]; then
        printf '[SKIP] %d %s\n' "$i" "${STEP_NAMES[$i]}"
    else
        printf '[%s] %d %-15s %4ss  %s\n' "$result" "$i" "${STEP_NAMES[$i]}" "${TIMES[$i]}" "${DETAILS[$i]}"
    fi
done
if [ -z "$FAILED_AT" ]; then
    if [ "$KEEP_RUNNING" -eq 1 ]; then
        echo "RESULT: PASS  (server left running on port $PORT)"
    else
        echo "RESULT: PASS"
    fi
    exit 0
fi
echo "RESULT: FAIL at step $FAILED_AT  (log: $LOG_DIR/step-$FAILED_AT.log)"
exit 1
