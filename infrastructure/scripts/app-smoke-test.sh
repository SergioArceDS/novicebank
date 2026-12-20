#!/usr/bin/env bash
set -euo pipefail
export MSYS_NO_PATHCONV=1

cd "$(dirname "$0")/../.."

ENV_FILE="${ENV_FILE:-.env}"
[ -f "$ENV_FILE" ] || { echo "Missing $ENV_FILE. Copy .env.example to .env first." >&2; exit 1; }
set -a
. "./$ENV_FILE"
set +a

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
KEYCLOAK_URL="${KEYCLOAK_URL:-http://localhost:8180}"
EUREKA_URL="${EUREKA_URL:-http://localhost:8761}"
MAILPIT_URL="${MAILPIT_URL:-http://localhost:8025}"
TRANSFER_AMOUNT="1.00"

pass() { echo "PASS  $*"; }
fail() { echo "FAIL  $*" >&2; exit 1; }

token_for() {
    curl -sf -X POST "$KEYCLOAK_URL/realms/novicebank/protocol/openid-connect/token" \
        -d grant_type=password -d client_id=novicebank-cli -d username="$1" \
        --data-urlencode "password=$NOVICEBANK_DEMO_PASSWORD" \
        | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p'
}

api() {
    local method="$1" path="$2" token="$3" body="${4:-}"
    local args=(-s -X "$method" "$GATEWAY_URL$path" -H "Authorization: Bearer $token")
    if [ -n "$body" ]; then
        args+=(-H "Content-Type: application/json" -H "Idempotency-Key: $(new_uuid)" -d "$body")
    fi
    curl "${args[@]}"
}

new_uuid() {
    cat /proc/sys/kernel/random/uuid 2>/dev/null \
        || powershell.exe -NoProfile -Command "[guid]::NewGuid().ToString()" | tr -d '\r'
}

field() {
    sed -n "s/.*\"$1\":\"\\([^\"]*\\)\".*/\\1/p" | head -1
}

usd_account_of() {
    local token="$1" account
    account=$(api GET /api/v1/accounts "$token" | tr '{' '\n' \
        | grep '"currency":"USD"' | grep '"status":"ACTIVE"' | head -1 | field id)
    if [ -z "$account" ]; then
        account=$(api POST /api/v1/accounts "$token" '{"currency":"USD"}' | field id)
    fi
    echo "$account"
}

account_instances_up() {
    curl -s -H "Accept: application/json" "$EUREKA_URL/eureka/apps/ACCOUNT-SERVICE" \
        | grep -o '"status":"UP"' | wc -l || true
}

instances=0
for _ in $(seq 1 60); do
    instances=$(account_instances_up)
    [ "$instances" -eq 2 ] && break
    sleep 1
done
[ "$instances" -eq 2 ] || fail "Eureka has $instances account-service instances UP after 60 s, expected 2"
pass "Eureka has the two account-service instances UP"

alice=$(token_for alice)
bob=$(token_for bob)
[ -n "$alice" ] && [ -n "$bob" ] || fail "Keycloak did not issue tokens for alice and bob"

status_code=""
for _ in $(seq 1 60); do
    status_code=$(curl -s -o /dev/null -w '%{http_code}' "$GATEWAY_URL/api/v1/accounts" \
        -H "Authorization: Bearer $alice" || true)
    [ "$status_code" = "200" ] && break
    sleep 1
done
[ "$status_code" = "200" ] || fail "The gateway answered $status_code to GET /api/v1/accounts after 60 s"

source_account=$(usd_account_of "$alice")
destination_account=$(usd_account_of "$bob")
[ -n "$source_account" ] && [ -n "$destination_account" ] || fail "Could not find or open USD accounts: $(api GET /api/v1/accounts "$alice")"
pass "The gateway routes account requests with a valid token"

api POST "/api/v1/accounts/$source_account/demo-deposits" "$alice" \
    '{"amount":"100.00","currency":"USD"}' > /dev/null
destination_number=$(api GET "/api/v1/accounts/$destination_account" "$bob" | field number)

transfer=$(api POST /api/v1/transfers "$alice" "{\"sourceAccountId\":\"$source_account\",\
\"destinationAccountNumber\":\"$destination_number\",\"amount\":\"$TRANSFER_AMOUNT\",\"currency\":\"USD\"}")
transfer_id=$(field id <<< "$transfer")
[ -n "$transfer_id" ] || fail "Transfer was not accepted: $transfer"

status=""
for _ in $(seq 1 30); do
    status=$(api GET "/api/v1/transfers/$transfer_id" "$alice" | field status)
    [ "$status" = "PENDING" ] || break
    sleep 1
done
[ "$status" = "COMPLETED" ] || fail "Transfer $transfer_id ended as '$status', expected COMPLETED"
pass "An internal transfer goes through transfer-service, Kafka and account-service to COMPLETED"

for _ in $(seq 1 30); do
    if curl -sf "$MAILPIT_URL/api/v1/search?query=$transfer_id" | grep -q '"messages_count":[1-9]'; then
        pass "notification-service emailed the transfer to Mailpit"
        echo "Application smoke test passed"
        exit 0
    fi
    sleep 1
done
fail "No email about transfer $transfer_id reached Mailpit"
