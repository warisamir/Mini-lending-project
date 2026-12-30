#!/usr/bin/env bash
# Fills in what .env is missing: creates the passwords, and asks for the Cloudflare values. Never prints a value and
# never changes one that is already set. Run it yourself, in Git Bash: bash scripts/setup-env.sh
set -euo pipefail
cd "$(dirname "$0")/.."
touch .env

is_set() { grep -q "^$1=[^[:space:]]" .env; }
save() { printf '\n%s=%s\n' "$1" "$2" >>.env; }

for name in B2B_LENDING_OWNER_PASSWORD B2B_LENDING_APP_PASSWORD B2B_PAYMENT_OWNER_PASSWORD B2B_PAYMENT_APP_PASSWORD \
    B2B_KNOWLEDGE_PASSWORD KEYCLOAK_DB_PASSWORD KEYCLOAK_ADMIN_PASSWORD DOCUMENT_KEY; do
    if is_set "$name"; then
        echo "already set: $name"
    else
        save "$name" "$(od -An -N32 -tx1 /dev/urandom | tr -d ' \n')"
        echo "created:     $name"
    fi
done

for name in CLOUDFLARE_ACCOUNT_ID CLOUDFLARE_API_TOKEN; do
    if is_set "$name"; then
        echo "already set: $name"
        continue
    fi
    value=""
    read -rsp "Paste $name and press Enter (it stays hidden; Enter alone skips it): " value || true
    echo
    value="${value//[[:space:]]/}"
    if [[ -n "$value" ]]; then
        save "$name" "$value"
        echo "saved:       $name"
    else
        echo "skipped:     $name"
    fi
done

docker compose config -q && echo "READY"
