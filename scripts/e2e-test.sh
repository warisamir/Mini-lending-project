#!/usr/bin/env bash
# Runs the login server and both services as containers and takes one application from draft to a paid-out loan with
# a first repayment, signed in as real users.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/test-lib.sh
[[ "${1:-}" != --build ]] || bash scripts/build-images.sh || { echo "FAIL: image build" >&2; exit 1; }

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

# call <expected status> <token> <method> <path> [json] [header]: leaves the response body in $body
call() {
    local expected="$1" bearer="$2" method="$3" path="$4" json="${5:-}" output
    [[ "$path" == http* ]] || path="$api$path"
    local args=(-sS -m 20 -X "$method" -w '\n%{http_code}' -H "Authorization: Bearer $bearer")
    [[ -z "$json" ]] || args+=(-H 'Content-Type: application/json' -d "$json")
    [[ -z "${6:-}" ]] || args+=(-H "$6")
    output="$(curl "${args[@]}" "$path")" || fail "$method $path: no answer"
    body="${output%$'\n'*}"
    [[ "${output##*$'\n'}" == "$expected" ]] || fail "$method $path: expected $expected, got $output"
}

address() { echo "http://$(compose port "$1" "$2")"; }

write_env
user_pw="$(secret)"
compose up -d --wait loan-service payment-service web >/dev/null 2>&1 || fail "services are not healthy"
login="$(address keycloak 8080)"
api="$(address loan-service 8082)/api/v1/applications"
pay="$(address payment-service 8081)/api/v1/payments"
site="$(address web 8080)"
echo "ok: login server, both services and the website are healthy"

# The real web client allows only browser sign-in, so the test adds its own clients to this throwaway realm.
admin="$(curl -sS -m 20 "$login/realms/master/protocol/openid-connect/token" -d grant_type=password \
    -d client_id=admin-cli -d username=admin --data-urlencode "password=$keycloak_admin_pw" |
    sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p')"
[[ -n "$admin" ]] || fail "Keycloak admin sign-in"
audience() { printf '{"name":"%s","protocol":"openid-connect","protocolMapper":"oidc-audience-mapper","config":{"included.client.audience":"%s","access.token.claim":"true"}}' "$1" "$1"; }
client='"publicClient":true,"directAccessGrantsEnabled":true'
curl -fsS -m 30 "$login/admin/realms/lending/partialImport" -H "Authorization: Bearer $admin" \
    -H 'Content-Type: application/json' -d @- >/dev/null <<JSON || fail "load test users"
{"ifResourceExists":"FAIL",
 "clients":[{"clientId":"e2e",$client,"protocolMappers":[$(audience loan-service),$(audience payment-service)]},{"clientId":"e2e-other",$client}],
 "users":[$(user_json asha APPLICANT),$(user_json bilal ANALYST),$(user_json chitra APPROVER)]}
JSON

applicant="$(token asha e2e)" analyst="$(token bilal e2e)" approver="$(token chitra e2e)"
[[ -n "$applicant" && -n "$analyst" && -n "$approver" ]] || fail "sign-in returned no token"
[[ -z "$(token asha lending-web)" ]] || fail "the web client accepts passwords directly"
echo "ok: users sign in, and the web client allows only browser sign-in"

call 401 "not-a-token" GET ""
call 401 "$(token asha e2e-other)" GET ""
echo "ok: missing and wrong-audience tokens are refused"

headers="$(curl -sS -m 20 -i "$site/app/desk")"
[[ "$headers" == *" 200 "* && "$headers" == *"default-src 'self'"* && "$headers" == *"frame-ancestors 'none'"* ]] ||
    fail "website page: $headers"
[[ "$(curl -sS -m 20 "$site/config.json")" == '{"loginServer":"http'* ]] || fail "website login server"
[[ "$(curl -sS -m 20 -w '%{http_code}' "$site/assets/none.js")" == *404 ]] || fail "missing website file"
call 401 "not-a-token" GET "$site/api/v1/applications"
call 200 "$applicant" GET "$site/api/v1/applications"
call 401 "not-a-token" POST "$site/api/v1/payments" '{}'
echo "ok: the website is served with strict rules and passes requests on"

call 201 "$applicant" POST "" '{"businessName":"Sharma Textiles","businessType":"PRIVATE_LIMITED","requestedAmount":"500000.00","tenorMonths":12,"purpose":"Raw cotton","operatingSince":"2018-04-01","annualTurnover":"6000000"}'
id="$(sed -n 's/^{"id":"\([^"]*\)".*/\1/p' <<<"$body")"
[[ -n "$id" ]] || fail "no application id in $body"
for purpose in APPLICATION_PROCESSING CREDIT_BUREAU_CHECK; do
    call 201 "$applicant" POST "/$id/consents" "{\"purpose\":\"$purpose\",\"action\":\"GRANTED\",\"noticeVersion\":\"1\"}"
done
call 204 "$applicant" POST "/$id/submit"
call 204 "$analyst" POST "/$id/start-review"

# upload <expected status> <file>
upload() {
    local output
    output="$(curl -sS -m 30 -w '\n%{http_code}' -H "Authorization: Bearer $applicant" -F "file=@-;type=application/pdf" \
        "$api/$id/documents?kind=BANK_STATEMENT" <<<"$2")" || fail "upload: no answer"
    body="${output%$'\n'*}"
    [[ "${output##*$'\n'}" == "$1" ]] || fail "upload: expected $1, got $output"
}
drawing='BT /F1 12 Tf 40 700 Td (Closing Balance : 3,54,750.00) Tj ET'
pdf="%PDF-1.4
1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj
2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj
3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 600 800]/Contents 4 0 R/Resources<</Font<</F1<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>>>>>>>endobj
4 0 obj<</Length ${#drawing}>>stream
$drawing
endstream endobj
trailer<</Root 1 0 R>>
%%EOF"
upload 422 "not a pdf"
upload 201 "$pdf"
[[ "$body" == *'"hasText":true'* ]] || fail "document text: $body"
document="$(sed -n 's/^{"id":"\([^"]*\)".*/\1/p' <<<"$body")"
call 422 "$analyst" POST "/$id/documents/$document/analysis"
call 201 "$applicant" POST "/$id/consents" '{"purpose":"AI_DOCUMENT_ANALYSIS","action":"GRANTED","noticeVersion":"1"}'
call 200 "$analyst" POST "/$id/documents/$document/analysis"
[[ "$body" == *'"status":"MANUAL"'* ]] || fail "analysis without a model: $body"
call 200 "$analyst" POST "/$id/checks"
[[ "$body" == *'"id":"cash-unread"'* && "$body" == *'"id":"signals-none"'* && "$body" == *'"analysis":null'* ]] ||
    fail "review checks: $body"
call 403 "$applicant" GET "/$id/checks"
call 200 "$analyst" POST "/$id/memo"
[[ "$body" == *'"status":"FACTS_ONLY"'* && "$body" == *'"id":"bank-statement-unread"'* ]] || fail "memo facts: $body"
echo "ok: a document is uploaded and read safely, and staff get the facts without an AI model"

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
loan="$(sed -n 's/^{"id":"\([^"]*\)".*/\1/p' <<<"$body")"
echo "ok: borrower sees the key facts and accepts"

# wait_for <text>: until the loan statement contains it. Payments reach the loan through Kafka.
wait_for() {
    for _ in $(seq 60); do
        call 200 "$applicant" GET "${api%/applications}/loans/$loan"
        [[ "$body" != *"$1"* ]] || return 0
        sleep 0.5
    done
    fail "the loan never showed $1: $body"
}
wait_for '"status":"ACTIVE"'
echo "ok: the payout activates the loan"
wait_for '"accountId":"BOR-'
echo "ok: the payout event opens the accounts and makes the schedules"
repayment="{\"loanId\":\"$loan\",\"amount\":\"45840.00\"}" key="Idempotency-Key: $(secret)"
call 201 "$applicant" POST "$pay" "$repayment" "$key"
call 200 "$applicant" POST "$pay" "$repayment" "$key"
wait_for '"totalPaid":"45840.00"'
sleep 2
wait_for '"totalPaid":"45840.00"'
echo "ok: a repayment sent twice is taken once"
[[ "$body" == *'"interest":"7500.00"'*'"balanceAfter":"461660.00"'* ]] || fail "borrower schedule: $body"
loans="${api%/applications}/loans/$loan"
call 200 "$applicant" GET "$loans/transactions"
[[ "$body" == *'"kind":"REPAYMENT"'*'"kind":"DISBURSEMENT"'*'"amount":"488200.00"'* ]] || fail "transactions: $body"
call 403 "$applicant" GET "$loans/lender-schedule"
call 200 "$analyst" GET "$loans/lender-schedule"
[[ "$body" == *'"received":"45840.00"'*'"interestEarned":"7500.00"'* ]] || fail "lender schedule: $body"
call 200 "$applicant" GET "$loans/accounts"
[[ "$body" == *'"holder":"BORROWER"'* && "$body" != *'"LENDER"'* && "$body" != *'"ORIGINATOR"'* ]] || fail "own account: $body"
call 200 "$analyst" GET "$loans/accounts"
[[ "$body" == *'"accountId":"BOR-'*'"accountId":"LEN-'*'"accountId":"ORG-'* ]] || fail "accounts: $body"
call 200 "$applicant" GET "${api%/applications}/product"
[[ "$body" == *'"version":"pilot-draft-1"'* ]] || fail "product: $body"
echo "ok: borrower and lender see their schedules, the transactions and the product"

# There is no AI model in this test, so staff must get the clauses themselves.
policy="${api%/applications}/policy/questions" question='{"question":"What is the largest loan amount?"}'
for _ in $(seq 60); do
    call 200 "$analyst" POST "$policy" "$question"
    [[ "$body" != *'"id":"LP-1"'* ]] || break
    sleep 0.5
done
[[ "$body" == *'"status":"CLAUSES_ONLY"'* && "$body" == *'"id":"LP-1"'* ]] || fail "policy search: $body"
call 403 "$applicant" POST "$policy" "$question"
compose stop rusticsearch >/dev/null 2>&1
call 503 "$analyst" POST "$policy" "$question"
call 200 "$applicant" GET "/$id"
echo "ok: staff find policy clauses, and lending works while search is down"

compose restart loan-service >/dev/null 2>&1
compose up -d --wait loan-service >/dev/null 2>&1 || fail "loan-service did not come back"
api="$(address loan-service 8082)/api/v1/applications"
call 200 "$applicant" GET "/$id"
[[ "$body" == *'"status":"APPROVED"'* ]] || fail "status after restart: $body"
echo "ok: the decision survives a restart"

for service in loan-service payment-service; do
    settings="$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$(compose ps -q "$service")")"
    [[ "$settings" != *OWNER_PASSWORD* && "$settings" != *POSTGRES_PASSWORD* ]] || fail "$service holds an owner password"
done
echo "ok: the running services do not hold owner passwords"
echo "PASS"
