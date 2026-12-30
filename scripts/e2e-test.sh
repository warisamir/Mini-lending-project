#!/usr/bin/env bash
# Runs the login server and loan-service as containers and takes one application from draft to approved,
# signed in as real users.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/test-lib.sh

user_json() {
    printf '{"username":"%s","email":"%s@example.com","emailVerified":true,"firstName":"Test","lastName":"User","enabled":true,"credentials":[{"type":"password","value":"%s"}],"realmRoles":["%s"]}' \
        "$1" "$1" "$user_pw" "$2"
}

# token <user> <client>
token() {
    curl -sS -m 20 "$login/realms/lending/protocol/openid-connect/token" -d grant_type=password -d client_id="$2" \
        --data-urlencode "username=$1" --data-urlencode "password=$user_pw" |
        sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p'
}

# call <expected status> <token> <method> <path> [json]: leaves the response body in $body
call() {
    local expected="$1" bearer="$2" method="$3" path="$4" json="${5:-}" output
    local args=(-sS -m 20 -X "$method" -w '\n%{http_code}' -H "Authorization: Bearer $bearer")
    [[ -z "$json" ]] || args+=(-H 'Content-Type: application/json' -d "$json")
    output="$(curl "${args[@]}" "$api$path")" || fail "$method $path: no answer"
    body="${output%$'\n'*}"
    [[ "${output##*$'\n'}" == "$expected" ]] || fail "$method $path: expected $expected, got $output"
}

address() { echo "http://$(compose port "$1" "$2")"; }

write_env
user_pw="$(secret)"
compose up -d --wait loan-service >/dev/null 2>&1 || fail "services are not healthy"
login="$(address keycloak 8080)"
api="$(address loan-service 8082)/api/v1/applications"
echo "ok: login server and loan-service are healthy"

# The real web client allows only browser sign-in, so the test adds its own clients to this throwaway realm.
admin="$(curl -sS -m 20 "$login/realms/master/protocol/openid-connect/token" -d grant_type=password \
    -d client_id=admin-cli -d username=admin --data-urlencode "password=$keycloak_admin_pw" |
    sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p')"
[[ -n "$admin" ]] || fail "Keycloak admin sign-in"
audience='{"name":"aud","protocol":"openid-connect","protocolMapper":"oidc-audience-mapper","config":{"included.client.audience":"loan-service","access.token.claim":"true"}}'
client='"publicClient":true,"directAccessGrantsEnabled":true'
curl -fsS -m 30 "$login/admin/realms/lending/partialImport" -H "Authorization: Bearer $admin" \
    -H 'Content-Type: application/json' -d @- >/dev/null <<JSON || fail "load test users"
{"ifResourceExists":"FAIL",
 "clients":[{"clientId":"e2e",$client,"protocolMappers":[$audience]},{"clientId":"e2e-other",$client}],
 "users":[$(user_json asha APPLICANT),$(user_json bilal ANALYST),$(user_json chitra APPROVER)]}
JSON

applicant="$(token asha e2e)" analyst="$(token bilal e2e)" approver="$(token chitra e2e)"
[[ -n "$applicant" && -n "$analyst" && -n "$approver" ]] || fail "sign-in returned no token"
[[ -z "$(token asha lending-web)" ]] || fail "the web client accepts passwords directly"
echo "ok: users sign in, and the web client allows only browser sign-in"

call 401 "not-a-token" GET ""
call 401 "$(token asha e2e-other)" GET ""
echo "ok: missing and wrong-audience tokens are refused"

call 201 "$applicant" POST "" '{"businessName":"Sharma Textiles","businessType":"PRIVATE_LIMITED","requestedAmount":"500000.00","tenorMonths":12,"purpose":"Raw cotton","operatingSince":"2018-04-01","annualTurnover":"6000000"}'
id="$(sed -n 's/^{"id":"\([^"]*\)".*/\1/p' <<<"$body")"
[[ -n "$id" ]] || fail "no application id in $body"
for purpose in APPLICATION_PROCESSING CREDIT_BUREAU_CHECK; do
    call 201 "$applicant" POST "/$id/consents" "{\"purpose\":\"$purpose\",\"action\":\"GRANTED\",\"noticeVersion\":\"1\"}"
done
call 204 "$applicant" POST "/$id/submit"
call 204 "$analyst" POST "/$id/start-review"
call 201 "$analyst" POST "/$id/proposals" '{"outcome":"APPROVE","reason":"Steady cash flow"}'
proposal="$(sed -n 's/^{"id":\([0-9]*\).*/\1/p' <<<"$body")"
verdict="{\"proposalId\":$proposal,\"verdict\":\"CONFIRM\",\"reason\":\"Checked\"}"
call 403 "$analyst" POST "/$id/reviews" "$verdict"
call 204 "$approver" POST "/$id/reviews" "$verdict"
echo "ok: application approved by a second person"
call 200 "$applicant" GET "/$id/offer"
[[ "$body" == *'"annualPercentageRate":"22.63"'* ]] || fail "key facts: $body"
offer="$(sed -n 's/^{"offerId":\([0-9]*\).*/\1/p' <<<"$body")"
call 201 "$applicant" POST "/$id/offer/accept" "{\"offerId\":$offer,\"keyFactsRead\":true}"
echo "ok: borrower sees the key facts and accepts"

compose restart loan-service >/dev/null 2>&1
compose up -d --wait loan-service >/dev/null 2>&1 || fail "loan-service did not come back"
api="$(address loan-service 8082)/api/v1/applications"
call 200 "$applicant" GET "/$id"
[[ "$body" == *'"status":"APPROVED"'* ]] || fail "status after restart: $body"
echo "ok: the decision survives a restart"

settings="$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$(compose ps -q loan-service)")"
[[ "$settings" != *OWNER_PASSWORD* ]] || fail "loan-service holds the owner password"
echo "ok: the running service does not hold the owner password"
echo "PASS"
