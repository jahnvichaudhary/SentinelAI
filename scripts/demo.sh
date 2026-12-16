#!/usr/bin/env bash
# End-to-end demo: inject a multi-service failure, wait for AI analysis, approve remediation.
set -euo pipefail
SIM=${SIM:-http://localhost:8081}
API=${API:-http://localhost:8080}
SCENARIO=${1:-CASCADING_FAILURE}

echo ">> Let the detector learn baselines (40s)"; sleep 40
echo ">> Injecting scenario $SCENARIO"
curl -s -X POST "$SIM/api/simulate/scenarios/$SCENARIO"; echo
echo ">> Waiting for detection + AI analysis (60s)"; sleep 60
echo ">> Incidents:"; curl -s "$API/api/incidents"; echo
ID=$(curl -s "$API/api/incidents" | python3 -c 'import sys,json; d=json.load(sys.stdin); print(d[0]["id"] if d else "")')
[ -z "$ID" ] && { echo "No incident yet - wait a little and retry"; exit 1; }
echo ">> Pending remediations:"; curl -s "$API/api/remediations/pending"; echo
echo ">> Approve each pending action as 'oncall-engineer'"
for A in $(curl -s "$API/api/remediations/pending" | python3 -c 'import sys,json; [print(a["id"]) for a in json.load(sys.stdin)]'); do
  curl -s -X POST "$API/api/remediations/$A/approve" -H 'Content-Type: application/json' \
       -d '{"approvedBy":"oncall-engineer","comment":"approved via demo script"}'; echo
done
echo ">> Report:"; curl -s "$API/api/incidents/$ID/report"
