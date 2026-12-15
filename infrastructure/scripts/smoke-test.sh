#!/usr/bin/env bash
set -euo pipefail
export MSYS_NO_PATHCONV=1

cd "$(dirname "$0")/../.."

ENV_FILE="${ENV_FILE:-.env}"
[ -f "$ENV_FILE" ] || { echo "Missing $ENV_FILE. Copy .env.example to .env first." >&2; exit 1; }
set -a
. "./$ENV_FILE"
set +a

KEYCLOAK_URL="${KEYCLOAK_URL:-http://localhost:8180}"
EXPECTED_TOPICS=(
    ledger.commands.v1 ledger.commands.v1-dlt
    ledger.events.v1 ledger.events.v1-dlt
    transfer.events.v1 transfer.events.v1-dlt
)

compose() { docker compose --env-file "$ENV_FILE" "$@"; }
pass() { echo "PASS  $*"; }
fail() { echo "FAIL  $*" >&2; exit 1; }

psql_as() {
    local user="$1" database="$2" password="$3"
    compose exec -T -e PGPASSWORD="$password" postgres \
        psql -h 127.0.0.1 -U "$user" -d "$database" -tAc "select 1" 2>/dev/null
}

decode_jwt_payload() {
    local payload
    payload=$(echo "$1" | cut -d. -f2 | tr '_-' '/+')
    while [ $(( ${#payload} % 4 )) -ne 0 ]; do payload="${payload}="; done
    echo "$payload" | base64 -d 2>/dev/null
}

wait_for_topic_creation() {
    local status
    for _ in $(seq 1 60); do
        status=$(compose ps --all --format '{{.State}} {{.ExitCode}}' kafka-init)
        case "$status" in
            "exited 0") return 0 ;;
            exited*) return 1 ;;
        esac
        sleep 2
    done
    return 1
}

wait_for_topic_creation || fail "kafka-init did not finish successfully"
topics=$(compose exec -T kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:29092 --list)
for topic in "${EXPECTED_TOPICS[@]}"; do
    grep -qx "$topic" <<< "$topics" || fail "Kafka topic $topic is missing"
done
pass "Kafka has the ${#EXPECTED_TOPICS[@]} expected topics"

for service in account transfer notification; do
    password_var="$(echo "$service" | tr '[:lower:]' '[:upper:]')_DB_PASSWORD"
    [ "$(psql_as "${service}_service" "${service}_db" "${!password_var}")" = "1" ] \
        || fail "${service}_service cannot connect to ${service}_db"
done
pass "Each service connects to its own database"

if psql_as account_service transfer_db "$ACCOUNT_DB_PASSWORD" > /dev/null; then
    fail "account_service can connect to transfer_db"
fi
pass "Services cannot connect to other services' databases"

token=$(curl -sf -X POST "$KEYCLOAK_URL/realms/novicebank/protocol/openid-connect/token" \
    -d grant_type=password -d client_id=novicebank-cli -d username=alice \
    --data-urlencode "password=$NOVICEBANK_DEMO_PASSWORD" \
    | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p') || fail "Keycloak did not issue a token for alice"
[ -n "$token" ] || fail "Keycloak response has no access token"
claims=$(decode_jwt_payload "$token")
grep -q '"novicebank-api"' <<< "$claims" || fail "Token audience does not include novicebank-api"
grep -q '"CUSTOMER"' <<< "$claims" || fail "alice does not have the CUSTOMER role"
grep -q "\"iss\":\"$KEYCLOAK_URL/realms/novicebank\"" <<< "$claims" || fail "Unexpected token issuer"
pass "Keycloak issues tokens with the expected issuer, audience and roles"

echo "Infrastructure smoke test passed"
