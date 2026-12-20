#!/usr/bin/env bash
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
DEMO_SCENARIO="${DEMO_SCENARIO:-smoke}"
DEMO_DURATION_SECONDS="${DEMO_DURATION_SECONDS:-120}"
ADMIN_USERNAME="${ADMIN_USERNAME:-admin}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-Admin@123456}"

echo "[demo-gate] waiting for ${GATEWAY_URL}/api/demo/status ..."
for i in $(seq 1 30); do
  if curl -fsS "${GATEWAY_URL}/api/demo/status" >/dev/null 2>&1; then
    break
  fi
  if [[ "$i" -eq 30 ]]; then
    echo "[demo-gate] ERROR: demo status endpoint not ready" >&2
    exit 1
  fi
  sleep 2
done

TOKEN="$(curl -fsS -X POST "${GATEWAY_URL}/api/auth/login" \
  -H 'Content-Type: application/json' \
  -d "{\"username\":\"${ADMIN_USERNAME}\",\"password\":\"${ADMIN_PASSWORD}\"}" \
  | python3 -c "import json,sys; print(json.load(sys.stdin)['data']['token'])")"

AUTH_HEADER="Authorization: Bearer ${TOKEN}"

RUN_ID="$(curl -fsS "${GATEWAY_URL}/api/demo/status" \
  | python3 -c "import json,sys; print(json.load(sys.stdin)['data']['runId'])")"

echo "[demo-gate] runId=${RUN_ID}, scenario=${DEMO_SCENARIO}, duration=${DEMO_DURATION_SECONDS}s"
curl -fsS -X POST -H "${AUTH_HEADER}" "${GATEWAY_URL}/api/demo/scenarios/${DEMO_SCENARIO}/apply" >/dev/null
curl -fsS -X POST -H "${AUTH_HEADER}" "${GATEWAY_URL}/api/demo/start" >/dev/null

sleep "${DEMO_DURATION_SECONDS}"

curl -fsS -X POST -H "${AUTH_HEADER}" "${GATEWAY_URL}/api/demo/pause" >/dev/null

REPORT="$(curl -fsS -H "${AUTH_HEADER}" "${GATEWAY_URL}/api/demo/report")"
SUMMARY="$(curl -fsS -H "${AUTH_HEADER}" "${GATEWAY_URL}/api/demo/runs/${RUN_ID}/summary")"

python3 - "$REPORT" "$SUMMARY" <<'PY'
import json
import sys

report = json.loads(sys.argv[1])["data"]
summary = json.loads(sys.argv[2])["data"]

print(json.dumps({"summary": summary, "report": report}, ensure_ascii=False, indent=2))

failures = []
if summary.get("totalActions", 0) <= 0:
    failures.append("totalActions == 0")
if len(report.get("stuckDocuments", [])) > 0:
    failures.append(f"stuckDocuments={len(report['stuckDocuments'])}")
if len(report.get("invariantViolations", [])) > 0:
    failures.append(f"invariantViolations={len(report['invariantViolations'])}")
if report.get("dltOpenCount", 0) > 0:
    failures.append(f"dltOpenCount={report['dltOpenCount']}")
if report.get("outboxDeadCount", 0) > 0:
    failures.append(f"outboxDeadCount={report['outboxDeadCount']}")

if failures:
    print(f"[demo-gate] FAILED: {', '.join(failures)}", file=sys.stderr)
    sys.exit(1)

print("[demo-gate] PASSED")
PY
