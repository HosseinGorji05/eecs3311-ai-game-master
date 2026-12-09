#!/usr/bin/env bash
# Run official KUMA Cases, one `docker run` per Case, and log each one.
#
#   kuma/run_cases.sh N            run N Cases (counted toward the 10 official Cases)
#   kuma/run_cases.sh N --retest   run N Cases even when 10 are done (logged as "retest")
#
# Needs KUMA_API_KEY, DEEPSEEK_API_KEY, LLM_PROVIDER and KUMA_MAX_STEPS in the environment.
# Before any Case it runs kuma/check_profile.sh (offline, inside the image) and stops if the
# Agent Profile is over KUMA's limits or the image holds an older copy of it.
# Keys are passed to Docker by name only and are never printed.
#
# Each Case's console output goes to kuma/results/logs/. One row per Case is appended to
# docs/stage3/run-log.csv. A Case has failed when docker exits non-zero or the run does not end
# in "report_ready"; the script then stops. It never retries a Case.

set -u -o pipefail

IMAGE="java-agent-eval:course"
TARGET=10
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
RESULTS="$ROOT/kuma/results"
LOGS="$RESULTS/logs"
RUNS="$RESULTS/.kuma/runs"
CSV="$ROOT/docs/stage3/run-log.csv"
HEADER="started_utc,mode,run_id,run_state,status,inputs,duration_s,exit_code,log"

die() { echo "run_cases: $*" >&2; exit 2; }

count=""
mode="official"
for arg in "$@"; do
  case "$arg" in
    --retest) mode="retest" ;;
    *[!0-9]*|"") die "usage: kuma/run_cases.sh N [--retest]" ;;
    *) [ -z "$count" ] || die "usage: kuma/run_cases.sh N [--retest]"; count="$arg" ;;
  esac
done
[ -n "$count" ] && [ "$count" -ge 1 ] || die "usage: kuma/run_cases.sh N [--retest]"

for name in KUMA_API_KEY DEEPSEEK_API_KEY LLM_PROVIDER KUMA_MAX_STEPS; do
  [ -n "$(printenv "$name")" ] || die "$name is not set"
done
case "$KUMA_MAX_STEPS" in
  [1-9]|10) ;;
  *) die "KUMA_MAX_STEPS must be 1-10" ;;
esac
[ "$LLM_PROVIDER" != "offline" ] || die "LLM_PROVIDER=offline is not allowed in an official run"
[ -z "$(printenv EVAL_ALLOW_OFFLINE)" ] || die "unset EVAL_ALLOW_OFFLINE before an official run"
docker image inspect "$IMAGE" >/dev/null 2>&1 || die "image $IMAGE not found"
"$ROOT/kuma/check_profile.sh" || die "Agent Profile check failed; no Case was started"

mkdir -p "$LOGS" "$RUNS" "$(dirname "$CSV")"
[ -f "$CSV" ] || echo "$HEADER" > "$CSV"

completed=$(awk -F, 'NR > 1 && $2 == "official" && $4 == "report_ready"' "$CSV" | wc -l | tr -d ' ')
if [ "$mode" = "official" ]; then
  [ "$completed" -lt "$TARGET" ] \
    || die "run-log.csv already holds $completed completed Cases; pass --retest to run more"
  [ $((completed + count)) -le "$TARGET" ] \
    || die "$completed Cases done; only $((TARGET - completed)) more fit in $TARGET (or pass --retest)"
fi

cd "$ROOT" || die "cannot enter $ROOT"
for i in $(seq 1 "$count"); do
  started=$(date -u +%Y-%m-%dT%H:%M:%SZ)
  log="$LOGS/case-$(date -u +%Y%m%dT%H%M%SZ).log"
  before=$(ls "$RUNS")
  echo "== Case $i of $count ($mode, KUMA_MAX_STEPS=$KUMA_MAX_STEPS), log: ${log#$ROOT/}"

  t0=$SECONDS
  docker run --rm -e KUMA_API_KEY -e DEEPSEEK_API_KEY -e LLM_PROVIDER -e KUMA_MAX_STEPS \
    --mount "type=bind,source=$PWD/kuma/results,target=/results" \
    "$IMAGE" 2>&1 | tee "$log"
  rc=${PIPESTATUS[0]}
  duration=$((SECONDS - t0))

  run_id=$(sed -n 's/^Report: \(run_[0-9a-f]*\)\.json$/\1/p' "$log" | tail -n 1)
  if [ -z "$run_id" ]; then
    run_id=$(ls "$RUNS" | grep -vxF -f <(printf '%s\n' "$before") | tail -n 1)
  fi
  state=$(sed -n 's/^Run state: //p' "$log" | tail -n 1)
  status=$(sed -n 's/^Status: //p' "$log" | tail -n 1)
  inputs=0
  if [ -n "$run_id" ] && [ -d "$RUNS/$run_id/submissions" ]; then
    inputs=$(ls "$RUNS/$run_id/submissions" | grep -c '^step-.*\.json$')
  fi

  echo "$started,$mode,${run_id:-none},${state:-none},${status:-none},$inputs,$duration,$rc,${log#$ROOT/}" >> "$CSV"
  echo "== Case $i: run ${run_id:-none}, state ${state:-none}, status ${status:-none}, $inputs Inputs, ${duration}s, exit $rc"

  if [ "$rc" -ne 0 ] || [ "$state" != "report_ready" ]; then
    echo "run_cases: Case $i failed; stopping (no retry)." >&2
    exit 1
  fi
done
