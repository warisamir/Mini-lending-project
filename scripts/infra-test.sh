#!/usr/bin/env bash
# Starts the databases and search in a throwaway Compose project and checks access rules and isolation.
# Uses generated passwords. Never reads .env and never touches the real containers or volumes.
set -euo pipefail
cd "$(dirname "$0")/.."

project="lending-test-$$"
env_file="$(mktemp)"

compose() {
    docker compose -p "$project" --env-file "$env_file" -f docker-compose.yml -f scripts/infra-test.yml "$@"
}

cleanup() {
    compose down -v --remove-orphans >/dev/null 2>&1 || true
    rm -f "$env_file"
}
trap cleanup EXIT

fail() {
    echo "FAIL: $1" >&2
    compose logs --tail 20 >&2 || true
    exit 1
}

secret() { od -An -N24 -tx1 /dev/urandom | tr -d ' \n'; }

write_env() {
    owner_pw="$(secret)" app_pw="$(secret)" knowledge_pw="$(secret)"
    cat >"$env_file" <<VARS
POSTGRES_DB=lending
POSTGRES_USER=lending_user
POSTGRES_PASSWORD=$admin_pw
B2B_LENDING_OWNER_PASSWORD=$owner_pw
B2B_LENDING_APP_PASSWORD=$app_pw
B2B_KNOWLEDGE_PASSWORD=$knowledge_pw
REDIS_MAXMEMORY=64mb
KAFKA_HEAP_OPTS=-Xmx256m
VARS
}

# sql <user> <password> <database> <statement>: over TCP, so the password is really checked
sql() {
    compose exec -T -e PGPASSWORD="$2" postgres \
        psql -X -q -At -v ON_ERROR_STOP=1 -h postgres -U "$1" -d "$3" -c "$4" 2>&1
}

allowed() {
    local label="$1" out
    shift
    out="$(sql "$@")" || fail "$label: $out"
    echo "ok: $label"
}

# denied <label> <expected error> <sql arguments>: the reason must match, so a broken test cannot pass
denied() {
    local label="$1" reason="$2" out
    shift 2
    if out="$(sql "$@")"; then fail "$label: was allowed"; fi
    [[ "$out" == *"$reason"* ]] || fail "$label: refused for another reason: $out"
    echo "ok: $label"
}

bootstrap() { compose run --rm -T db-bootstrap >/dev/null || fail "bootstrap failed: $1"; }

admin_pw="$(secret)"
write_env
compose up -d --wait postgres rusticsearch >/dev/null 2>&1 || fail "services are not healthy"
echo "ok: PostgreSQL and rusticsearch are healthy"
bootstrap "first run"

owner=(b2b_lending_owner "$owner_pw" b2b_lending)
app=(b2b_lending_app "$app_pw" b2b_lending)

allowed "owner can create tables" "${owner[@]}" "CREATE TABLE probe (id int, note text)"
allowed "app can add and read rows" "${app[@]}" "INSERT INTO probe VALUES (1, 'kept'); SELECT * FROM probe"
denied "app cannot change rows by default" "permission denied for table" "${app[@]}" "UPDATE probe SET note = 'x'"
denied "app cannot delete rows by default" "permission denied for table" "${app[@]}" "DELETE FROM probe"
denied "app cannot create tables" "permission denied for schema" "${app[@]}" "CREATE TABLE sneaky (id int)"

no_connect='User does not have CONNECT privilege'
denied "lending app cannot open the knowledge database" "$no_connect" b2b_lending_app "$app_pw" b2b_knowledge "SELECT 1"
denied "lending app cannot open the payments database" "$no_connect" b2b_lending_app "$app_pw" lending "SELECT 1"
denied "knowledge user cannot open the lending database" "$no_connect" b2b_knowledge "$knowledge_pw" b2b_lending "SELECT 1"
denied "a wrong password is refused" "password authentication failed" b2b_lending_app wrong b2b_lending "SELECT 1"

nearest="$(sql b2b_knowledge "$knowledge_pw" b2b_knowledge "
    CREATE TABLE v (name text, e vector(3));
    INSERT INTO v VALUES ('near', '[1,0,0]'), ('far', '[0,1,0]');
    CREATE INDEX ON v USING hnsw (e vector_cosine_ops);
    SELECT name FROM v ORDER BY e <=> '[0.9,0.1,0]' LIMIT 1")" || fail "pgvector: $nearest"
[[ "$nearest" == near ]] || fail "pgvector returned $nearest"
echo "ok: pgvector finds the nearest match"

old_app_pw="$app_pw"
write_env
bootstrap "second run"
kept="$(sql b2b_lending_app "$app_pw" b2b_lending "SELECT note FROM probe")" || fail "new password: $kept"
[[ "$kept" == kept ]] || fail "data after second bootstrap: $kept"
denied "the old password stops working after rotation" "password authentication failed" \
    b2b_lending_app "$old_app_pw" b2b_lending "SELECT 1"
echo "ok: bootstrap can run again and keeps the data"

logs="$(compose logs --no-color postgres)"
for pw in "$admin_pw" "$owner_pw" "$app_pw" "$knowledge_pw" "$old_app_pw"; do
    [[ "$logs" != *"$pw"* ]] || fail "a password is in the PostgreSQL log"
done
echo "ok: no passwords in the PostgreSQL log"

search_id="$(compose ps -q rusticsearch)"
[[ -z "$(docker port "$search_id")" ]] || fail "rusticsearch has a published port"
probe='exec 3<>/dev/tcp/rusticsearch/9200'
image="$(docker inspect -f '{{.Config.Image}}' "$(compose ps -q postgres)")"
docker run --rm --network "${project}_search" --entrypoint bash "$image" -c "$probe" 2>/dev/null ||
    fail "rusticsearch is not reachable on its own network"
if compose exec -T postgres timeout 5 bash -c "$probe" 2>/dev/null; then
    fail "rusticsearch is reachable from the default network"
fi
echo "ok: rusticsearch is reachable only from the search network"
echo "PASS"
