# Shared by the container tests. Each test gets a throwaway Compose project with generated passwords. It never reads
# .env and never touches the real containers or volumes. Source it from the repository root.

project="lending-test-$$-$RANDOM"
env_file="$(mktemp)"
# Git Bash on Windows rewrites container paths such as /opt/x. Turn that off, and convert the one local path here.
export MSYS_NO_PATHCONV=1
if command -v cygpath >/dev/null; then env_file="$(cygpath -m "$env_file")"; fi

# secret [bytes]
secret() { od -An -N"${1:-24}" -tx1 /dev/urandom | tr -d ' \n'; }

compose() {
    docker compose -p "$project" --env-file "$env_file" -f docker-compose.yml -f scripts/compose.test.yml "$@"
}

cleanup() {
    compose down -v --remove-orphans >/dev/null 2>&1 || true
    rm -f "$env_file"
}
trap cleanup EXIT

fail() {
    compose logs --tail 15 >&2 || true
    echo "FAIL: $1" >&2
    exit 1
}

# New passwords for every service user. The database admin and Keycloak admin keep theirs.
write_env() {
    admin_pw="${admin_pw:-$(secret)}" keycloak_admin_pw="${keycloak_admin_pw:-$(secret)}"
    owner_pw="$(secret)" app_pw="$(secret)" payment_owner_pw="$(secret)" payment_app_pw="$(secret)"
    knowledge_pw="$(secret)" keycloak_db_pw="$(secret)"
    cat >"$env_file" <<VARS
POSTGRES_DB=lending
POSTGRES_USER=lending_user
POSTGRES_PASSWORD=$admin_pw
B2B_LENDING_OWNER_PASSWORD=$owner_pw
B2B_LENDING_APP_PASSWORD=$app_pw
B2B_PAYMENT_OWNER_PASSWORD=$payment_owner_pw
B2B_PAYMENT_APP_PASSWORD=$payment_app_pw
B2B_KNOWLEDGE_PASSWORD=$knowledge_pw
KEYCLOAK_DB_PASSWORD=$keycloak_db_pw
DOCUMENT_KEY=$(secret 32)
KEYCLOAK_ADMIN_PASSWORD=$keycloak_admin_pw
REDIS_MAXMEMORY=64mb
KAFKA_HEAP_OPTS=-Xmx256m
VARS
}
