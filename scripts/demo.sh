#!/usr/bin/env bash
set -euo pipefail
BASE=http://127.0.0.1:18080
RECEIVER=http://127.0.0.1:18081
ID="demo-$(date +%s)-$RANDOM"
key="${PRODUCER_KEY:-local-producer-key-a}"
admin="operator:${ADMIN_PASSWORD:-local-admin-password}"
receiver="receiver:${RECEIVER_CONTROL_PASSWORD:-local-receiver-password}"
body='{"eventId":"'"$ID"'","type":"payment.succeeded","occurredAt":"2026-12-24T10:00:00Z","data":{"amountMinor":49900,"currency":"INR"}}'
mode(){ curl -fsS -u "$receiver" -X PUT "$RECEIVER/demo/mode" -H 'Content-Type: application/json' -d "{\"mode\":\"$1\"}"; echo; }
trap 'mode OK >/dev/null || true' EXIT
mode FAIL_503
curl -fsS -H "Authorization: Bearer $key" -H 'Content-Type: application/json' -d "$body" "$BASE/api/v1/events"; echo
sleep 3
curl -fsS -u "$admin" "$BASE/api/v1/admin/events?status=RETRY_WAIT"; echo
mode OK
sleep 10
curl -fsS -u "$admin" "$BASE/api/v1/admin/events"; echo
curl -fsS -H "Authorization: Bearer $key" -H 'Content-Type: application/json' -d "$body" "$BASE/api/v1/events"; echo
curl -fsS -u "$receiver" "$RECEIVER/demo/state"; echo
